"""Actual Java HTTP + MySQL + Redis; deterministic planner, no online model credentials.

References: existing AgentBusinessSecurityTest and FastAPI JWT/TestClient examples.
Enable ONLY against the disposable Java test instance described in README.
"""
import os
from pathlib import Path
from types import SimpleNamespace
import httpx
import pytest
from pydantic import SecretStr
from redis import Redis
from langgraph.checkpoint.redis import RedisSaver
from learning_agent.auth import Authenticator
from learning_agent.runtime import AgentRuntime
from learning_agent.schemas import Plan, PlanStep, RunRequest
from learning_agent.store import RunStore
from learning_agent.tools import ToolContext
from app.tools.catalog import create_catalog


@pytest.mark.skipif(not os.getenv("HMDP_JAVA_TEST_URL"), reason="Requires isolated Java/MySQL/Redis fixture")
def test_java_minted_token_real_catalog_approval_and_checkpoint():
    url = os.environ["HMDP_JAVA_TEST_URL"]
    public_key = Path(os.environ["HMDP_TEST_PUBLIC_KEY"]).read_bytes()
    service_token = Path(os.environ["HMDP_TEST_SERVICE_TOKEN_FILE"]).read_text()
    with httpx.Client(base_url=url, timeout=5) as client:
        exchange = client.post("/api/v1/agent/token", headers={"authorization":"offline-integration"})
        exchange.raise_for_status()
        token = exchange.json()["data"]["accessToken"]
        principal = Authenticator(public_key, "hm-dianping", "hm-agent-api").authenticate(token)
        assert principal.user_id == "7"
        settings = SimpleNamespace(java_service_token=SecretStr(service_token))
        catalog, _ = create_catalog(settings, {"java":client}, None)
        context = ToolContext(principal, "offline-catalog", "read")
        assert catalog.execute("shop.detail", context, {"id":1})["id"] == 1
        assert isinstance(catalog.execute("order.list", context, {}), list)
        assert isinstance(catalog.execute("customer.policy.search", context, {"query":"not-published"}), list)
        denied = client.get("/internal/agent/shop/1", headers={"Authorization":"Bearer "+token})
        assert denied.status_code == 401
        class Model:
            def plan(self, *args):
                return Plan(steps=[PlanStep(id="feedback",tool="customer.feedback.create",
                    arguments={"content":"offline integration feedback"})])
            def answer(self, *args): return "confirmed from real Java result"
        redis = Redis.from_url(os.environ["TEST_AGENT_REDIS_URL"], decode_responses=True)
        store = RunStore(redis, "hm-java-offline-integration")
        run_id = None
        try:
            with RedisSaver.from_conn_string(os.environ["TEST_AGENT_REDIS_URL"]) as saver:
                saver.setup()
                runtime = AgentRuntime(store, catalog, Model(), saver)
                run = runtime.submit(RunRequest(task="submit feedback"), principal)
                run_id = run["runId"]
                paused = runtime.execute(run_id, principal)
                assert paused["status"] == "action_required"
                runtime.resume(run_id, principal, paused["approval"]["token"], True)
                done = runtime.execute(run_id, principal)
                assert done["status"] == "success"
                assert done["result"]["feedback"]["userId"] == 7
                assert catalog.execute("customer.feedback.create", ToolContext(principal, run_id, "feedback"),
                    {"content":"offline integration feedback"})["id"] == done["result"]["feedback"]["id"]
                saver.delete_thread(run_id)
        finally:
            keys = list(redis.scan_iter("hm-java-offline-integration:*"))
            if keys: redis.delete(*keys)
            redis.close()
