"""Reference: Dify tool schema tests and existing frontend patch contract."""
from types import SimpleNamespace
import httpx
import pytest
import fakeredis
from pydantic import SecretStr
from app.tools.catalog import create_catalog
from learning_agent.schemas import Principal
from learning_agent.tools import ToolContext


def test_document_permissions_and_frontend_patch_do_not_write_storage():
    seen=[]
    def handler(request):
        seen.append(request)
        return httpx.Response(200,json={"code":200,"data":{"id":"d1","content":"actual","version":2}})
    client=httpx.Client(base_url="http://java",transport=httpx.MockTransport(handler))
    settings=SimpleNamespace(java_service_token=SecretStr("service-token"),enable_knowledge=False,service_name='docai-test')
    registry,_=create_catalog(settings,{"java":client,"document":client,"file":client,'redis':fakeredis.FakeRedis(decode_responses=True)},None)
    p=Principal(user_id="7",scopes={"document:read","document:write","file:write"},bearer="verified-user")
    ctx=ToolContext(p,"run","step")
    patch=registry.execute("document.write_patch",ctx,{"documentId":"d1","content":"edit"})
    assert patch["requiresFrontendWrite"] is True and patch["persisted"] is False
    assert [r.method for r in seen]==["GET"]
    with pytest.raises(PermissionError):registry.execute("file.restore",ctx,{"recycleId":"r1"})
    assert len(seen)==1
    assert registry.definitions["file.delete"].requires_confirmation
