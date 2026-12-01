"""Dify Google Docs/Confluence/Jira typed HTTP actions, tested with actual runtime approval."""
import json
from types import SimpleNamespace
import fakeredis
import httpx
import pytest
from jsonschema import ValidationError
from langgraph.checkpoint.memory import InMemorySaver
from pydantic import SecretStr
from learning_agent.runtime import AgentRuntime
from learning_agent.schemas import Plan,PlanStep,Principal,RunRequest
from learning_agent.store import RunStore
from learning_agent.tools import ToolContext
from app.tools.catalog import create_catalog


@pytest.fixture
def adapter():
    requests=[]
    def respond(request):
        requests.append(request)
        return httpx.Response(200,json={'code':200,'data':{'id':'created-7','documentId':'doc-7','userId':7}})
    client=httpx.Client(base_url='http://document',transport=httpx.MockTransport(respond))
    settings=SimpleNamespace(java_service_token=SecretStr('test-service'),enable_knowledge=False,service_name='docai-tools-test')
    registry,_=create_catalog(settings,{'java':client,'document':client,'file':client,'redis':fakeredis.FakeRedis(decode_responses=True)},None)
    principal=Principal(user_id='7',scopes={'agent:run','document:read','document:write'},bearer='verified-user')
    return registry,principal,requests


@pytest.mark.parametrize('name,arguments,method,path,body',[
    ('document.create',{'title':'Review','fileId':'file-7'},'POST','/api/documents',{'title':'Review','fileId':'file-7'}),
    ('document.metadata.update',{'documentId':'doc-7','title':'Revised'},'PUT','/api/documents/doc-7',{'title':'Revised'}),
    ('document.version.restore',{'documentId':'doc-7','versionNumber':2},'POST','/api/documents/doc-7/restore/2',{}),
    ('document.comment.list',{'documentId':'doc-7'},'GET','/api/documents/doc-7/comments',None),
    ('document.comment.get',{'documentId':'doc-7','commentId':'c-7'},'GET','/api/documents/doc-7/comments/c-7',None),
    ('document.comment.replies',{'documentId':'doc-7','commentId':'c-7'},'GET','/api/documents/doc-7/comments/c-7/replies',None),
    ('document.comment.create',{'documentId':'doc-7','content':'Review','parentId':'c-7'},'POST','/api/documents/doc-7/comments',{'content':'Review','parentId':'c-7'}),
    ('document.comment.delete',{'documentId':'doc-7','commentId':'c-7'},'DELETE','/api/documents/doc-7/comments/c-7',None),
    ('document.annotation.list',{'documentId':'doc-7'},'GET','/api/documents/doc-7/annotations',None),
    ('document.annotation.get',{'documentId':'doc-7','annotationId':'a-7'},'GET','/api/documents/doc-7/annotations/a-7',None),
    ('document.annotation.by_line',{'documentId':'doc-7','lineNumber':2},'GET','/api/documents/doc-7/annotations/line/2',None),
    ('document.annotation.create',{'documentId':'doc-7','content':'Check','lineNumber':2},'POST','/api/documents/doc-7/annotations',{'content':'Check','lineNumber':2}),
    ('document.annotation.update',{'documentId':'doc-7','annotationId':'a-7','content':'Fixed'},'PUT','/api/documents/doc-7/annotations/a-7',{'content':'Fixed'}),
    ('document.annotation.delete',{'documentId':'doc-7','annotationId':'a-7'},'DELETE','/api/documents/doc-7/annotations/a-7',None),
])
def test_document_actions_use_real_java_contract_and_delegated_identity(adapter,name,arguments,method,path,body):
    registry,principal,requests=adapter
    result=registry.execute(name,ToolContext(principal,'run-7','step-7'),arguments)
    assert result['userId']==7
    request=requests[0]
    assert (request.method,request.url.path)==(method,path)
    assert request.headers['Authorization']=='Bearer verified-user'
    assert request.headers['X-Service-Token']=='test-service'
    assert request.headers['Idempotency-Key']=='run-7:step-7'
    if body is not None:assert json.loads(request.content)==body
    else:assert not request.content
    definition=registry.definitions[name]
    if method!='GET':assert definition.requires_confirmation
    if method in {'POST','PUT'}:assert not definition.idempotent


@pytest.mark.parametrize('arguments',[{'documentId':'doc-7'}, {'documentId':'doc-7','content':'bypass editor'}])
def test_metadata_update_requires_a_metadata_change_and_cannot_save_body(adapter,arguments):
    registry,principal,requests=adapter
    with pytest.raises(ValidationError):registry.execute('document.metadata.update',ToolContext(principal,'r','s'),arguments)
    assert requests==[]


@pytest.mark.parametrize('name,arguments',[
    ('document.comment.create',{'documentId':'doc-7','content':'Review'}),
    ('document.version.restore',{'documentId':'doc-7','versionNumber':2}),
    ('document.annotation.update',{'documentId':'doc-7','annotationId':'a-7','content':'Review'}),
])
def test_business_writes_wait_for_bound_approval_and_replay_does_not_write_twice(adapter,name,arguments):
    registry,principal,requests=adapter
    class Model:
        def plan(self,*args):return Plan(steps=[PlanStep(id='write',tool=name,arguments=arguments)])
        def answer(self,*args):return 'Completed from Java response'
    runtime=AgentRuntime(RunStore(fakeredis.FakeRedis(decode_responses=True),'document-actions'),registry,Model(),InMemorySaver())
    run=runtime.submit(RunRequest(task='Review document'),principal)
    paused=runtime.execute(run['runId'],principal)
    assert paused['status']=='action_required'
    assert requests==[]
    assert paused['approval']['arguments']==arguments
    runtime.resume(run['runId'],principal,paused['approval']['token'],True)
    assert runtime.execute(run['runId'],principal)['status']=='success'
    assert len(requests)==1
    with pytest.raises(ValueError):runtime.resume(run['runId'],principal,paused['approval']['token'],True)
    assert len(requests)==1


def test_read_only_principal_cannot_invoke_new_write_tools(adapter):
    registry,principal,requests=adapter
    principal=principal.model_copy(update={'scopes':{'document:read'}})
    with pytest.raises(PermissionError):registry.execute('document.comment.create',ToolContext(principal,'r','s'),{'documentId':'doc-7','content':'Review'})
    assert requests==[]
