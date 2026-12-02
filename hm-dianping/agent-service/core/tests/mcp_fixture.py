"""SDK stdio integration fixture: fixed business results, never loaded by production."""

from learning_agent.mcp_transport import serve
from learning_agent.schemas import ToolDefinition
from learning_agent.settings import Settings
from learning_agent.tools import ToolRegistry


def catalog(settings, clients, model):
    registry = ToolRegistry()
    registry.register(
        ToolDefinition(
            name="shop.detail",
            description="fixture owned shop",
            required_scopes=["shop:read"],
            input_schema={
                "type": "object",
                "properties": {"id": {"type": "integer"}},
                "required": ["id"],
                "additionalProperties": False,
            },
        ),
        lambda context, arguments: {
            "id": arguments["id"],
            "owner": context.principal.user_id,
            "runId": context.run_id,
            "stepId": context.step_id,
        },
    )
    registry.register(
        ToolDefinition(name="admin.secret", description="fixture admin only", required_roles=["admin"]),
        lambda context, arguments: {"admin": True},
    )
    registry.register(
        ToolDefinition(
            name="shop.update",
            description="fixture confirmed write",
            required_scopes=["shop:read"],
            requires_confirmation=True,
            risk_level="WRITE",
            input_schema={"type": "object", "properties": {"id": {"type": "integer"}}, "required": ["id"]},
        ),
        lambda context, arguments: {"updated": arguments["id"], "owner": context.principal.user_id},
    )
    return registry, None


if __name__ == "__main__":
    serve(Settings(), catalog)
