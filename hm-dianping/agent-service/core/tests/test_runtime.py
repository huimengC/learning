"""Reference: LangGraph interrupt tests + redis-py pipeline tests; no external models."""

import fakeredis
import pytest
from langgraph.checkpoint.memory import InMemorySaver

from learning_agent.runtime import AgentRuntime
from learning_agent.schemas import Plan, PlanStep, Principal, RunRequest, ToolDefinition
from learning_agent.store import RunStore
from learning_agent.tools import ToolRegistry


class Model:
    def __init__(self, steps):
        self.steps = steps

    def plan(self, task, tools, history, results):
        return Plan(steps=self.steps)

    def answer(self, task, results, history):
        return "verified: " + str(results)


@pytest.fixture
def principal():
    return Principal(user_id="7", scopes={"agent:run", "shop:read", "file:write"}, bearer="secret-token")


def runtime(steps, principal, confirm=False, redis=None, saver=None):
    calls = []
    registry = ToolRegistry()
    registry.register(
        ToolDefinition(
            name="shop.detail",
            description="shop",
            required_scopes=["shop:read"],
            input_schema={
                "type": "object",
                "properties": {"id": {"type": "integer"}},
                "required": ["id"],
                "additionalProperties": False,
            },
        ),
        lambda ctx, args: calls.append(args) or {"name": "shop-7"},
    )
    registry.register(
        ToolDefinition(
            name="file.delete",
            description="delete",
            required_scopes=["file:write"],
            requires_confirmation=True,
            risk_level="DESTRUCTIVE",
            idempotent=True,
            input_schema={
                "type": "object",
                "properties": {"id": {"type": "integer"}},
                "required": ["id"],
                "additionalProperties": False,
            },
        ),
        lambda ctx, args: calls.append(args) or {"deleted": True},
    )
    store = RunStore(redis or fakeredis.FakeRedis(decode_responses=True), "test")
    rt = AgentRuntime(store, registry, Model(steps), saver or InMemorySaver())
    return rt, calls


def test_plan_executes_real_registered_tool_and_records_result(principal):
    rt, calls = runtime([PlanStep(id="s1", tool="shop.detail", arguments={"id": 7})], principal)
    run = rt.submit(RunRequest(task="shop"), principal)
    result = rt.execute(run["runId"], principal)
    assert result["status"] == "success"
    assert calls == [{"id": 7}]
    assert "shop-7" in result["answer"]
    assert "secret-token" not in str(rt.graph.get_state({"configurable": {"thread_id": run["runId"]}}).values)


def test_completed_tool_result_remains_visible_if_answer_generation_fails(principal):
    rt, calls = runtime([PlanStep(id="s1", tool="shop.detail", arguments={"id": 7})], principal)

    def unavailable_answer(*args):
        raise RuntimeError("model unavailable after tool completed")

    rt.model.answer = unavailable_answer
    run = rt.submit(RunRequest(task="shop"), principal)
    result = rt.execute(run["runId"], principal)
    assert result["status"] == "failed"
    assert result["result"]["s1"] == {"name": "shop-7"}


def test_cancel_during_tool_keeps_completed_effect_visible_and_stays_cancelled(principal):
    rt, calls = runtime([PlanStep(id="s1", tool="shop.detail", arguments={"id": 7})], principal)
    run = rt.submit(RunRequest(task="shop"), principal)

    def finish_after_cancel(context, arguments):
        rt.cancel(run["runId"], principal)
        calls.append(arguments)
        return {"name": "shop-7"}

    rt.registry.handlers["shop.detail"] = finish_after_cancel
    result = rt.execute(run["runId"], principal)
    assert result["status"] == "cancelled"
    assert result["result"]["s1"] == {"name": "shop-7"}


def test_missing_parameters_pause_and_resume_the_frozen_step(principal):
    rt, calls = runtime([PlanStep(id="s1", tool="shop.detail", arguments={})], principal)
    run = rt.submit(RunRequest(task="shop"), principal)
    paused = rt.execute(run["runId"], principal)
    assert paused["status"] == "input_required"
    rt.resume(run["runId"], principal, user_input={"id": 7})
    assert rt.execute(run["runId"], principal)["status"] == "success"
    assert calls == [{"id": 7}]


def test_registered_human_question_can_supply_a_later_tool_argument(principal):
    rt, calls = runtime(
        [
            PlanStep(id="question", tool="user.ask", arguments={"question": "Which shop?"}),
            PlanStep(
                id="shop", tool="shop.detail", arguments={"id": "{{#question.answer.id#}}"}, depends_on=["question"]
            ),
        ],
        principal,
    )
    run = rt.submit(RunRequest(task="shop"), principal)
    assert rt.execute(run["runId"], principal)["status"] == "input_required"
    rt.resume(run["runId"], principal, user_input={"id": 7})
    assert rt.execute(run["runId"], principal)["status"] == "success"
    assert calls == [{"id": 7}]


def test_approval_pauses_and_survives_runtime_recreation(principal):
    redis = fakeredis.FakeRedis(decode_responses=True)
    saver = InMemorySaver()
    steps = [PlanStep(id="s1", tool="file.delete", arguments={"id": 7})]
    rt, calls = runtime(steps, principal, redis=redis, saver=saver)
    run = rt.submit(RunRequest(task="delete"), principal)
    paused = rt.execute(run["runId"], principal)
    assert paused["status"] == "action_required" and calls == []
    token = paused["approval"]["token"]
    rt2, calls2 = runtime(steps, principal, redis=redis, saver=saver)
    rt2.resume(run["runId"], principal, token, True)
    assert rt2.execute(run["runId"], principal)["status"] == "success"
    assert calls2 == [{"id": 7}]
    with pytest.raises(ValueError):
        rt2.resume(run["runId"], principal, token, True)


