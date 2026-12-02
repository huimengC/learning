"""Adapted: Dify tool entities/Pydantic params; LangGraph plan-and-execute Plan."""

from typing import Any, Literal

from pydantic import BaseModel, ConfigDict, Field, SecretStr, model_validator


class Principal(BaseModel):
    user_id: str
    scopes: set[str]
    role: str = "user"
    bearer: SecretStr


class ToolDefinition(BaseModel):
    name: str
    version: str = "1.0"
    description: str
    input_schema: dict[str, Any] = Field(default_factory=lambda: {"type": "object", "additionalProperties": False})
    output_schema: dict[str, Any] = Field(default_factory=dict)
    # 工具元数据由服务端声明；模型只能选择工具，不能放宽授权或确认策略。
    required_scopes: list[str] = Field(default_factory=list)
    required_roles: list[str] = Field(default_factory=list)
    risk_level: Literal["READ", "WRITE", "DESTRUCTIVE"] = "READ"
    # 保留已发布的目录字段以兼容客户端；实际超时/重规划由执行实现管理。
    timeout: float = 5
    retry_policy: int = Field(default=0, ge=0, le=2)
    # 非幂等写入一旦结果不确定，保留 started 标记等待业务对账，禁止自动重放。
    idempotent: bool = True
    requires_confirmation: bool = False
    enabled: bool = True


class PlanStep(BaseModel):
    id: str = Field(pattern=r"^[a-zA-Z][a-zA-Z0-9_-]{0,63}$")
    tool: str
    arguments: dict[str, Any] = Field(default_factory=dict)
    depends_on: list[str] = Field(default_factory=list)


class Plan(BaseModel):
    steps: list[PlanStep] = Field(default_factory=list, max_length=12)

    @model_validator(mode="after")
    def ordered_dependencies(self):
        seen = set()
        for step in self.steps:
            if step.id in seen or not set(step.depends_on).issubset(seen):
                raise ValueError("Steps must have unique IDs and depend only on prior steps")
            seen.add(step.id)
        return self


class RunRequest(BaseModel):
    model_config = ConfigDict(extra="forbid", populate_by_name=True)
    task: str = Field(min_length=1, max_length=20000)
    conversationId: str | None = None
    knowledgeBaseId: str = "default"
    context: dict[str, Any] = Field(default_factory=dict)
    maxToolCalls: int = Field(default=8, ge=0, le=12)
    maxIterations: int = Field(default=3, ge=1, le=4)
    autoReplan: bool = True
    dryRun: bool = False


class ResumeRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    token: str | None = None
    approved: bool = False
    input: str | dict[str, Any] | None = None
