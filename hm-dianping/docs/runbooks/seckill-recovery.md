# 秒杀 v2 运行与恢复

## 首次上线/切换

1. 停止v1秒杀入口和消费者，备份MySQL与Redis。检查旧订单重复：`SELECT user_id,voucher_id,COUNT(*) FROM tb_voucher_order GROUP BY user_id,voucher_id HAVING COUNT(*)>1`。人工处理确认后的重复，不能自动删除历史订单。
2. 对现有数据库执行 `src/main/resources/db/migration/V20261130_02__seckill_order_idempotency.sql`。本脚本一次执行，应用不自动运行DDL。消费者启动会检查新schema存在。
3. 启用v2消费者；若有v1 `stream.orders`，仅在v1完全停止后以 `hmdp.seckill.migrate-legacy=true` 启动一次，迁移原始预扣消息。完成后关闭迁移开关。v2通过SQL唯一约束处理重复/已落库消息。保留旧stream用于审计。
4. 核对每个活动的数据库库存、`seckill:stock:{voucherId}`、v2预占及旧购买资格。新活动创建在DB提交后发布Redis库存；若发布失败，禁止猜测库存并覆盖，先确认活动尚未接受任何预占，再按数据库权威库存补发布。
5. 部署前统一JVM时区，使数据库活动LocalDateTime含义一致；Lua比较使用Redis TIME。当前脚本适用于单Redis实例，未宣称跨slot集群可运行。

## 故障处理

- Worker崩溃：另一实例在pending-idle-ms后XCLAIM原消息。不要删除Pending或手工ACK未确认订单。
- MySQL提交成功、ACK失败：保留消息，重消费识别订单ID并完成ACK，不重复扣库存。
- MySQL不可用：保留Pending和Redis预占；无法确认订单结果时绝不补偿。恢复数据库后重试。
- 持久化连续失败：事务锁定同一活动行，确认无订单后提交 `tb_seckill_failure` 墓碑；再原子补偿库存、移除用户资格、写 `hmdp:seckill:v2:orders:dlq`、ACK。重复补偿不会重复加库存，迟到消费者读到墓碑不会再次扣数据库。
- DLQ：检查failure表reason、原stream事件、当前订单；不要删除墓碑后直接重放原orderId。修复原因后由业务重新预约新订单，或执行经审计的人工修复。
- 对账日志是多数据源观察，不是原子快照。先停止活动流量并等待Pending归零再核对差异。不得直接把Redisstock覆盖成MySQLstock（会丢失尚未落库预占）。
- 回滚：先停止入口、清空v2未决处理（保留审计记录），再切换旧代码。不得让v1/v2同时接收同一活动；旧版本不识别v2状态。

## 真实集成测试

测试使用专属无卷容器 `hmdp-order-test-redis` (redis:7.2-alpine,127.0.0.1:26380) 和 `hmdp-order-test-mysql` (mysql:8.4.13,127.0.0.1:23306,hmdp_orders_test)。数据库仅测试密码，不能用于业务环境。

PowerShell：`$env:HMDP_ORDER_INTEGRATION='true'; mvn -B '-Dtest=SeckillOrderIntegrationTest' test`。

测试覆盖1000个请求、最多32个并发工作线程下的原子预约/不超卖、重复用户请求、数据库回滚、重复投递、消费者退出Pending恢复、提交成功未ACK、重复补偿、活动时间、只读对账和v1预扣消息迁移。默认未设置环境变量时该集成类跳过，不能把跳过当成集成已验收。日志保存 `E:/refactor-evidence/hm-seckill-integration.log`。