def test_scope_failure_prevents_tool_call(principal):
    p = principal.model_copy(update={"scopes": {"agent:run"}})
    rt, calls = runtime([PlanStep(id="s1", tool="shop.detail", arguments={"id": 7})], p)
    run = rt.submit(RunRequest(task="shop"), p)
    assert rt.execute(run["runId"], p)["status"] == "failed"
    assert calls == []


def test_run_owner_is_required_for_query_cancel_and_resume(principal):
    rt, _ = runtime([], principal)
    run = rt.submit(RunRequest(task="hello"), principal)
    stranger = principal.model_copy(update={"user_id": "8"})
    with pytest.raises(PermissionError):
        rt.store.require(run["runId"], stranger.user_id)
    with pytest.raises(PermissionError):
        rt.cancel(run["runId"], stranger)


def test_cancelled_run_never_executes_or_becomes_success(principal):
    rt, calls = runtime([PlanStep(id="s1", tool="shop.detail", arguments={"id": 7})], principal)
    run = rt.submit(RunRequest(task="shop"), principal)
    rt.cancel(run["runId"], principal)
    assert rt.execute(run["runId"], principal)["status"] == "cancelled"
    assert calls == []


def test_tool_schema_rejects_model_supplied_identity(principal):
    rt, calls = runtime([PlanStep(id="s1", tool="shop.detail", arguments={"id": 7, "userId": "8"})], principal)
    run = rt.submit(RunRequest(task="shop"), principal)
    assert rt.execute(run["runId"], principal)["status"] == "failed"
    assert calls == []


def test_plan_dependencies_resolve_only_prior_results(principal):
    rt, calls = runtime(
        [
            PlanStep(id="s1", tool="shop.detail", arguments={"id": 7}),
            PlanStep(id="s2", tool="shop.detail", arguments={"id": "{{#s1.id#}}"}, depends_on=["s1"]),
        ],
        principal,
    )
    # Invalid unresolved path must fail instead of silently changing the target.
    run = rt.submit(RunRequest(task="lookup"), principal)
    assert rt.execute(run["runId"], principal)["status"] == "failed"
    assert calls == [{"id": 7}]


def test_dry_run_does_not_execute_a_read_or_write_tool(principal):
    rt, calls = runtime([PlanStep(id="s1", tool="shop.detail", arguments={"id": 7})], principal)
    run = rt.submit(RunRequest(task="plan only", dryRun=True), principal)
    result = rt.execute(run["runId"], principal)
    assert result["status"] == "success" and result["plan"] and calls == []


def test_approval_cannot_be_used_for_other_run_or_user(principal):
    rt, calls = runtime([PlanStep(id="s1", tool="file.delete", arguments={"id": 7})], principal)
    one = rt.submit(RunRequest(task="one"), principal)
    two = rt.submit(RunRequest(task="two"), principal)
    paused1 = rt.execute(one["runId"], principal)
    paused2 = rt.execute(two["runId"], principal)
    with pytest.raises(ValueError):
        rt.resume(two["runId"], principal, paused1["approval"]["token"], True)
    assert calls == [] and paused2["status"] == "action_required"


def test_proven_predispatch_auth_failure_releases_write_marker(principal):
    from contextlib import nullcontext

    rt, calls = runtime([PlanStep(id="write", tool="file.delete", arguments={"id": 7})], principal)
    rt.registry.definitions["file.delete"].idempotent = False

    class Executor:
        expired = True

        def session(self, *args):
            return nullcontext()

        def list(self, p):
            return rt.registry.list(p)

        def execute(self, *args):
            if self.expired:
                from learning_agent.mcp_transport import MCPAuthenticationRequired

                raise MCPAuthenticationRequired("Access token expired before tool dispatch")
            return rt.registry.execute(*args)

    executor = Executor()
    rt.tools = rt.tool_executor = executor
    run_id = rt.submit(RunRequest(task="delete"), principal)["runId"]
    approval = rt.execute(run_id, principal)["approval"]
    rt.resume(run_id, principal, token=approval["token"], approved=True)
    assert rt.execute(run_id, principal)["status"] == "authentication_required"
    assert calls == []
    assert rt.store.redis.get(rt.store.key("effect", run_id + ":write")) is None
    executor.expired = False
    rt.store.update(run_id, status="queued", error=None)
    assert rt.execute(run_id, principal)["status"] == "success"
    assert calls == [{"id": 7}]


def test_dispatched_write_failure_keeps_uncertain_effect_marker(principal):
    rt, calls = runtime([PlanStep(id="write", tool="file.delete", arguments={"id": 7})], principal)
    rt.registry.definitions["file.delete"].idempotent = False

    def write_then_disconnect(context, arguments):
        calls.append(arguments)
        raise TimeoutError("business write outcome unknown")

    rt.registry.handlers["file.delete"] = write_then_disconnect
    run_id = rt.submit(RunRequest(task="delete"), principal)["runId"]
    approval = rt.execute(run_id, principal)["approval"]
    rt.resume(run_id, principal, token=approval["token"], approved=True)
    assert rt.execute(run_id, principal)["status"] == "failed"
    assert rt.store.redis.get(rt.store.key("effect", run_id + ":write")) == "started"
    assert calls == [{"id": 7}]
