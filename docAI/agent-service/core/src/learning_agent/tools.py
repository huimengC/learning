"""Adapted: Dify ToolManager/provider contracts, HTTP tool invocation, allowlists."""

from dataclasses import dataclass
from typing import Callable

from jsonschema import validate
from langgraph.types import interrupt

from .schemas import Principal, ToolDefinition


@dataclass
class ToolContext:
    principal: Principal
    run_id: str
    step_id: str
    knowledge_base_id: str = "default"


class ToolRegistry:
    def __init__(self):
        self.definitions: dict[str, ToolDefinition] = {}
        self.handlers: dict[str, Callable] = {}
        self.register(
            ToolDefinition(
                name="user.ask",
                description="Ask the authenticated user for missing business information",
                required_scopes=["agent:run"],
                input_schema={
                    "type": "object",
                    "properties": {"question": {"type": "string", "minLength": 1}},
                    "required": ["question"],
                    "additionalProperties": False,
                },
            ),
            self._ask_user,
        )

    @staticmethod
    def _ask_user(context, arguments):
        """在宿主图中中断并等待用户输入，此控制工具不移入 MCP 子进程。"""
        response = interrupt(
            {
                "kind": "input_required",
                "tool": "user.ask",
                "question": arguments["question"],
                "input_schema": {"type": ["string", "object"]},
            }
        )
        return {"answer": response["input"]}

    def register(self, definition, handler):
        if definition.name in self.definitions:
            raise ValueError("Duplicate tool: " + definition.name)
        self.definitions[definition.name] = definition
        self.handlers[definition.name] = handler

    def list(self, principal):
        return [
            d.model_dump()
            for d in self.definitions.values()
            if d.enabled
            and set(d.required_scopes).issubset(principal.scopes)
            and (not d.required_roles or principal.role in d.required_roles)
        ]

    def authorize(self, name, principal, arguments):
        """同时校验启用状态、scope、角色及 JSON Schema；模型不能授予业务权限。"""
        definition = self.definitions[name]
        if not definition.enabled or not set(definition.required_scopes).issubset(principal.scopes):
            raise PermissionError("Tool scope denied: " + name)
        if definition.required_roles and principal.role not in definition.required_roles:
            raise PermissionError("Tool role denied: " + name)
        validate(arguments, definition.input_schema)
        return definition

    def execute(self, name, context, arguments):
        self.authorize(name, context.principal, arguments)
        return self.handlers[name](context, arguments)


class HttpTool:
    def __init__(self, client, method, path, service_token, timeout=5, path_keys=()):
        self.client, self.method, self.path = client, method, path
        self.service_token, self.timeout, self.path_keys = service_token, timeout, path_keys

    def __call__(self, context, arguments):
        """固定服务和路径，透传用户/服务双身份及步骤幂等键，由 Java 再校验业务权限。"""
        from urllib.parse import quote

        path = self.path
        payload = dict(arguments)
        for key in self.path_keys:
            path = path.replace("{" + key + "}", quote(str(payload.pop(key)), safe=""))
        headers = {
            "Authorization": "Bearer " + context.principal.bearer.get_secret_value(),
            "X-Service-Token": self.service_token,
            "X-Trace-Id": context.run_id,
            "Idempotency-Key": context.run_id + ":" + context.step_id,
        }
        from opentelemetry.propagate import inject

        inject(headers)
        response = self.client.request(
            self.method,
            path,
            headers=headers,
            timeout=self.timeout,
            **({"params": payload} if self.method in {"GET", "DELETE"} else {"json": payload}),
        )
        response.raise_for_status()
        body = response.json()
        if isinstance(body, dict) and "success" in body:
            if not body["success"]:
                raise RuntimeError("Java business error: " + str(body.get("errorMsg")))
            return body.get("data")
        if isinstance(body, dict) and "code" in body:
            if body["code"] != 200:
                raise RuntimeError("Java business error: " + str(body.get("message")))
            return body.get("data")
        return body
