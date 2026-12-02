"""Adapted: FastAPI JWT/StreamingResponse routes; Dify run/conversation endpoint isolation."""

import json

from fastapi import Body, Depends, FastAPI, Header, HTTPException
from fastapi.responses import JSONResponse, StreamingResponse
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from opentelemetry.instrumentation.fastapi import FastAPIInstrumentor

from .queue import DispatchOutbox
from .schemas import ResumeRequest, RunRequest
from .store import TERMINAL


def envelope(data):
    return {"code": 200, "message": "success", "data": data}


def public_run(run):
    result = {
        key: run.get(key)
        for key in (
            "runId",
            "traceId",
            "status",
            "createdAt",
            "answer",
            "result",
            "plan",
            "error",
            "approval",
            "inputRequest",
        )
        if key in run
    }
    result["task"] = run["request"]["task"]
    result["conversationId"] = run["request"].get("conversationId")
    result["toolResults"] = [
        {
            "stepId": step,
            "toolName": next((s["tool"] for s in run.get("plan", []) if s["id"] == step), step),
            "data": data,
            "status": "success",
            "success": True,
        }
        for step, data in run.get("result", {}).items()
    ]
    if run.get("approval"):
        result["approvalToken"] = run["approval"]["token"]
        result["pendingAction"] = {
            "agentApprovalToken": run["approval"]["token"],
            "toolName": run["approval"]["tool"],
            **run["approval"],
        }
    return result


