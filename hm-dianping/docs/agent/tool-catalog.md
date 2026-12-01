# 实际注册工具清单

该表从当前 catalog 定义生成；作用域与 Java 最终资源授权同时生效。

| 工具 | scope | 角色 | 风险 | 单独审批 |
| --- | --- | --- | --- | --- |
| user.ask | agent:run | 已认证用户 | READ | False |
| shop.search | shop:read | 已认证用户 | READ | False |
| shop.detail | shop:read | 已认证用户 | READ | False |
| voucher.list | voucher:read | 已认证用户 | READ | False |
| voucher.detail | voucher:read | 已认证用户 | READ | False |
| voucher.eligibility | voucher:read | 已认证用户 | READ | False |
| seckill.status | seckill:read | 已认证用户 | READ | False |
| seckill.stock | seckill:read | 已认证用户 | READ | False |
| order.list | order:read | 已认证用户 | READ | False |
| order.detail | order:read | 已认证用户 | READ | False |
| order.explain | order:read | 已认证用户 | READ | False |
| customer.policy.search | shop:read | 已认证用户 | READ | False |
| customer.feedback.create | customer:write | 已认证用户 | WRITE | True |

工具参数 schema 和 HTTP 目标以 agent-service/app/tools/catalog.py 为准，未知 output_schema 严格沿用 Dify ToolEntity 的空 schema，不假定所有 Java 响应都是 object。
