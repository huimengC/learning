"""Dify document_indexing_task durable phases; Fernet-authenticated Java change envelope."""

from typing import Literal
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field, SecretStr


class DocumentEnvelope(BaseModel):
    model_config = ConfigDict(extra="forbid")
    type: Literal["document.changed.v1"]
    eventId: UUID
    encryptedPayload: SecretStr


class DocumentChange(BaseModel):
    model_config = ConfigDict(extra="forbid")
    eventId: UUID
    userId: str
    documentId: str
    version: int = Field(ge=1)
    knowledgeBaseId: str
    bearer: SecretStr


def ingest_document_event(store, vault, body):
    envelope = DocumentEnvelope.model_validate_json(body)
    event = DocumentChange.model_validate_json(vault.decrypt(envelope.encryptedPayload.get_secret_value().encode()))
    if event.eventId != envelope.eventId:
        raise ValueError("Document event identifier does not match encrypted payload")
    # Producer authenticates the actor; execution still verifies the original delegated JWT.
    run = store.create(
        event.userId,
        {
            "kind": "knowledge-index",
            "sourceEvent": str(event.eventId),
            "task": "Synchronize document " + event.documentId,
            "documentId": event.documentId,
            "sourceVersion": event.version,
            "knowledgeBaseId": event.knowledgeBaseId,
            "strategy": "HYBRID",
        },
        identity="agent-event-" + event.eventId.hex,
        credential=vault.encrypt(event.bearer.get_secret_value().encode()).decode(),
    )
    return run["runId"]
