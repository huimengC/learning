"""Reference: FastAPI JWT/tutorial tests and LangGraph persisted-thread tests."""

import time

import fakeredis
import jwt
import pytest
from cryptography.fernet import Fernet
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from fastapi.testclient import TestClient
from langgraph.checkpoint.memory import InMemorySaver

from learning_agent.api import create_app
from learning_agent.auth import Authenticator
from learning_agent.runtime import AgentRuntime
from learning_agent.schemas import Plan
from learning_agent.store import RunStore
from learning_agent.tools import ToolRegistry


class Queue:
    def __init__(self):
        self.jobs = []

    def publish(self, run_id):
        self.jobs.append(run_id)


class Model:
    def plan(self, *args):
        return Plan()

    def answer(self, *args):
        return "answered"


@pytest.fixture
def setup():
    key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    pub = key.public_key().public_bytes(serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo)
    auth = Authenticator(pub, "docAI", "docAI-api")
    store = RunStore(fakeredis.FakeRedis(decode_responses=True), "api")
    runtime = AgentRuntime(store, ToolRegistry(), Model(), InMemorySaver())
    queue = Queue()
    vault = Fernet(Fernet.generate_key())
    client = TestClient(create_app(runtime, auth, queue, vault, project="docAI"))

    def token(user="7", **kwargs):
        return jwt.encode(
            {
                "sub": user,
                "iss": "docAI",
                "aud": "docAI-api",
                "token_use": "access",
                "exp": int(time.time()) + 600,
                "scope": "agent:run agent:tools",
                **kwargs,
            },
            key,
            algorithm="RS256",
        )

    return client, runtime, queue, token


def test_api_requires_verified_token_and_access_purpose(setup):
    client, rt, q, token = setup
    assert client.get("/api/v1/agent/tools").status_code == 401
    assert (
        client.get("/api/v1/agent/tools", headers={"Authorization": "Bearer " + token(token_use="refresh")}).status_code
        == 401
    )
    assert (
        client.get("/api/v1/agent/tools", headers={"Authorization": "Bearer " + token(aud="other")}).status_code == 401
    )


def test_openapi_declares_the_actual_bearer_access_contract(setup):
    client, *_ = setup
    schema = client.get("/openapi.json").json()
    assert schema["components"]["securitySchemes"]["HTTPBearer"] == {"type": "http", "scheme": "bearer"}
    assert schema["paths"]["/api/v1/agent/runs"]["post"]["security"] == [{"HTTPBearer": []}]


def test_java_uppercase_role_matches_the_tool_role_contract(setup):
    client, rt, queue, token = setup
    assert rt.api_auth.authenticate(token(role="ADMIN")).role == "admin"


def test_accepted_run_survives_broker_outage_and_dispatcher_recreation(setup):
    from learning_agent.queue import DispatchOutbox

    client, rt, queue, token = setup
    original = queue.publish
    queue.publish = lambda run_id: (_ for _ in ()).throw(OSError("broker unavailable"))
    response = client.post(
        "/api/v1/agent/runs", json={"task": "durable delivery"}, headers={"Authorization": "Bearer " + token()}
    )
    assert response.status_code == 202
    run_id = response.json()["data"]["runId"]
    assert rt.store.get(run_id)["status"] == "queued"
    assert rt.store.redis.zcard(rt.store.key("dispatch", "pending")) == 1
    queue.publish = original
    DispatchOutbox(rt.store, queue).flush(now=time.time() + 10)
    assert queue.jobs == [run_id]
    assert rt.store.redis.zcard(rt.store.key("dispatch", "pending")) == 0


def test_cancelled_task_is_removed_from_pending_dispatch(setup):
    from learning_agent.queue import DispatchOutbox

    client, rt, queue, token = setup
    queue.publish = lambda run_id: (_ for _ in ()).throw(OSError("broker unavailable"))
    headers = {"Authorization": "Bearer " + token()}
    run_id = client.post("/api/v1/agent/runs", json={"task": "cancel queued"}, headers=headers).json()["data"]["runId"]
    client.post("/api/v1/agent/runs/" + run_id + "/cancel", headers=headers)
    queue.publish = lambda run_id: pytest.fail("Cancelled task was dispatched")
    DispatchOutbox(rt.store, queue).flush(now=time.time() + 10)
    assert rt.store.redis.zcard(rt.store.key("dispatch", "pending")) == 0


