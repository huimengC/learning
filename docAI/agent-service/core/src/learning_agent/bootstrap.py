"""Adapted: RedisSaver lifecycle + Dify isolated settings/provider registration."""

import logging
from contextlib import ExitStack, asynccontextmanager, contextmanager
from threading import Event, Thread

import httpx
from cryptography.fernet import Fernet
from langgraph.checkpoint.redis import RedisSaver
from redis import Redis
from redis.exceptions import RedisError

from .api import create_app
from .auth import Authenticator
from .document_events import ingest_document_event
from .model import OpenAIModel
from .observability import telemetry
from .queue import DispatchOutbox, RabbitQueue, RedisQueue
from .runtime import AgentRuntime
from .store import RunStore


@contextmanager
def catalog_components(settings, catalog_factory):
    """管理工具依赖的 HTTP/Redis 生命周期；MCP 子进程无需初始化检查点和队列。"""
    with ExitStack() as stack:
        if settings.enable_otel:
            stack.enter_context(telemetry(settings.service_name))
        redis = Redis.from_url(settings.redis_url, decode_responses=True)
        stack.callback(redis.close)
        model_client = stack.enter_context(httpx.Client(base_url=settings.model_base_url.rstrip("/") + "/"))
        model = OpenAIModel(model_client, settings.model_api_key.get_secret_value(), settings.model_name)
        clients = {}
        pools = {}
        for name, url in {
            "java": settings.java_base_url,
            "document": settings.document_base_url,
            "file": settings.file_base_url,
        }.items():
            # docAI 合并服务后 file/document 使用同一个连接池。
            if url not in pools:
                pools[url] = stack.enter_context(httpx.Client(base_url=url, timeout=httpx.Timeout(5, connect=2)))
            clients[name] = pools[url]
        clients["redis"] = redis
        registry, knowledge = catalog_factory(settings, clients, model)
        yield registry, knowledge, redis, model


@contextmanager
def components(settings, catalog_factory):
    """API/worker 共用装配入口，生产运行时通过 MCP 执行业务工具。"""
    with catalog_components(settings, catalog_factory) as (registry, knowledge, redis, model), ExitStack() as stack:
        saver = stack.enter_context(RedisSaver.from_conn_string(settings.redis_url))
        saver.setup()
        store = RunStore(redis, settings.service_name)
        from .mcp_transport import MCPToolExecutor

        runtime = AgentRuntime(
            store,
            registry,
            model,
            saver,
            total_timeout=settings.task_timeout,
            tool_executor=MCPToolExecutor(settings, registry),
        )
        auth = Authenticator(settings.jwt_public_key.read_bytes(), settings.jwt_issuer, settings.jwt_audience)
        queue = (
            RabbitQueue(settings.rabbitmq_url, settings.queue_name, settings.task_timeout)
            if settings.queue_backend == "rabbitmq"
            else RedisQueue(redis, settings.service_name + ":queue:v1")
        )
        vault = Fernet(settings.token_vault_key.get_secret_value())
        yield runtime, auth, queue, vault, knowledge


def application(settings, catalog_factory):
    """管理 API 资源与持久投递线程，ASGI 关闭时停止线程并释放连接。"""
    lifecycle = components(settings, catalog_factory)
    runtime, auth, queue, vault, knowledge = lifecycle.__enter__()

    @asynccontextmanager
    async def lifespan(app):
        stopped = Event()

        def dispatch():
            while not stopped.wait(1):
                try:
                    DispatchOutbox(runtime.store, queue).flush(stopped=stopped)
                except RedisError as exc:
                    logging.getLogger(__name__).warning(
                        "Dispatch Redis unavailable (%s); pending entries retained", type(exc).__name__
                    )

        dispatcher = Thread(target=dispatch, name="agent-dispatch", daemon=True)
        dispatcher.start()
        try:
            yield
        finally:
            stopped.set()
            dispatcher.join(timeout=30)
            lifecycle.__exit__(None, None, None)

    return create_app(runtime, auth, queue, vault, settings.service_name, knowledge, lifespan=lifespan)


def worker(settings, catalog_factory):
    """解密任务委托凭据并验证所有者，再消费索引事件或执行 Agent。"""
    with components(settings, catalog_factory) as (runtime, auth, queue, vault, knowledge):

        def handle(run_id):
            if run_id.lstrip().startswith("{"):
                run_id = ingest_document_event(runtime.store, vault, run_id)
            run = runtime.store.get(run_id)
            if run["status"] in {
                "success",
                "failed",
                "cancelled",
                "action_required",
                "input_required",
                "authentication_required",
            }:
                return
            value = runtime.store.redis.get(runtime.store.key("credential", run_id))
            if value is None:
                runtime.store.update(
                    run_id, status="authentication_required", error="User authorization expired; reauthorize task"
                )
                return
            from fastapi import HTTPException

            try:
                principal = auth.authenticate(vault.decrypt(value.encode()).decode())
            except HTTPException:
                runtime.store.update(
                    run_id, status="authentication_required", error="User authorization expired; reauthorize task"
                )
                return
            if principal.user_id != run["userId"]:
                runtime.store.update(run_id, status="failed", error="Delegated identity does not match task owner")
                return
            if run["request"].get("kind") == "knowledge-index":
                try:
                    runtime.store.update(run_id, status="running")
                    operation = knowledge.sync if run["request"].get("sourceEvent") else knowledge.index
                    result = operation(
                        principal,
                        run["request"]["documentId"],
                        run["request"]["knowledgeBaseId"],
                        run["request"]["strategy"],
                    )
                    runtime.store.update(run_id, status="success", result=result)
                except Exception as exc:
                    runtime.store.update(run_id, status="failed", error=type(exc).__name__ + ": " + str(exc))
            else:
                runtime.execute(run_id, principal)

        queue.consume(handle)