def create_app(runtime, authenticator, queue, vault, project="docAI", knowledge=None, lifespan=None):
    app = FastAPI(title=project + " Agent", version="1.0.0", lifespan=lifespan)
    runtime.api_auth = authenticator

    bearer = HTTPBearer(auto_error=False)

    def principal(credentials: HTTPAuthorizationCredentials | None = Depends(bearer)):
        if credentials is None:
            raise HTTPException(401, "Bearer access token required")
        return authenticator.authenticate(credentials.credentials)

    @app.exception_handler(PermissionError)
    def denied(request, exc):
        return JSONResponse(status_code=403, content={"detail": str(exc)})

    @app.exception_handler(KeyError)
    def missing(request, exc):
        return JSONResponse(status_code=404, content={"detail": str(exc)})

    @app.exception_handler(ValueError)
    def invalid(request, exc):
        return JSONResponse(status_code=409, content={"detail": str(exc)})

    def enqueue(run, p):
        DispatchOutbox(runtime.store, queue).enqueue(
            run["runId"], vault.encrypt(p.bearer.get_secret_value().encode()).decode()
        )
        return run

    @app.get("/health")
    def health():
        return {"status": "up", "service": project + "-agent"}

    @app.get("/api/v1/agent/tools")
    @app.get("/api/ai/agent/tools")
    def tools(p=Depends(principal)):
        if "agent:tools" not in p.scopes:
            raise PermissionError("agent:tools scope required")
        return envelope(runtime.registry.list(p))

    @app.post("/api/v1/agent/runs", status_code=202)
    def submit(request: RunRequest, p=Depends(principal)):
        run = enqueue(runtime.submit(request, p), p)
        return envelope(
            {
                "runId": run["runId"],
                "traceId": run["runId"],
                "status": run["status"],
                "eventsUrl": "/api/v1/agent/runs/" + run["runId"] + "/events",
            }
        )

    @app.get("/api/v1/agent/runs/{run_id}")
    @app.get("/api/ai/agent/tasks/{run_id}")
    def get_run(run_id, p=Depends(principal)):
        return envelope(public_run(runtime.store.require(run_id, p.user_id)))

    @app.get("/api/v1/agent/runs")
    @app.get("/api/ai/agent/tasks")
    def list_runs(p=Depends(principal)):
        return envelope([public_run(run) for run in runtime.store.list(p.user_id)])

    @app.post("/api/v1/agent/runs/{run_id}/cancel")
    @app.post("/api/ai/agent/tasks/{run_id}/cancel")
    def cancel(run_id, p=Depends(principal)):
        return envelope(public_run(runtime.cancel(run_id, p)))

    @app.post("/api/v1/agent/runs/{run_id}/resume", status_code=202)
    def resume(run_id, request: ResumeRequest, p=Depends(principal)):
        run = runtime.resume(run_id, p, request.token, request.approved, request.input)
        if run["status"] == "queued":
            enqueue(run, p)
        return envelope(public_run(run))

    @app.post("/api/v1/agent/runs/{run_id}/reauthorize", status_code=202)
    def reauthorize(run_id, p=Depends(principal)):
        run = runtime.store.require(run_id, p.user_id)
        if run["status"] != "authentication_required":
            raise ValueError("Run does not require renewed authorization")
        run = runtime.store.update(run_id, status="queued", error=None)
        enqueue(run, p)
        return envelope(public_run(run))

    @app.get("/api/v1/agent/runs/{run_id}/events")
    def events(run_id, p=Depends(principal), last_event_id: str = Header(default="0-0")):
        runtime.store.require(run_id, p.user_id)

        def stream():
            cursor = last_event_id
            key = runtime.store.key("events", run_id)
            while True:
                batch = runtime.store.redis.xread({key: cursor}, count=100, block=1000)
                for _, entries in batch:
                    for identity, entry in entries:
                        cursor = identity
                        yield f"id: {identity}\nevent: {entry['kind']}\ndata: {entry['data']}\n\n"
                if runtime.store.get(run_id)["status"] in TERMINAL | {
                    "action_required",
                    "input_required",
                    "authentication_required",
                }:
                    break
                if not batch:
                    yield ": keepalive\n\n"

        return StreamingResponse(
            stream(), media_type="text/event-stream", headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"}
        )

    @app.post("/api/v1/agent/conversations")
    def conversation(p=Depends(principal)):
        return envelope({"conversationId": runtime.store.create_conversation(p.user_id)})

    @app.get("/api/v1/agent/conversations/{cid}")
    def conversation_history(cid, p=Depends(principal)):
        return envelope(runtime.store.conversation(cid, p.user_id)["messages"])

    def legacy_request(data):
        # Legacy userId/model/context-approval fields never become trusted identity.
        allowed = RunRequest.model_fields
        return RunRequest.model_validate({k: v for k, v in data.items() if k in allowed})

    @app.post("/api/ai/async/agent/execute")
    def legacy_async(data: dict, p=Depends(principal)):
        run = enqueue(runtime.submit(legacy_request(data), p), p)
        return envelope({"jobId": run["runId"], "status": "queued"})

    @app.get("/api/ai/async/jobs/{run_id}")
    def legacy_job(run_id, p=Depends(principal)):
        run = runtime.store.require(run_id, p.user_id)
        status = run["status"]
        return envelope(
            {
                "jobId": run_id,
                "status": "success"
                if status in {"success", "action_required", "input_required", "authentication_required"}
                else ("failed" if status == "cancelled" else status),
                "result": public_run(run),
                "error": run.get("error"),
            }
        )

    @app.post("/api/ai/agent/execute")
    def legacy_execute(data: dict, p=Depends(principal)):
        run = runtime.submit(legacy_request(data), p)
        return envelope(public_run(runtime.execute(run["runId"], p)))

    @app.post("/api/ai/agent/approvals/confirm")
    def legacy_approve(data: dict, p=Depends(principal)):
        token = data.get("approvalToken") or data.get("context", {}).get("agentApprovalToken")
        value = runtime.store.redis.get(runtime.store.key("approval", token))
        if value is None:
            raise ValueError("Approval expired or consumed")
        run_id = json.loads(value)["runId"]
        runtime.resume(run_id, p, token, True)
        return envelope(public_run(runtime.execute(run_id, p)))

    @app.post("/api/ai/agent/approvals/{token}/cancel")
    def legacy_reject(token, p=Depends(principal)):
        value = runtime.store.redis.get(runtime.store.key("approval", token))
        if value is None:
            raise ValueError("Approval expired or consumed")
        runtime.resume(json.loads(value)["runId"], p, token, False)
        return envelope(True)

    @app.post("/api/ai/agent/chat/start")
    def legacy_chat_start(p=Depends(principal)):
        return envelope(runtime.store.create_conversation(p.user_id))

    @app.post("/api/ai/agent/chat")
    def legacy_chat(conversationId: str, data: str = Body(), p=Depends(principal)):
        run = runtime.submit(RunRequest(task=data, conversationId=conversationId), p)
        return envelope(public_run(runtime.execute(run["runId"], p)))

    @app.get("/api/ai/agent/chat/{cid}/history")
    def legacy_chat_history(cid, p=Depends(principal)):
        return envelope([m["content"] for m in runtime.store.conversation(cid, p.user_id)["messages"]])

    @app.post("/api/ai/agent/chat/{cid}/end")
    def legacy_chat_end(cid, p=Depends(principal)):
        runtime.store.conversation(cid, p.user_id)
        runtime.store.redis.delete(runtime.store.key("conversation", cid))
        runtime.store.redis.zrem(runtime.store.key("conversations", p.user_id), cid)
        return envelope(True)

    @app.get("/api/ai/agent/workbench/overview")
    def overview(p=Depends(principal)):
        return envelope(
            {
                "tools": runtime.registry.list(p),
                "tasks": [public_run(r) for r in runtime.store.list(p.user_id)],
                "conversations": runtime.store.conversations(p.user_id),
                "knowledgeJobs": [
                    public_run(r)
                    for r in runtime.store.list(p.user_id)
                    if r["request"].get("kind") == "knowledge-index"
                ],
                "user": {"userId": p.user_id},
            }
        )

    if knowledge is not None:
        from .knowledge_api import install_knowledge_routes

        install_knowledge_routes(app, knowledge, runtime, principal, queue, enqueue)
    FastAPIInstrumentor.instrument_app(app)
    return app
