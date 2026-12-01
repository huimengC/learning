"""Dify DatasetRetrieverTool: authorized content and numbered RetrievalSourceMetadata."""
from types import SimpleNamespace
import fakeredis
import httpx
from pydantic import SecretStr
from qdrant_client import QdrantClient,models
from learning_agent.schemas import Principal
from learning_agent.tools import ToolContext
from app.tools import catalog


def test_knowledge_query_answers_from_authorized_sources_while_search_only_retrieves(monkeypatch):
    vectors=QdrantClient(':memory:');answers=[]
    class Embeddings:
        def __init__(self,*args):pass
        def dense(self,texts):return [[1.,0.,.5] for _ in texts]
        def sparse(self,texts):return [models.SparseVector(indices=[1],values=[1.]) for _ in texts]
    monkeypatch.setattr(catalog,'Embeddings',Embeddings)
    monkeypatch.setattr(catalog,'QdrantClient',lambda **kwargs:vectors)
    monkeypatch.setattr(catalog,'Reranker',lambda *args:lambda q,items,limit:items[:limit])
    def document(request):
        doc=request.url.path.split('/')[3]
        return httpx.Response(200,json={'code':200,'data':{'id':doc,'content':'Owned material '+doc,'version':2,'status':'active'}})
    client=httpx.Client(base_url='http://document',transport=httpx.MockTransport(document))
    settings=SimpleNamespace(java_service_token=SecretStr('service'),enable_knowledge=True,
        rerank_api_key=SecretStr('offline-fixture'),model_api_key=SecretStr('offline-fixture'),
        embedding_model='fixture',embedding_dimension=3,sparse_model='fixture',rerank_model='fixture',
        rerank_base_url='http://fixture',qdrant_url='http://fixture',qdrant_api_key=SecretStr(''),service_name='test-knowledge')
    def answer(question,results,history):
        answers.append((question,results));return 'Answer from supplied source [1]'
    model=SimpleNamespace(client=client,answer=answer)
    registry,knowledge=catalog.create_catalog(settings,{'java':client,'document':client,'file':client,'redis':fakeredis.FakeRedis()},model)
    principal=Principal(user_id='7',scopes={'knowledge:read','knowledge:write'},bearer='not-in-answers')
    try:
        knowledge.index(principal,'d7','default','FIXED')
        knowledge.index(principal.model_copy(update={'user_id':'8'}),'d8','default','FIXED')
        context=ToolContext(principal,'query','step')
        search=registry.execute('knowledge.search',context,{'query':'material'})
        assert search['matches'] and answers==[]
        result=registry.execute('knowledge.query',context,{'query':'material'})
        assert result['answer']=='Answer from supplied source [1]'
        assert result['sources'][0]['position']==1
        assert all(s['documentId']=='d7' and s['version']==2 for s in result['sources'])
        assert answers[0][1]['sources']==result['sources']
        assert 'not-in-answers' not in str(answers)
        assert 'd8' not in str(result)
        empty=registry.execute('knowledge.query',ToolContext(principal,'query','empty','other'),{'query':'material'})
        assert empty=={'matches':[],'sources':[],'answer':''}
        assert len(answers)==1
    finally:
        vectors.close();client.close()
