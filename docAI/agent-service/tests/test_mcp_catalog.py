"""Official MCP SDK stdio example + real RedisSaver; offline Java HTTP fixture."""

import json
import os
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from threading import Thread

import pytest
from learning_agent.bootstrap import components
from learning_agent.schemas import PlanStep, RunRequest
from pydantic import SecretStr
from test_mcp_transport import setup_mcp as setup_mcp
from test_runtime import Model

from app.tools.catalog import create_catalog

ENVELOPE = {"code": 200, "data": {"id": "d1", "content": "owned document", "version": 1}}


@pytest.mark.parametrize("knowledge_enabled", [False, True])
def test_project_runtime_calls_its_actual_mcp_catalog(setup_mcp, monkeypatch, knowledge_enabled):
    redis_url = os.getenv("TEST_AGENT_REDIS_URL")
    if not redis_url:
        pytest.skip("Set TEST_AGENT_REDIS_URL to an isolated Redis 8 instance")
    executor, principal = setup_mcp
    settings = executor.settings
    settings.enable_knowledge = knowledge_enabled
    settings.qdrant_url = "http://127.0.0.1:9"
    settings.rerank_api_key = SecretStr("offline")
    if knowledge_enabled:
        # A healthy host already constructed its backend; child receives no monkeypatches.
        import app.tools.catalog as catalog_module

        monkeypatch.setattr(catalog_module, "Embeddings", lambda *a: object())
        monkeypatch.setattr(catalog_module, "QdrantClient", lambda **k: object())
        monkeypatch.setattr(catalog_module, "KnowledgeService", lambda *a, **k: object())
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
        settings.service_name = "docai-mcp-test"
        root = Path(__file__).parents[1]
        monkeypatch.setenv("PYTHONPATH", os.pathsep.join([str(root), str(root / "core/src")]))
        p = principal(scope="agent:run document:read")
        with components(settings, create_catalog) as (runtime, _auth, _queue, _vault, _knowledge):
            runtime.model = Model([PlanStep(id="read", tool="document.get", arguments={"documentId": "d1"})])
            run = runtime.submit(RunRequest(task="read owned business data"), p)
            result = runtime.execute(run["runId"], p)
            assert result["status"] == "success", result.get("error")
            assert result["result"]["read"] == ENVELOPE["data"]
            assert seen == [("/api/documents/d1", "Bearer " + p.bearer.get_secret_value(), "test-service")]
    finally:
        server.shutdown()
        thread.join(timeout=5)
        server.server_close()
