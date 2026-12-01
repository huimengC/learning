"""Dify typed HTTP tools + owned interviewer; actual disposable Java/MySQL/MinIO/Redis.

Uses an explicitly deterministic model fixture, never an online model key.
"""
import os,time
from pathlib import Path
from types import SimpleNamespace
from uuid import uuid4
import httpx,jwt,pytest
from redis import Redis
from fastapi.testclient import TestClient
from langgraph.checkpoint.redis import RedisSaver
from pydantic import SecretStr
from learning_agent.api import create_app
from learning_agent.auth import Authenticator
from learning_agent.runtime import AgentRuntime
from learning_agent.schemas import Plan,PlanStep,RunRequest
from learning_agent.store import RunStore
from learning_agent.tools import ToolContext
from app.tools.catalog import create_catalog
from app.interview import install_interview_routes


@pytest.mark.skipif(not os.getenv('DOC_AI_TOOL_JAVA_TEST_URL'),reason='Requires isolated unified document Java fixture')
def test_real_uploaded_resume_document_collaboration_tools_and_persistent_interview():
    signing=Path(os.environ['DOC_AI_EVENT_TEST_PRIVATE_KEY']).read_bytes()
    public=Path(os.environ['DOC_AI_EVENT_TEST_PUBLIC_KEY']).read_bytes()
    auth=Authenticator(public,'docAI','docAI-api')
    def principal(user):
        now=int(time.time())
        token=jwt.encode({'sub':str(user),'userId':user,'username':'offline','role':'USER','iss':'docAI','aud':'docAI-api',
            'scope':'agent:run agent:tools document:read document:write text:use file:read file:write knowledge:read knowledge:write',
            'token_use':'access','iat':now,'exp':now+600},signing,algorithm='RS256')
        return auth.authenticate(token)
    owner=principal(7);outsider=principal(8)
    redis=Redis.from_url(os.environ['TEST_AGENT_REDIS_URL'],decode_responses=True)
    namespace='docai-enrichment-'+uuid4().hex
    store=RunStore(redis,namespace);run_ids=[];doc_ids=[];file_id=None
    class InterviewModel:
        def __init__(self):self.calls=[]
        def chat(self,messages):
            self.calls.append(messages)
            return 'Question about the actual resume project.' if len(self.calls)==1 else 'Report based on the actual candidate answer.'
    interview_model=InterviewModel()
    with httpx.Client(base_url=os.environ['DOC_AI_TOOL_JAVA_TEST_URL'],timeout=15) as document, \
            httpx.Client(base_url=os.environ['DOC_AI_TOOL_JAVA_TEST_URL'],timeout=15) as file, \
            RedisSaver.from_conn_string(os.environ['TEST_AGENT_REDIS_URL']) as saver:
        saver.setup()
        extensions={}
        settings=SimpleNamespace(service_name=namespace,java_service_token=SecretStr(os.environ['DOC_AI_EVENT_TEST_SERVICE_TOKEN']),enable_knowledge=False)
        registry,_=create_catalog(settings,{'java':document,'document':document,'file':file,'redis':redis},interview_model,extensions=extensions)
        def run(name,args,success=True):
            class Model:
                def plan(self,*_):return Plan(steps=[PlanStep(id='action',tool=name,arguments=args)])
                def answer(self,*_):return 'Verified Java result'
            runtime=AgentRuntime(store,registry,Model(),saver)
            task=runtime.submit(RunRequest(task=name),owner);identity=task['runId'];run_ids.append(identity)
            state=runtime.execute(identity,owner)
            if registry.definitions[name].requires_confirmation:
                assert state['status']=='action_required',state
                runtime.resume(identity,owner,state['approval']['token'],True)
                state=runtime.execute(identity,owner)
            assert state['status']==('success' if success else 'failed'),state
            return state['result'].get('action') if success else state
        def read(name,args,actor=owner):return registry.execute(name,ToolContext(actor,'fixture','read'),args)
        try:
            resume='Resume fixture: Java backend project, two-level cache, Redis Lua orders, document indexing.'
            upload=file.post('/api/files/upload',headers={'Authorization':'Bearer '+owner.bearer.get_secret_value()},
                files={'file':('resume.txt',resume.encode(),'text/plain')})
            upload.raise_for_status();assert upload.json()['code']==200,upload.text
            file_id=upload.json()['data']['fileId']
            created=run('document.create',{'title':'resume-'+uuid4().hex,'fileId':file_id,'tags':['resume']})
            doc=created['id'];doc_ids.append(doc)
            assert created['content']==resume
            run('document.metadata.update',{'documentId':doc,'title':'Interview resume','category':'resume'})
            restored=run('document.version.restore',{'documentId':doc,'versionNumber':1})
            assert restored['content']==resume
            comment=run('document.comment.create',{'documentId':doc,'content':'Review this cache design'})
            assert comment['userId']==7
            reply=run('document.comment.create',{'documentId':doc,'content':'Actual reply','parentId':comment['id']})
            assert read('document.comment.replies',{'documentId':doc,'commentId':comment['id']})[0]['id']==reply['id']
            other=run('document.create',{'title':'Other document'})['id'];doc_ids.append(other)
            run('document.comment.create',{'documentId':other,'content':'Wrong parent','parentId':comment['id']},success=False)
            assert read('document.comment.list',{'documentId':other})==[]
            with pytest.raises((RuntimeError,httpx.HTTPStatusError)):
                read('document.comment.get',{'documentId':other,'commentId':comment['id']})
            with pytest.raises((RuntimeError,httpx.HTTPStatusError)):
                read('document.comment.list',{'documentId':doc},outsider)
            annotation=run('document.annotation.create',{'documentId':doc,'lineNumber':1,'content':'Explain recovery','annotationType':'comment'})
            assert annotation['userId']==7
            run('document.annotation.update',{'documentId':doc,'annotationId':annotation['id'],'content':'Reviewed'})
            assert read('document.annotation.get',{'documentId':doc,'annotationId':annotation['id']})['content']=='Reviewed'
            run('document.annotation.delete',{'documentId':doc,'annotationId':annotation['id']})
            assert read('document.annotation.list',{'documentId':doc})==[]
            app=create_app(SimpleNamespace(),auth,None,None)
            install_interview_routes(app,extensions['interview'],auth)
            with TestClient(app) as client:
                headers={'Authorization':'Bearer '+owner.bearer.get_secret_value()}
                response=client.post('/api/v1/agent/interviews',headers=headers,json={'resumeDocumentId':doc,'targetRole':'Java engineer','maxQuestions':1})
                assert response.status_code==201,response.text
                identity=response.json()['data']['interviewId']
                assert resume in str(interview_model.calls[0])
                assert owner.bearer.get_secret_value() not in str(interview_model.calls)
                assert client.get('/api/v1/agent/interviews/'+identity,headers={'Authorization':'Bearer '+outsider.bearer.get_secret_value()}).status_code==403
                answer=client.post('/api/v1/agent/interviews/'+identity+'/answers',headers=headers,json={'answer':'I tested rollback and pending recovery.','questionNumber':1})
                assert answer.status_code==200 and answer.json()['data']['status']=='completed',answer.text
                resumed={}
                create_catalog(settings,{'java':document,'document':document,'file':file,'redis':redis},interview_model,extensions=resumed)
                assert resumed['interview'].get(owner,identity)['messages'][2]['content']=='I tested rollback and pending recovery.'
            run('document.comment.delete',{'documentId':doc,'commentId':reply['id']})
            run('document.comment.delete',{'documentId':doc,'commentId':comment['id']})
            assert read('document.comment.list',{'documentId':doc})==[]
        finally:
            headers={'Authorization':'Bearer '+owner.bearer.get_secret_value()}
            for doc_id in doc_ids:document.delete('/api/documents/'+doc_id,headers=headers)
            if file_id:file.delete('/api/files/'+file_id,headers=headers)
            for identity in run_ids:saver.delete_thread(identity)
            keys=list(redis.scan_iter(namespace+':*'))
            if keys:redis.delete(*keys)
            redis.close()
