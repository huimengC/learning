"""Reference: Dify HTTP tools/FunctionCallingParams; HTTPX MockTransport test style."""

import json

import httpx

from learning_agent.model import OpenAIModel
from learning_agent.schemas import Principal
from learning_agent.tools import HttpTool, ToolContext


def test_http_tool_forwards_two_identities_and_stable_idempotency():
    requests = []

    def handle(request):
        requests.append(request)
        return httpx.Response(200, json={"code": 200, "data": {"id": 7}})

    client = httpx.Client(base_url="http://java", transport=httpx.MockTransport(handle))
    tool = HttpTool(client, "GET", "/shops/{id}", "service-secret", path_keys=("id",))
    p = Principal(user_id="7", scopes={"shop:read"}, bearer="user-secret")
    assert tool(ToolContext(p, "run1", "step1"), {"id": 7}) == {"id": 7}
    request = requests[0]
    assert request.headers["Authorization"] == "Bearer user-secret"
    assert request.headers["X-Service-Token"] == "service-secret"
    assert request.headers["Idempotency-Key"] == "run1:step1"
    assert "X-User-Id" not in request.headers


def test_model_structured_plan_and_no_credentials_in_prompt():
    seen = []

    def handle(request):
        seen.append(json.loads(request.content))
        return httpx.Response(200, json={"choices": [{"message": {"content": json.dumps({"steps": []})}}]})

    model = OpenAIModel(
        httpx.Client(base_url="https://model/v1", transport=httpx.MockTransport(handle)), "model-secret", "qwen"
    )
    assert model.plan("hello", [], [], {}).steps == []
    assert seen[0]["response_format"]["type"] == "json_schema"
    assert "model-secret" not in json.dumps(seen)
