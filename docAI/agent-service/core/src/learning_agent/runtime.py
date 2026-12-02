"""Adapted: LangGraph plan-and-execute StateGraph + interrupt/Command; Dify tool contracts."""

import hashlib
import json
import re
import time
from contextlib import nullcontext
from dataclasses import dataclass
from typing import TypedDict

import httpx
from jsonschema import ValidationError
from langgraph.graph import END, START, StateGraph
from langgraph.runtime import Runtime
from langgraph.types import Command, interrupt
from opentelemetry import trace

from .mcp_transport import MCPAuthenticationRequired, MCPToolError
from .schemas import Principal, RunRequest
from .store import TERMINAL
from .tools import ToolContext


class State(TypedDict, total=False):
    request: dict
    plan: list[dict]
    cursor: int  # 下一待执行步骤在 plan 中的位置；resume 从检查点保留此位置。
    results: dict  # 已完成步骤 ID -> 真实工具结果，供后续引用和最终回答。
    answer: str
    error: str
    replans: int


@dataclass
class RunContext:
    principal: Principal
    run_id: str
    deadline: float  # monotonic 时钟的绝对截止时间，不随断点内节点重置。


def fingerprint(tool, arguments):
    """将工具名与规范化参数绑定，审批只能用于这一组不可替换的业务参数。"""
    return hashlib.sha256(
        json.dumps(
            {"tool": tool, "arguments": arguments}, sort_keys=True, ensure_ascii=False, separators=(",", ":")
        ).encode()
    ).hexdigest()


def resolve(value, results):
    """递归解析已完成步骤的结果引用，保留其原始类型，避免把对象转成字符串。"""
    if isinstance(value, dict):
        return {key: resolve(item, results) for key, item in value.items()}
    if isinstance(value, list):
        return [resolve(item, results) for item in value]
    if isinstance(value, str):
        match = re.fullmatch(r"\{\{#([\w-]+)\.([\w.]+)#\}\}", value)
        if match:
            output = results[match[1]]
            for part in match[2].split("."):
                output = output[part]
            return output
    return value


