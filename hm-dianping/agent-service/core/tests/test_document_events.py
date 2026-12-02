"""Dify document_indexing_task phases + RabbitMQ worker ACK contract; no online models."""

import json
import time
from contextlib import contextmanager
from types import SimpleNamespace
from uuid import uuid4

import fakeredis
import jwt
import pytest
from cryptography.fernet import Fernet, InvalidToken
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa

from learning_agent import bootstrap
from learning_agent.auth import Authenticator
from learning_agent.store import RunStore


@pytest.fixture
def setup():
    signing = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    public = signing.public_key().public_bytes(
        serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo
    )
    auth = Authenticator(public, "docAI", "docAI-api")
    vault = Fernet(Fernet.generate_key())
    store = RunStore(fakeredis.FakeRedis(decode_responses=True), "events")

    def envelope(user="7", subject="7", expired=False):
        token = jwt.encode(
            {
                "sub": subject,
                "iss": "docAI",
                "aud": "docAI-api",
                "token_use": "access",
                "scope": "knowledge:write",
                "exp": int(time.time()) + (-10 if expired else 300),
            },
            signing,
            algorithm="RS256",
        )
        identity = str(uuid4())
        event = {
            "eventId": identity,
            "userId": user,
            "documentId": "doc-7",
            "version": 2,
            "knowledgeBaseId": "default",
            "bearer": token,
        }
        return json.dumps(
            {
                "type": "document.changed.v1",
                "eventId": identity,
                "encryptedPayload": vault.encrypt(json.dumps(event).encode()).decode(),
            }
        )

    return store, auth, vault, envelope


def test_duplicate_event_cannot_overwrite_results_or_a_renewed_delegation(setup):
    from learning_agent.document_events import ingest_document_event

    store, auth, vault, envelope = setup
    body = envelope()
    run_id = ingest_document_event(store, vault, body)
    store.update(run_id, status="success", result={"chunks": 2})
    store.redis.set(store.key("credential", run_id), "renewed-credential")
    assert ingest_document_event(store, vault, body) == run_id
    assert store.get(run_id)["result"] == {"chunks": 2}
    assert store.redis.get(store.key("credential", run_id)) == "renewed-credential"
    assert len(store.list("7")) == 1


def test_event_identifier_is_bound_to_the_encrypted_payload(setup):
    from learning_agent.document_events import ingest_document_event

    store, auth, vault, envelope = setup
    body = json.loads(envelope())
    body["eventId"] = str(uuid4())
    with pytest.raises(ValueError):
        ingest_document_event(store, vault, json.dumps(body))
    assert store.list("7") == []


def test_ciphertext_corruption_cannot_create_a_task_for_the_claimed_user(setup):
    from learning_agent.document_events import ingest_document_event

    store, auth, vault, envelope = setup
    body = json.loads(envelope())
    body["encryptedPayload"] = "invalid"
    with pytest.raises(InvalidToken):
        ingest_document_event(store, vault, json.dumps(body))
    assert store.list("7") == []


@pytest.mark.parametrize(
    "expired,subject,status", [(False, "7", "success"), (True, "7", "authentication_required"), (False, "8", "failed")]
)
def test_worker_uses_verified_delegation_and_records_event_terminal_state(setup, monkeypatch, expired, subject, status):
    store, auth, vault, envelope = setup
    calls = []
    body = envelope(subject=subject, expired=expired)

    class Queue:
        def consume(self, handler):
            handler(body)

    class Knowledge:
        def sync(self, principal, document_id, kb, strategy):
            calls.append((principal.user_id, document_id, kb))
            return {"chunks": 2}

    @contextmanager
    def components(settings, catalog):
        yield SimpleNamespace(store=store), auth, Queue(), vault, Knowledge()

    monkeypatch.setattr(bootstrap, "components", components)
    bootstrap.worker(SimpleNamespace(), None)
    run = store.list("7")[0]
    assert run["status"] == status
    assert calls == ([("7", "doc-7", "default")] if status == "success" else [])
    assert "bearer" not in json.dumps(run)
