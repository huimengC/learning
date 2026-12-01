"""Adapted: Dify typed tools/provider catalog; yudao HTTP contracts, hm bridge APIs."""

from learning_agent.schemas import ToolDefinition
from learning_agent.tools import HttpTool, ToolRegistry


def schema(properties, required=()):
    return {
        "type": "object",
        "properties": properties,
        "required": list(required),
        "additionalProperties": False,
    }


def create_catalog(settings, clients, model):
    registry = ToolRegistry()
    client = clients["java"]
    secret = settings.java_service_token.get_secret_value()

    def register(
        name,
        description,
        path,
        properties,
        required=(),
        scope="shop:read",
        method="GET",
        confirm=False,
        path_keys=(),
    ):
        definition = ToolDefinition(
            name=name,
            description=description,
            input_schema=schema(properties, required),
            required_scopes=[scope],
            risk_level="WRITE" if method == "POST" else "READ",
            requires_confirmation=confirm,
        )
        handler = HttpTool(client, method, "/internal/agent/" + path, secret, path_keys=path_keys)
        if name == "customer.feedback.create":
            raw = handler
            handler = lambda ctx, args: raw(ctx, {**args, "idempotencyKey": ctx.run_id + ":" + ctx.step_id})
        registry.register(definition, handler)

    integer = {"type": "integer", "minimum": 1}
    string = {"type": "string", "minLength": 1}
    register(
        "shop.search",
        "搜索真实商户",
        "shop/search",
        {"name": string, "typeId": integer, "page": integer},
    )
    register(
        "shop.detail",
        "查询商户详情",
        "shop/{id}",
        {"id": integer},
        ("id",),
        path_keys=("id",),
    )
    register(
        "voucher.list",
        "查询商户优惠券",
        "vouchers",
        {"shopId": integer},
        ("shopId",),
        scope="voucher:read",
    )
    for name in ("voucher.detail", "voucher.eligibility"):
        register(
            name,
            "查询优惠券详情及使用规则",
            "vouchers/{id}",
            {"id": integer},
            ("id",),
            scope="voucher:read",
            path_keys=("id",),
        )
    for name in ("seckill.status", "seckill.stock"):
        register(
            name,
            "查询秒杀活动状态或库存快照",
            "seckill/{voucherId}/" + name.split(".")[1],
            {"voucherId": integer},
            ("voucherId",),
            scope="seckill:read",
            path_keys=("voucherId",),
        )
    register("order.list", "查询本人订单", "orders", {"page": integer}, scope="order:read")
    for name in ("order.detail", "order.explain"):
        register(
            name,
            "查询并解释本人订单状态",
            "orders/{id}",
            {"id": integer},
            ("id",),
            scope="order:read",
            path_keys=("id",),
        )
    register(
        "customer.policy.search",
        "搜索已发布的真实客服政策",
        "policy/search",
        {"query": string},
        ("query",),
        scope="shop:read",
    )
    register(
        "customer.feedback.create",
        "确认后提交客服反馈",
        "feedback",
        {"content": {"type": "string", "minLength": 1, "maxLength": 2000}},
        ("content",),
        scope="customer:write",
        method="POST",
        confirm=True,
    )
    return registry, None