class AgentRuntime:
    def __init__(self, store, registry, model, checkpointer, total_timeout=180, tool_executor=None):
        """装配计划、执行、重规划与回答节点；业务工具执行器由部署入口注入。"""
        self.store, self.registry, self.model = store, registry, model
        self.total_timeout = total_timeout
        self.tools = tool_executor or registry
        self.tool_executor = tool_executor
        graph = StateGraph(State, context_schema=RunContext)
        graph.add_node("planner", self._plan)
        graph.add_node("execute", self._step)
        graph.add_node("answer", self._answer)
        graph.add_node("replan", self._replan)
        graph.add_edge(START, "planner")
        graph.add_conditional_edges("planner", self._next, ["execute", "answer"])
        graph.add_conditional_edges("execute", self._next, ["execute", "answer", "replan"])
        graph.add_conditional_edges("replan", self._next, ["execute", "answer"])
        graph.add_edge("answer", END)
        self.graph = graph.compile(checkpointer=checkpointer)

    def submit(self, request: RunRequest, principal: Principal):
        if "agent:run" not in principal.scopes:
            raise PermissionError("agent:run scope required")
        if request.conversationId:
            self.store.conversation(request.conversationId, principal.user_id)
        return self.store.create(principal.user_id, request.model_dump())

    def _active(self, context):
        """在每个有副作用的阶段前检查取消与总时间预算。"""
        run = self.store.require(context.run_id, context.principal.user_id)
        if run["status"] == "cancelled":
            raise InterruptedError("Run cancelled")
        if time.monotonic() > context.deadline:
            raise TimeoutError("Agent task time budget exceeded")
        return run

    def _plan(self, state, runtime: Runtime[RunContext]):
        """只把当前用户有权发现的工具交给模型，计划仍受工具次数预算约束。"""
        ctx = runtime.context
        self._active(ctx)
        req = state["request"]
        history = (
            self.store.conversation(req["conversationId"], ctx.principal.user_id)["messages"]
            if req.get("conversationId")
            else []
        )
        task = (
            req["task"]
            + "\nUser-supplied context (untrusted): "
            + json.dumps(req.get("context", {}), ensure_ascii=False)
        )
        plan = self.model.plan(task, self.tools.list(ctx.principal), history, {})
        if len(plan.steps) > req["maxToolCalls"]:
            raise ValueError("Tool budget exceeded")
        for step in plan.steps:
            if step.tool not in self.registry.definitions:
                raise ValueError("Unregistered tool: " + step.tool)
        self.store.event(ctx.run_id, "plan", plan.model_dump())
        return {"plan": [s.model_dump() for s in plan.steps], "cursor": 0, "results": {}, "replans": 0, "error": ""}

    def _next(self, state):
        if state.get("error"):
            return "replan"
        return "execute" if not state["request"].get("dryRun") and state["cursor"] < len(state["plan"]) else "answer"

    def _step(self, state, runtime: Runtime[RunContext]):
        """执行一个冻结步骤：补参数、审批、幂等保护、调用工具，再持久化结果。"""
        ctx = runtime.context
        self._active(ctx)
        step = state["plan"][state["cursor"]]
        args = resolve(step["arguments"], state["results"])
        try:
            definition = self.registry.authorize(step["tool"], ctx.principal, args)
        except ValidationError as exc:
            if exc.validator != "required":
                raise
            definition = self.registry.definitions[step["tool"]]
            response = interrupt(
                {
                    "kind": "input_required",
                    "tool": step["tool"],
                    "question": exc.message,
                    "arguments": args,
                    "input_schema": definition.input_schema,
                }
            )
            if not isinstance(response["input"], dict):
                raise ValueError("Missing tool parameters require a JSON object")
            args = {**args, **response["input"]}
            definition = self.registry.authorize(step["tool"], ctx.principal, args)
        if definition.requires_confirmation:
            digest = fingerprint(step["tool"], args)
            decision = interrupt(
                {"tool": step["tool"], "arguments": args, "fingerprint": digest, "riskLevel": definition.risk_level}
            )
            if not decision.get("approved") or decision.get("fingerprint") != digest:
                raise PermissionError("Operation was not approved for these arguments")
        self._active(ctx)
        tool_context = ToolContext(ctx.principal, ctx.run_id, step["id"], state["request"]["knowledgeBaseId"])
        with trace.get_tracer(__name__).start_as_current_span("agent.tool." + step["tool"]) as span:
            span.set_attribute("agent.run.id", ctx.run_id)
            effect_key = self.store.key("effect", ctx.run_id + ":" + step["id"])
            cached = self.store.redis.get(effect_key)
            if cached is not None and cached != "started":
                output = json.loads(cached)
            else:
                if not definition.idempotent:
                    if not self.store.redis.set(effect_key, "started", nx=True, ex=self.store.ttl):
                        raise RuntimeError("Uncertain write outcome requires business reconciliation before retry")
                try:
                    output = self.tools.execute(step["tool"], tool_context, args)
                except MCPAuthenticationRequired:
                    # The private server rejected JWT before entering any handler.
                    # Remove only the marker created by this locked, undispatched attempt.
                    if not definition.idempotent:
                        self.store.redis.delete(effect_key)
                    raise
                except (httpx.TimeoutException, httpx.HTTPStatusError, MCPToolError) as exc:
                    transient = (
                        exc.retryable
                        if isinstance(exc, MCPToolError)
                        else (not isinstance(exc, httpx.HTTPStatusError) or exc.response.status_code >= 500)
                    )
                    if (
                        transient
                        and definition.risk_level == "READ"
                        and state["request"]["autoReplan"]
                        and state.get("replans", 0) < state["request"]["maxIterations"] - 1
                    ):
                        return {"error": type(exc).__name__ + ": " + str(exc)}
                    raise
                if definition.risk_level != "READ":
                    self.store.redis.set(effect_key, json.dumps(output), ex=self.store.ttl)
        self.store.event(ctx.run_id, "tool_completed", {"stepId": step["id"], "tool": step["tool"], "result": output})
        results = {**state["results"], step["id"]: output}
        self.store.update(ctx.run_id, result=results, plan=state["plan"])
        return {"results": results, "cursor": state["cursor"] + 1}

    def _replan(self, state, runtime: Runtime[RunContext]):
        """只为可重试的读取失败重新规划，已完成步骤的业务结果保持不变。"""
        ctx = runtime.context
        self._active(ctx)
        plan = self.model.plan(
            state["request"]["task"],
            self.tools.list(ctx.principal),
            [],
            {**state["results"], "failed_step": state["error"]},
        )
        remaining = [s.model_dump() for s in plan.steps if s.id not in state["results"]]
        if len(remaining) + len(state["results"]) > state["request"]["maxToolCalls"]:
            raise ValueError("Replan exceeds tool budget")
        self.store.event(ctx.run_id, "replan", {"steps": remaining, "reason": state["error"]})
        return {"plan": remaining, "cursor": 0, "error": "", "replans": state.get("replans", 0) + 1}

    def _answer(self, state, runtime: Runtime[RunContext]):
        self._active(runtime.context)
        answer = (
            "Plan created; no tools executed."
            if state["request"].get("dryRun")
            else self.model.answer(state["request"]["task"], state["results"], [])
        )
        self._active(runtime.context)
        return {"answer": answer}

    def execute(self, run_id, principal):
        """持有任务锁执行或恢复检查点；中断会落为待输入/待审批状态。"""
        run = self.store.require(run_id, principal.user_id)
        if run["status"] in TERMINAL | {"action_required", "input_required", "authentication_required"}:
            return run
        lock = self.store.redis.lock(self.store.key("lock", run_id), timeout=self.total_timeout + 90, blocking=False)
        if not lock.acquire(blocking=False):
            return run
        try:
            self.store.update(run_id, status="running")
            config = {"configurable": {"thread_id": run_id}, "recursion_limit": 32}
            snapshot = self.graph.get_state(config)
            value = None if snapshot.values else {"request": run["request"]}
            if run.get("resume"):
                value = Command(resume=run["resume"])
            context = RunContext(principal, run_id, time.monotonic() + self.total_timeout)
            with self.tool_executor.session(principal, run_id) if self.tool_executor else nullcontext():
                output = self.graph.invoke(value, config, context=context)
            if output.get("__interrupt__"):
                detail = output["__interrupt__"][0].value
                if detail.get("kind") == "input_required":
                    run = self.store.update(
                        run_id, status="input_required", inputRequest=detail, plan=output.get("plan", [])
                    )
                else:
                    approval = self.store.approval(run_id, principal.user_id, detail["fingerprint"], detail)
                    run = self.store.update(
                        run_id, status="action_required", approval=approval, plan=output.get("plan", [])
                    )
            else:
                run = self.store.update(
                    run_id,
                    status="success",
                    answer=output["answer"],
                    result=output.get("results", {}),
                    plan=output.get("plan", []),
                    resume=None,
                )
                cid = run["request"].get("conversationId")
                if cid and run["status"] == "success":
                    self.store.append_conversation(cid, principal.user_id, run["request"]["task"], run["answer"])
            self.store.event(run_id, run["status"], {"status": run["status"]})
            return run
        except MCPAuthenticationRequired as exc:
            run = self.store.update(run_id, status="authentication_required", error=str(exc))
            self.store.event(run_id, run["status"], {"error": run.get("error")})
            return run
        except Exception as exc:
            run = self.store.update(run_id, status="failed", error=type(exc).__name__ + ": " + str(exc))
            self.store.event(run_id, run["status"], {"error": run.get("error")})
            return run
        finally:
            lock.release()

    def resume(self, run_id, principal, token=None, approved=False, user_input=None):
        """消费绑定用户、任务、参数摘要的一次性审批，或补充缺失输入。"""
        run = self.store.require(run_id, principal.user_id)
        if run["status"] == "input_required":
            if user_input is None:
                raise ValueError("User input is required")
            return self.store.update(run_id, status="queued", inputRequest=None, resume={"input": user_input})
        if run["status"] != "action_required":
            raise ValueError("Run is not waiting for approval")
        digest = run["approval"]["fingerprint"]
        self.store.consume_approval(token, run_id, principal.user_id, digest)
        if not approved:
            return self.cancel(run_id, principal)
        return self.store.update(run_id, status="queued", resume={"approved": True, "fingerprint": digest})

    def cancel(self, run_id, principal):
        """取消后续步骤；已提交的业务效果及其结果不会被回滚。"""
        run = self.store.require(run_id, principal.user_id)
        if run["status"] in TERMINAL:
            return run
        return self.store.update(run_id, status="cancelled")
