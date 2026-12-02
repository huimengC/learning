"""Adapted: Dify knowledge/run controllers; FastAPI typed routes and owned tasks."""

from typing import Literal

from fastapi import Body, Depends
from pydantic import BaseModel, ConfigDict, Field

from .api import envelope, public_run


class QueryRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    query: str = Field(min_length=1, max_length=10000)
    knowledgeBaseId: str = "default"
    topK: int = Field(default=5, ge=1, le=20)


class IndexRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    documentId: str
    knowledgeBaseId: str = "default"
    strategy: Literal["FIXED", "CHAPTER", "SEMANTIC", "HYBRID", "AUTO"] = "HYBRID"


def install_knowledge_routes(app, knowledge, runtime, principal, queue, enqueue):
    def submit_index(request, p):
        if "knowledge:write" not in p.scopes:
            raise PermissionError("knowledge:write scope required")
        knowledge.read_document(p, request.documentId)
        run = runtime.store.create(
            p.user_id,
            {"kind": "knowledge-index", "task": "Index document " + request.documentId, **request.model_dump()},
        )
        enqueue(run, p)
        return {"jobId": run["runId"], "status": "queued", "documentId": request.documentId}

    @app.post("/api/v1/knowledge/index", status_code=202)
    def index(request: IndexRequest, p=Depends(principal)):
        return envelope(submit_index(request, p))

    @app.post("/api/v1/knowledge/query")
    def query(request: QueryRequest, p=Depends(principal)):
        matches = knowledge.query(p, request.query, request.knowledgeBaseId, request.topK)
        return envelope({"matches": matches, "answer": runtime.model.answer(request.query, {"sources": matches}, [])})

    @app.post("/api/ai/agent/knowledge/index/async")
    @app.post("/api/ai/agent/knowledge/index")
    @app.post("/api/ai/rag/index/segment")
    def legacy_index(
        documentId: str,
        knowledgeBaseId: str = "default",
        strategy: str = "HYBRID",
        content: str = Body(default=""),
        p=Depends(principal),
    ):
        # Ignore client-supplied content: Java is the authoritative document source.
        return envelope(
            submit_index(
                IndexRequest(documentId=documentId, knowledgeBaseId=knowledgeBaseId, strategy=strategy.upper()), p
            )
        )

    @app.get("/api/ai/agent/knowledge/search")
    def search(query: str, topK: int = 5, knowledgeBaseId: str = "default", p=Depends(principal)):
        return envelope(knowledge.query(p, query, knowledgeBaseId, topK))

    @app.post("/api/ai/rag/query")
    def legacy_query(question: str = Body(), knowledgeBaseId: str = "default", p=Depends(principal)):
        matches = knowledge.query(p, question, knowledgeBaseId, 5)
        return envelope({"answer": runtime.model.answer(question, {"sources": matches}, []), "sources": matches})

    @app.get("/api/ai/agent/knowledge/jobs/{job_id}")
    def get_job(job_id, p=Depends(principal)):
        return envelope(public_run(runtime.store.require(job_id, p.user_id)))

    @app.get("/api/ai/agent/knowledge/jobs")
    def jobs(knowledgeBaseId: str | None = None, p=Depends(principal)):
        return envelope(
            [
                public_run(r)
                for r in runtime.store.list(p.user_id)
                if r["request"].get("kind") == "knowledge-index"
                and (knowledgeBaseId is None or r["request"]["knowledgeBaseId"] == knowledgeBaseId)
            ]
        )

    @app.post("/api/ai/agent/knowledge/jobs/{job_id}/retry")
    def retry(job_id, p=Depends(principal)):
        run = runtime.store.require(job_id, p.user_id)
        if run["status"] not in {"failed", "authentication_required"}:
            raise ValueError("Only failed jobs can be retried")
        run = runtime.store.update(job_id, status="queued", error=None)
        enqueue(run, p)
        return envelope(public_run(run))

    @app.delete("/api/ai/agent/knowledge/index/{document_id}")
    def delete_index(document_id, knowledgeBaseId: str = "default", p=Depends(principal)):
        return envelope(knowledge.delete(p, document_id, knowledgeBaseId))

    @app.get("/api/ai/rag/document/{document_id}/segments")
    def segments(document_id, knowledgeBaseId: str = "default", p=Depends(principal)):
        return envelope(knowledge.segments(p, document_id, knowledgeBaseId))

    @app.get("/api/ai/rag/segment/strategies")
    def strategies(p=Depends(principal)):
        return envelope([{"name": s, "description": s} for s in ("FIXED", "CHAPTER", "SEMANTIC", "HYBRID")])

    @app.get("/api/ai/rag/statistics")
    def statistics(knowledgeBaseId: str = "default", p=Depends(principal)):
        if "knowledge:read" not in p.scopes:
            raise PermissionError("knowledge:read scope required")
        return envelope(
            {
                "segments": knowledge.client.count(
                    knowledge.collection, count_filter=knowledge._filter(p.user_id, knowledgeBaseId), exact=True
                ).count
            }
        )