def test_expired_delegation_closes_legacy_polling_with_an_explicit_authentication_state(setup):
    from learning_agent.schemas import RunRequest

    client, rt, queue, token = setup
    principal = rt.api_auth.authenticate(token())
    run = rt.submit(RunRequest(task="resume after login"), principal)
    rt.store.update(run["runId"], status="authentication_required", error="Reauthorize task")
    response = client.get("/api/ai/async/jobs/" + run["runId"], headers={"Authorization": "Bearer " + token()})
    body = response.json()["data"]
    assert body["status"] == "success"
    assert body["result"]["status"] == "authentication_required"
    assert body["result"]["error"] == "Reauthorize task"


def test_submit_is_durable_owned_and_rejects_client_user_id(setup):
    client, rt, q, token = setup
    h = {"Authorization": "Bearer " + token()}
    assert client.post("/api/v1/agent/runs", json={"task": "hello", "userId": "8"}, headers=h).status_code == 422
    response = client.post("/api/v1/agent/runs", json={"task": "hello"}, headers=h)
    assert response.status_code == 202
    run = response.json()["data"]
    assert run["runId"] in q.jobs
    assert (
        client.get("/api/v1/agent/runs/" + run["runId"], headers={"Authorization": "Bearer " + token("8")}).status_code
        == 403
    )
    assert (
        client.post("/api/v1/agent/runs/" + run["runId"] + "/cancel", headers=h).json()["data"]["status"] == "cancelled"
    )


def test_conversation_is_owned_and_sse_replays_events(setup):
    client, rt, q, token = setup
    h = {"Authorization": "Bearer " + token()}
    cid = client.post("/api/v1/agent/conversations", headers=h).json()["data"]["conversationId"]
    assert (
        client.post(
            "/api/v1/agent/runs",
            headers={"Authorization": "Bearer " + token("8")},
            json={"task": "hi", "conversationId": cid},
        ).status_code
        == 403
    )
    rid = client.post("/api/v1/agent/runs", headers=h, json={"task": "hi", "conversationId": cid}).json()["data"][
        "runId"
    ]
    rt.execute(rid, rt.api_auth.authenticate(token()))
    events = client.get("/api/v1/agent/runs/" + rid + "/events", headers=h)
    assert events.status_code == 200 and "event: success" in events.text
    assert "Bearer" not in events.text


def test_user_input_resume_still_requires_separate_bound_write_approval(setup):
    from learning_agent.schemas import PlanStep, ToolDefinition

    client, rt, queue, token = setup
    bearer = token(scope="agent:run agent:tools file:write")
    headers = {"Authorization": "Bearer " + bearer}
    calls = []
    rt.registry.register(
        ToolDefinition(
            name="delete",
            description="delete",
            required_scopes=["file:write"],
            requires_confirmation=True,
            risk_level="DESTRUCTIVE",
            input_schema={
                "type": "object",
                "properties": {"id": {"type": "integer"}},
                "required": ["id"],
                "additionalProperties": False,
            },
        ),
        lambda context, args: calls.append(args) or {"deleted": args["id"]},
    )
    rt.model.plan = lambda *args: Plan(steps=[PlanStep(id="write", tool="delete")])
    run_id = client.post("/api/v1/agent/runs", json={"task": "delete"}, headers=headers).json()["data"]["runId"]
    principal = rt.api_auth.authenticate(bearer)
    assert rt.execute(run_id, principal)["status"] == "input_required"
    url = "/api/v1/agent/runs/" + run_id + "/resume"
    assert (
        client.post(url, json={"input": {"id": 7}}, headers={"Authorization": "Bearer " + token("8")}).status_code
        == 403
    )
    assert client.post(url, json={"input": {"id": 7}}, headers=headers).status_code == 202
    paused = rt.execute(run_id, principal)
    assert paused["status"] == "action_required" and calls == []
    approval = paused["approval"]["token"]
    assert client.post(url, json={"token": approval, "approved": True}, headers=headers).status_code == 202
    assert rt.execute(run_id, principal)["status"] == "success"
    assert calls == [{"id": 7}]
    assert client.post(url, json={"token": approval, "approved": True}, headers=headers).status_code == 409
