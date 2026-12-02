"""Official SDK stdio transport exercised across an actual Python process boundary."""

import os
import time
from pathlib import Path

import jwt
import pytest
from cryptography.fernet import Fernet
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from mcp_fixture import catalog
from pydantic import SecretStr

from learning_agent.auth import Authenticator
from learning_agent.mcp_transport import MCPToolExecutor
from learning_agent.settings import Settings
from learning_agent.tools import ToolContext


@pytest.fixture
def setup_mcp(tmp_path, monkeypatch):
    key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    public = key.public_key().public_bytes(serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo)
    path = tmp_path / "public.pem"
    path.write_bytes(public)
    settings = Settings(
        _env_file=None,
        service_name="mcp-test",
        jwt_public_key=path,
        jwt_issuer="test",
        jwt_audience="test-api",
        model_api_key=SecretStr("offline"),
        java_service_token=SecretStr("test-service"),
        token_vault_key=SecretStr(Fernet.generate_key().decode()),
        java_base_url="http://127.0.0.1:9",
        redis_url="redis://127.0.0.1:9/0",
    )
    now = int(time.time())

    def principal(user="7", scope="agent:run shop:read", expires_in=300):
        token = jwt.encode(
            {
                "sub": user,
                "iss": "test",
                "aud": "test-api",
                "token_use": "access",
                "scope": scope,
                "iat": now,
                "exp": int(time.time()) + expires_in,
            },
            key,
            algorithm="RS256",
        )
        return Authenticator(public, "test", "test-api").authenticate(token)

    registry, _ = catalog(settings, {}, None)
    executor = MCPToolExecutor(settings, registry, server_module="mcp_fixture")
    monkeypatch.setenv("PYTHONPATH", str(Path(__file__).parent) + os.pathsep + str(Path(__file__).parents[1] / "src"))
    return executor, principal


def test_real_mcp_discovers_and_invokes_owned_tool(setup_mcp):
    executor, principal = setup_mcp
    p = principal()
    with executor.session(p, "run-one"):
        tools = executor.list(p)
        assert {tool["name"] for tool in tools} == {"user.ask", "shop.detail", "shop.update"}
        from functools import partial

        connection = executor.connection.get()
        denied = connection.portal.call(
            partial(connection.client.call_tool, "admin.secret", {}, meta={"learning_agent/step_id": "denied"})
        )
        assert denied.is_error and "role denied" in denied.structured_content["error"]
        result = executor.execute("shop.detail", ToolContext(p, "run-one", "step-one"), {"id": 9})
        assert result == {"id": 9, "owner": "7", "runId": "run-one", "stepId": "step-one"}
        with pytest.raises(Exception, match="(?i)(scope|role|denied|unknown|not found)"):
            executor.execute("admin.secret", ToolContext(p, "run-one", "step-two"), {})


def test_mcp_sessions_do_not_share_actor_or_run(setup_mcp):
    executor, principal = setup_mcp
    for owner in ("7", "8"):
        p = principal(owner)
        with executor.session(p, "run-" + owner):
            assert executor.execute("shop.detail", ToolContext(p, "run-" + owner, "step"), {"id": 1})["owner"] == owner
            with pytest.raises(PermissionError):
                executor.execute("shop.detail", ToolContext(principal("99"), "run-" + owner, "step"), {"id": 1})


def test_mcp_graph_approval_and_input_resume(setup_mcp):
    import fakeredis
    from langgraph.checkpoint.memory import InMemorySaver
    from test_runtime import Model

    from learning_agent.runtime import AgentRuntime
    from learning_agent.schemas import PlanStep, RunRequest
    from learning_agent.store import RunStore

    executor, principal = setup_mcp
    p = principal()
    steps = [
        PlanStep(id="ask", tool="user.ask", arguments={"question": "Which shop?"}),
        PlanStep(id="write", tool="shop.update", arguments={"id": "{{#ask.answer.id#}}"}, depends_on=["ask"]),
    ]
    rt = AgentRuntime(
        RunStore(fakeredis.FakeRedis(decode_responses=True), "mcp-test"),
        executor.registry,
        Model(steps),
        InMemorySaver(),
        tool_executor=executor,
    )
    run = rt.submit(RunRequest(task="update"), p)
    run_id = run["runId"]
    assert rt.execute(run_id, p)["status"] == "input_required"
    rt.resume(run_id, p, user_input={"id": 8})
    paused = rt.execute(run_id, p)
    assert paused["status"] == "action_required", paused.get("error")
    assert paused["approval"]["arguments"] == {"id": 8}
    rt.resume(run_id, p, token=paused["approval"]["token"], approved=True)
    result = rt.execute(run_id, p)
    assert result["status"] == "success", result.get("error")
    assert result["result"]["write"] == {"updated": 8, "owner": "7"}
    state = rt.graph.get_state({"configurable": {"thread_id": run_id}}).values
    assert p.bearer.get_secret_value() not in str(state)
    assert rt.execute(run_id, p)["status"] == "success"


def test_concurrent_mcp_sessions_keep_context_local(setup_mcp):
    from concurrent.futures import ThreadPoolExecutor

    executor, principal = setup_mcp

    def invoke(owner):
        p = principal(owner)
        with executor.session(p, "parallel-" + owner):
            return executor.execute("shop.detail", ToolContext(p, "parallel-" + owner, "s"), {"id": 1})

    with ThreadPoolExecutor(max_workers=2) as pool:
        results = list(pool.map(invoke, ["7", "8"]))
    assert [result["owner"] for result in results] == ["7", "8"]
    assert [result["runId"] for result in results] == ["parallel-7", "parallel-8"]
    with pytest.raises(LookupError):
        executor.connection.get()


@pytest.mark.parametrize("phase", ["discovery", "dispatch"])
def test_expired_mcp_identity_pauses_and_can_be_reauthorized(setup_mcp, phase):
    import fakeredis
    from langgraph.checkpoint.memory import InMemorySaver
    from test_runtime import Model

    from learning_agent.runtime import AgentRuntime
    from learning_agent.schemas import PlanStep, RunRequest
    from learning_agent.store import RunStore

    executor, principal = setup_mcp
    p = principal(expires_in=3 if phase == "discovery" else 20)

    class ExpiringPlanner(Model):
        def plan(self, *args):
            if phase == "dispatch":
                expiry = jwt.decode(p.bearer.get_secret_value(), options={"verify_signature": False})["exp"]
                time.sleep(max(0, expiry - time.time() + 0.1))
            return super().plan(*args)

    model = ExpiringPlanner([PlanStep(id="read", tool="shop.detail", arguments={"id": 9})])
    rt = AgentRuntime(
        RunStore(fakeredis.FakeRedis(decode_responses=True), "auth-expiry"),
        executor.registry,
        model,
        InMemorySaver(),
        tool_executor=executor,
    )
    run_id = rt.submit(RunRequest(task="read"), p)["runId"]
    if phase == "discovery":
        expiry = jwt.decode(p.bearer.get_secret_value(), options={"verify_signature": False})["exp"]
        time.sleep(max(0, expiry - time.time() + 0.1))
    paused = rt.execute(run_id, p)
    assert paused["status"] == "authentication_required", paused.get("error")
    fresh = principal()
    rt.model = Model(model.steps)
    # The HTTP reauthorize route performs this owned status transition then enqueues the same run.
    rt.store.update(run_id, status="queued", error=None)
    result = rt.execute(run_id, fresh)
    assert result["status"] == "success", result.get("error")
    assert result["result"]["read"]["owner"] == fresh.user_id
