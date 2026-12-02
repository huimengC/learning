"""Integration: actual RedisSaver setup/restart, using an isolated Redis8 endpoint."""

import os
import uuid

import pytest
from langgraph.checkpoint.redis import RedisSaver
from redis import Redis

from learning_agent.runtime import AgentRuntime
from learning_agent.schemas import Plan, PlanStep, Principal, RunRequest, ToolDefinition
from learning_agent.store import RunStore
from learning_agent.tools import ToolRegistry


@pytest.mark.skipif(not os.getenv("TEST_AGENT_REDIS_URL"), reason="Set TEST_AGENT_REDIS_URL to isolated Redis8")
def test_real_redis_checkpoint_resumes_on_new_runtime():
    url = os.environ["TEST_AGENT_REDIS_URL"]
    redis = Redis.from_url(url, decode_responses=True)
    namespace = "integration-" + uuid.uuid4().hex
    store = RunStore(redis, namespace)
    user = Principal(user_id="7", scopes={"agent:run", "file:write"}, bearer="not-checkpointed")
    registry = ToolRegistry()
    calls = []
    registry.register(
        ToolDefinition(
            name="delete",
            description="delete",
            required_scopes=["file:write"],
            requires_confirmation=True,
            risk_level="DESTRUCTIVE",
        ),
        lambda c, a: calls.append(c.principal.user_id) or {"done": True},
    )

    class Model:
        def plan(self, *a):
            return Plan(steps=[PlanStep(id="s1", tool="delete")])

        def answer(self, *a):
            return "done"

    run_id = None
    try:
        with RedisSaver.from_conn_string(url) as saver:
            saver.setup()
            runtime = AgentRuntime(store, registry, Model(), saver)
            run = runtime.submit(RunRequest(task="delete"), user)
            run_id = run["runId"]
            paused = runtime.execute(run_id, user)
            assert paused["status"] == "action_required" and calls == []
            token = paused["approval"]["token"]
        with RedisSaver.from_conn_string(url) as saver:
            saver.setup()
            runtime = AgentRuntime(store, registry, Model(), saver)
            runtime.resume(run_id, user, token, True)
            assert runtime.execute(run_id, user)["status"] == "success"
            assert calls == ["7"]
            saver.delete_thread(run_id)
    finally:
        keys = list(redis.scan_iter(namespace + ":*"))
        if keys:
            redis.delete(*keys)
        redis.close()
