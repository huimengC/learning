"""Reference: Dify plugin HTTP mocks; actual hm internal bridge contracts."""
from types import SimpleNamespace
import json
import httpx
import pytest
from pydantic import SecretStr
from app.tools.catalog import create_catalog
from learning_agent.schemas import Principal
from learning_agent.tools import ToolContext


def test_shop_and_feedback_use_authoritative_java_and_stable_request_key():
    seen=[]
    def handler(request):
        seen.append(request)
        return httpx.Response(200,json={"success":True,"data":{"id":7},"errorMsg":None})
    registry,_=create_catalog(SimpleNamespace(java_service_token=SecretStr("service-token")),
        {"java":httpx.Client(base_url="http://java",transport=httpx.MockTransport(handler))},None)
    p=Principal(user_id="7",scopes={"shop:read","customer:write"},bearer="verified-user")
    ctx=ToolContext(p,"run","step")
    assert registry.execute("shop.detail",ctx,{"id":7})=={"id":7}
    registry.execute("customer.feedback.create",ctx,{"content":"Needs service"})
    assert seen[0].url.path=="/internal/agent/shop/7"
    assert json.loads(seen[1].content)["idempotencyKey"]=="run:step"
    assert registry.definitions["customer.feedback.create"].requires_confirmation
    assert seen[0].headers["X-Service-Token"]=="service-token"
    with pytest.raises(PermissionError):registry.execute("order.list",ctx,{})
