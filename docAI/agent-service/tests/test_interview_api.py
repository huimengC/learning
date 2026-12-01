"""FastAPI JWT examples + Dify owned interview conversation contract."""
import time
from types import SimpleNamespace
import fakeredis,jwt,pytest
from fastapi.testclient import TestClient
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.hazmat.primitives import serialization
from learning_agent.api import create_app
from learning_agent.auth import Authenticator
from learning_agent.store import RunStore
from app.interview import InterviewService,install_interview_routes


def test_interview_api_requires_authentication_and_uses_server_identity():
    key=rsa.generate_private_key(public_exponent=65537,key_size=2048)
    public=key.public_key().public_bytes(serialization.Encoding.PEM,serialization.PublicFormat.SubjectPublicKeyInfo)
    auth=Authenticator(public,'docAI','docAI-api')
    calls=[]
    def read(principal,document_id):
        calls.append(principal.user_id)
        return {'content':'Java project resume','version':1,'status':'active'}
    service=InterviewService(RunStore(fakeredis.FakeRedis(decode_responses=True),'interview-api'),read,
        SimpleNamespace(chat=lambda messages:'Question based on the supplied resume'))
    app=create_app(SimpleNamespace(store=service.store),auth,None,None)
    install_interview_routes(app,service,auth)
    def headers(user='7'):
        token=jwt.encode({'sub':user,'iss':'docAI','aud':'docAI-api','token_use':'access','exp':int(time.time())+600,
            'scope':'agent:run document:read text:use'},key,algorithm='RS256')
        return {'Authorization':'Bearer '+token}
    with TestClient(app) as client:
        assert client.get('/api/v1/agent/interviews').status_code==401
        body={'resumeDocumentId':'resume-7','targetRole':'Java engineer','maxQuestions':1}
        assert client.post('/api/v1/agent/interviews',headers=headers(),json={**body,'userId':'8'}).status_code==422
        response=client.post('/api/v1/agent/interviews',headers=headers(),json=body)
        assert response.status_code==201
        identity=response.json()['data']['interviewId']
        assert calls==['7']
        assert client.get('/api/v1/agent/conversations/'+identity,headers=headers()).status_code==404
        assert client.get('/api/ai/agent/chat/'+identity+'/history',headers=headers()).status_code==404
        assert client.get('/api/v1/agent/interviews/'+identity,headers=headers('8')).status_code==403
        completed=client.post('/api/v1/agent/interviews/'+identity+'/answers',headers=headers(),json={'answer':'Actual user answer','questionNumber':1})
        assert completed.status_code==200 and completed.json()['data']['status']=='completed'
        history=client.get('/api/v1/agent/interviews/'+identity,headers=headers()).json()['data']['messages']
        assert history[2]['content']=='Actual user answer'
        assert client.get('/api/v1/agent/interviews',headers=headers()).json()['data'][0]['interviewId']==identity
