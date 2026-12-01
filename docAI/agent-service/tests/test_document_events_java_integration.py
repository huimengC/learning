"""Dify document_indexing_task phases and RabbitMQ worker manual ACK, real Java CRUD.

Only enable against the disposable schema/broker described in the deployment guide.
Embeddings are deterministic fixtures; Java, MinIO, Redis and RabbitMQ are real.
"""
import json
import os
import time
from contextlib import contextmanager
from pathlib import Path
from types import SimpleNamespace
from uuid import uuid4

import httpx
import jwt
import pika
import pytest
from cryptography.fernet import Fernet
from qdrant_client import QdrantClient, models
from redis import Redis
from learning_agent import bootstrap
from learning_agent.auth import Authenticator
from learning_agent.knowledge import KnowledgeService
from learning_agent.store import RunStore
from learning_agent.tools import HttpTool, ToolContext


@pytest.mark.skipif(not os.getenv("DOC_AI_EVENT_JAVA_TEST_URL"), reason="Requires isolated document Java/MySQL/MinIO/RabbitMQ fixture")
def test_real_document_crud_events_index_latest_content_and_remove_deleted_vectors(monkeypatch):
    signing = Path(os.environ["DOC_AI_EVENT_TEST_PRIVATE_KEY"]).read_bytes()
    public = Path(os.environ["DOC_AI_EVENT_TEST_PUBLIC_KEY"]).read_bytes()
    now = int(time.time())
    token = jwt.encode({"sub":"7", "userId":7, "username":"offline", "role":"USER",
        "scope":"document:read document:write knowledge:read knowledge:write", "token_use":"access",
        "iss":"docAI", "aud":"docAI-api", "iat":now, "exp":now+600, "jti":uuid4().hex}, signing, algorithm="RS256")
    auth = Authenticator(public, "docAI", "docAI-api")
    principal = auth.authenticate(token)
    vault = Fernet(os.environ["DOC_AI_EVENT_TEST_VAULT_KEY"])
    redis = Redis.from_url(os.environ["TEST_AGENT_REDIS_URL"], decode_responses=True)
    store = RunStore(redis, "document-event-http-test-"+uuid4().hex)
    connection = pika.BlockingConnection(pika.URLParameters(os.environ["DOC_AI_EVENT_TEST_RABBIT_URL"]))
    channel = connection.channel()
    queue = os.environ["DOC_AI_EVENT_TEST_QUEUE"]
    channel.queue_declare(queue=queue, durable=True, arguments={"x-queue-type":"quorum"})
    channel.queue_purge(queue)
    vectors = QdrantClient(":memory:")
    class Embeddings:
        def dense(self, texts): return [[1.0,0.0,0.5] for _ in texts]
        def sparse(self, texts): return [models.SparseVector(indices=[1],values=[1.0]) for _ in texts]
    with httpx.Client(base_url=os.environ["DOC_AI_EVENT_JAVA_TEST_URL"], timeout=15,
            headers={"Authorization":"Bearer "+token}) as client:
        service_token = os.environ["DOC_AI_EVENT_TEST_SERVICE_TOKEN"]
        read = HttpTool(client,"GET","/api/documents/{documentId}",service_token,path_keys=("documentId",))
        metadata = HttpTool(client,"GET","/api/documents/{documentId}/metadata",service_token,path_keys=("documentId",))
        reads = []
        def body(p, doc):
            reads.append(doc)
            return read(ToolContext(p,"event-fixture","read"),{"documentId":doc})
        knowledge = KnowledgeService(vectors,Embeddings(),body,lambda q,items,k:items[:k],dimension=3,
            read_metadata=lambda p,d:metadata(ToolContext(p,"event-fixture","metadata"),{"documentId":d}),
            mutation_lock=lambda u,k,d:redis.lock(store.key('knowledge-lock',u+':'+k+':'+d),timeout=600,blocking_timeout=10))
        def take():
            deadline = time.monotonic()+15
            while time.monotonic()<deadline:
                method, properties, message = channel.basic_get(queue,auto_ack=False)
                if method: return method,properties,message.decode()
                time.sleep(.1)
            pytest.fail("Java outbox did not deliver document event")
        def process(message):
            class Queue:
                def consume(self, handler): handler(message)
            @contextmanager
            def components(settings,catalog): yield SimpleNamespace(store=store),auth,Queue(),vault,knowledge
            monkeypatch.setattr(bootstrap,"components",components)
            bootstrap.worker(SimpleNamespace(),None)
            event = json.loads(message)
            run = store.get("agent-event-"+event["eventId"].replace("-",""))
            assert run["status"]=="success", run
            assert token not in json.dumps(run)
            return run
        doc_id = None
        try:
            created = client.post("/api/documents",json={"title":"offline-event-"+uuid4().hex})
            created.raise_for_status()
            assert created.json()["code"]==200, created.text
            doc_id = created.json()["data"]["id"]
            updated = client.put("/api/documents/"+doc_id,json={"content":"Real isolated document material. Updated authoritative version."})
            updated.raise_for_status()
            assert updated.json()["code"]==200, updated.text
            version = updated.json()["data"]["version"]
            for _ in range(2):
                method,properties,message = take()
                run = process(message)
                assert properties.delivery_mode==2
                assert run["result"].get("version",version)==version
                channel.basic_ack(method.delivery_tag)
            points = vectors.scroll(knowledge.collection,limit=100)[0]
            assert points and all(p.payload["version"]==version and p.payload["userId"]=="7" for p in points)
            deleted = client.delete("/api/documents/"+doc_id)
            deleted.raise_for_status()
            assert deleted.json()["code"]==200, deleted.text
            method,properties,message = take()
            before = len(reads)
            assert process(message)["result"]["deleted"] is True
            channel.basic_ack(method.delivery_tag)
            assert len(reads)==before
            assert vectors.count(knowledge.collection,exact=True).count==0
            # At-least-once redelivery keeps the already persisted terminal result.
            assert process(message)["result"]["deleted"] is True
            assert len(reads)==before
        finally:
            keys = list(redis.scan_iter(store.ns+":*"))
            if keys: redis.delete(*keys)
            redis.close()
            vectors.close()
            connection.close()
