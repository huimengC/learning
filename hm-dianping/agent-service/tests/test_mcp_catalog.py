"""Official MCP SDK stdio example + real RedisSaver; offline Java HTTP fixture."""

import json
import os
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from threading import Thread

import pytest
from app.tools.catalog import create_catalog
from learning_agent.bootstrap import components
from learning_agent.schemas import PlanStep, RunRequest
from test_mcp_transport import setup_mcp as setup_mcp
from test_runtime import Model

ENVELOPE = {"success": True, "data": {"id": 9, "name": "owned shop"}}


def test_project_runtime_calls_its_actual_mcp_catalog(setup_mcp, monkeypatch):
    redis_url = os.getenv("TEST_AGENT_REDIS_URL")
    if not redis_url:
        pytest.skip("Set TEST_AGENT_REDIS_URL to an isolated Redis 8 instance")
    executor, principal = setup_mcp
    settings = executor.settings
    seen = []

    class Handler(BaseHTTPRequestHandler):
        def do_GET(self):
            seen.append((self.path, self.headers.get("Authorization"), self.headers.get("X-Service-Token")))
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.end_headers()
            self.wfile.write(json.dumps(ENVELOPE).encode())

        def log_message(self, *args):
            pass  # HTTP fixture access logs are intentionally disabled; assertions inspect seen.

    server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    thread = Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        settings.java_base_url = settings.document_base_url = settings.file_base_url = (
            f"http://127.0.0.1:{server.server_port}"
        )
        settings.redis_url = redis_url
        settings.service_name = "hm-dianping-mcp-test"
        root = Path(__file__).parents[1]
        monkeypatch.setenv("PYTHONPATH", os.pathsep.join([str(root), str(root / "core/src")]))
        p = principal(scope="agent:run shop:read")
        with components(settings, create_catalog) as (runtime, _auth, _queue, _vault, _knowledge):
            runtime.model = Model([PlanStep(id="read", tool="shop.detail", arguments={"id": 9})])
            run = runtime.submit(RunRequest(task="read owned business data"), p)
            result = runtime.execute(run["runId"], p)
            assert result["status"] == "success", result.get("error")
            assert result["result"]["read"] == ENVELOPE["data"]
            assert seen == [("/internal/agent/shop/9", "Bearer " + p.bearer.get_secret_value(), "test-service")]
    finally:
        server.shutdown()
        thread.join(timeout=5)
        server.server_close()
