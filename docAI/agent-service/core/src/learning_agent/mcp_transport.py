"""MCP SDK v2.3.0 simple-tool server / stdio client adapted to owned Agent tasks.

The host owns human approval and checkpoints. The private stdio child owns the
business handlers; it never exposes a network listener or receives model text as
an executable command. See REFERENCE_MAPPING.md for upstream file mappings.
"""

import json
import os
import sys
from contextlib import contextmanager
from contextvars import ContextVar
from dataclasses import dataclass
from functools import partial

import anyio
import httpx
from anyio.from_thread import start_blocking_portal
from cryptography.fernet import Fernet
from fastapi import HTTPException
from mcp import Client, MCPError, StdioServerParameters, types
from mcp.server import Server
from mcp.server.stdio import stdio_server
from pydantic import SecretStr

from .auth import Authenticator
from .tools import ToolContext

AUTHENTICATION_REQUIRED = -32001
AUTH_NOT_DISPATCHED = {"authentication_required": True, "tool_dispatched": False}


class MCPAuthenticationRequired(PermissionError):
    """Only the server's pre-dispatch JWT check may raise this recoverable failure."""


class MCPToolError(RuntimeError):
    """A business-tool failure, with the original bounded READ retry decision."""

    def __init__(self, message, retryable=False):
        super().__init__(message)
        self.retryable = retryable


@dataclass
class Connection:
    portal: object
    client: Client
    owner: str
    run_id: str


class MCPToolExecutor:
    """Bridge synchronous graph nodes to one async SDK connection per execution.

    ContextVar follows LangGraph's node context across worker threads, so two
    simultaneous users cannot overwrite each other's client or delegated actor.
    """

    def __init__(self, settings, registry, server_module="app.mcp_server"):
        self.settings = settings
        self.registry = registry
        self.server_module = server_module
        self.connection = ContextVar("mcp_connection")

    @contextmanager
    def session(self, principal, run_id):
        """为一次执行绑定委托身份和连接；检查点暂停、结束或异常都会关闭子进程。"""
        env = os.environ.copy()
        for name, value in self.settings:
            env[name.upper()] = value.get_secret_value() if isinstance(value, SecretStr) else str(value)
        # Credentials stay out of graph state, tool schemas, arguments and logs.
        delegated = json.dumps({"token": principal.bearer.get_secret_value(), "run_id": run_id}).encode()
        env["AGENT_MCP_CONTEXT"] = Fernet(self.settings.token_vault_key.get_secret_value()).encrypt(delegated).decode()
        server = StdioServerParameters(command=sys.executable, args=["-m", self.server_module], env=env)
        host_error = None
        with start_blocking_portal() as portal:
            with portal.wrap_async_context_manager(
                Client(server, read_timeout_seconds=self.settings.task_timeout)
            ) as client:
                token = self.connection.set(Connection(portal, client, principal.user_id, run_id))
                try:
                    yield
                except BaseException as exc:
                    # SDK task groups otherwise wrap host errors in ExceptionGroup.
                    # Close the transport normally, then preserve the host error type.
                    host_error = exc
                finally:
                    self.connection.reset(token)
        if host_error is not None:
            raise host_error

    def _owned(self, principal, run_id=None):
        connection = self.connection.get()
        if connection.owner != principal.user_id or (run_id is not None and connection.run_id != run_id):
            raise PermissionError("MCP session owner or task mismatch")
        return connection

    @staticmethod
    def _request(connection, callback):
        try:
            return connection.portal.call(callback)
        except MCPError as exc:
            if exc.code == AUTHENTICATION_REQUIRED and exc.data == AUTH_NOT_DISPATCHED:
                raise MCPAuthenticationRequired(exc.message) from exc
            raise

    def list(self, principal):
        """从 MCP 发现工具，再合并宿主声明的审批、角色与幂等策略。"""
        connection = self._owned(principal)
        response = self._request(connection, connection.client.list_tools)
        policies = {tool["name"]: tool for tool in self.registry.list(principal)}
        tools = [policies["user.ask"]] if "user.ask" in policies else []
        for tool in response.tools:
            policy = policies[tool.name]
            tools.append({**policy, "description": tool.description, "input_schema": tool.input_schema})
        return tools

    def execute(self, name, context, arguments):
        """审批由调用者先完成；身份不进业务参数，步骤标识通过协议元数据传递。"""
        connection = self._owned(context.principal, context.run_id)
        self.registry.authorize(name, context.principal, arguments)
        if name == "user.ask":
            return self.registry.execute(name, context, arguments)
        call = partial(
            connection.client.call_tool,
            name,
            arguments,
            meta={
                "learning_agent/step_id": context.step_id,
                "learning_agent/knowledge_base_id": context.knowledge_base_id,
            },
        )
        response = self._request(connection, call)
        payload = response.structured_content
        if response.is_error:
            raise MCPToolError(payload["error"], payload["retryable"])
        return payload["result"]


def serve(settings, catalog_factory):
    """Run the project's fixed tool catalog behind the official stdio server.

    The launching host is trusted and binds one encrypted Java access token to
    this process. This is local delegation, not an HTTP MCP OAuth token proxy.
    """
    from .bootstrap import catalog_components

    delegated = json.loads(
        Fernet(settings.token_vault_key.get_secret_value()).decrypt(os.environ.pop("AGENT_MCP_CONTEXT").encode())
    )
    auth = Authenticator(settings.jwt_public_key.read_bytes(), settings.jwt_issuer, settings.jwt_audience)

    def authenticate():
        # A distinct protocol error proves no business handler has been entered.
        try:
            return auth.authenticate(delegated["token"])
        except HTTPException as exc:
            raise MCPError(
                AUTHENTICATION_REQUIRED, "User authorization expired; reauthorize task", data=AUTH_NOT_DISPATCHED
            ) from exc

    with catalog_components(settings, catalog_factory) as (registry, _knowledge, _redis, _model):

        async def list_tools(ctx, params):
            principal = authenticate()
            return types.ListToolsResult(
                tools=[
                    types.Tool(name=tool["name"], description=tool["description"], input_schema=tool["input_schema"])
                    for tool in registry.list(principal)
                    if tool["name"] != "user.ask"
                ]
            )

        async def call_tool(ctx, params):
            principal = authenticate()
            try:
                if params.name == "user.ask":
                    raise PermissionError("Human input belongs to the host workflow")
                metadata = params.meta or {}
                context = ToolContext(
                    principal,
                    delegated["run_id"],
                    metadata["learning_agent/step_id"],
                    metadata.get("learning_agent/knowledge_base_id", "default"),
                )
                result = await anyio.to_thread.run_sync(registry.execute, params.name, context, params.arguments or {})
                payload, failed = {"result": result}, False
            except Exception as exc:
                retryable = isinstance(exc, httpx.TimeoutException) or (
                    isinstance(exc, httpx.HTTPStatusError) and exc.response.status_code >= 500
                )
                payload, failed = {"error": type(exc).__name__ + ": " + str(exc), "retryable": retryable}, True
            return types.CallToolResult(
                content=[types.TextContent(type="text", text=json.dumps(payload, ensure_ascii=False))],
                structured_content=payload,
                is_error=failed,
            )

        server = Server(settings.service_name + "-tools", on_list_tools=list_tools, on_call_tool=call_tool)

        async def run():
            async with stdio_server() as (reader, writer):
                await server.run(reader, writer, server.create_initialization_options())

        anyio.run(run)
