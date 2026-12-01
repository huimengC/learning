# 秒杀及订单：实际参考映射

日期：2026-11-30。原始 HTTP 接口保持 `/voucher-order/seckill/{id}`；实现采用 v2 Redis Stream，不覆盖旧消息。以下为已实现映射，不代表整项重构已验收。

## 已阅读源文件

- yudao-cloud `ac93202099e5fb2ddcd95413f4146506dedf34d7`：
  - `yudao-framework/yudao-spring-boot-starter-mq/src/main/java/cn/iocoder/yudao/framework/mq/redis/core/stream/AbstractRedisStreamMessageListener.java#onMessage`：成功消费后ACK原stream。
  - 同模块 `core/job/RedisPendingMessageResendJob.java#execute`：分批XPENDING、超时恢复、失败保留消息。
  - 同模块 `config/YudaoRedisMQConsumerAutoConfiguration.java#redisStreamMessageListenerContainer`：消费组初始化、实例消费身份、禁用autoACK。未采用空catch；只接受BUSYGROUP这一已知已初始化结果。
  - `yudao-module-mall/yudao-module-trade-server/src/main/java/cn/iocoder/yudao/module/trade/service/order/TradeOrderUpdateServiceImpl.java#createOrder`：订单数据库事务，库存及订单一致性。
  - `yudao-module-mall/yudao-module-statistics-server/src/main/java/cn/iocoder/yudao/module/statistics/service/trade/TradeOrderStatisticsServiceImpl.java#getOrderSummary`：独立只读交易统计及比较。
- Redis `7.2`：`tests/unit/type/stream-cgroups.tcl`：XGROUP MKSTREAM、XREADGROUP、XCLAIM、XPENDING、XACK实际命令及恢复测试。补充来源，未移入Redis源码。
- RuoYi-Vue `c61d958abbe5b7fc125fbfd60dfdd6b85c36cb94`：`ruoyi-framework/src/main/java/com/ruoyi/framework/manager/ShutdownManager.java#destroy`：后台执行器随应用关闭。
- 本地原始 `src/main/resources/seckill.lua`、`VoucherOrderServiceImpl`、`VoucherServiceImpl`、`db/hmdp.sql`：资格预占、库存key、现有返回结构、订单字段及SQL风格。

## 逐文件适配

| 本项目文件 | 参考与具体实现点 | 必要适配；未采用内容 |
| --- | --- | --- |
| `service/impl/VoucherOrderServiceImpl.java` | 原始入口及Lua参数方式，yudao独立消费者分层 | 保留旧接口和ID生成；增加活动时间和同用户同券预约幂等；移除私有方法自调用事务及硬编码ACK。活动元数据仍读取MySQL，不声称纯Redis热路径。 |
| `service/impl/VoucherServiceImpl.java` | 原始创建事务，yudao事务提交后外部副作用边界 | Redis库存改在afterCommit发布；未强加分布式事务。发布失败仍需运维补发布，尚未新增活动发布Outbox。 |
| `order/SeckillOrderPersistence.java` | yudao `createOrder` 事务、条件库存扣减、原始订单schema | 独立代理事务，锁定活动库存行，重复消息不再扣库存；失败墓碑与消费共享同一行锁，阻止补偿后迟到消费创建订单。未移入支付/物流/商城模型。 |
| `order/SeckillOrderWorker.java` | yudao Stream消费、Pending恢复及实例身份、RuoYi shutdown | 原消息ID XCLAIM替代重新XADD再ACK；数据库提交后才ACK。有限attempts、数据库可确认失败后才补偿；数据库不可用时保留Pending。线程数1..32可配置，不引入第二消息中间件。 |
| `order/SeckillReconciliation.java` | yudao独立交易统计/比较 | 报告数据库余量、Redis余量、尚未落库预占；非原子观察，发现差异只告警、不自动改库存；大活动扫描成本需要后续监控。 |
| `reserve-v2.lua` | 原始seckill.lua库存及资格原子操作 | Redis TIME活动边界、buyer=>orderId重复请求返回同预约、写入v2持久预约状态。保留legacy stock key及旧购买资格判定；不支持Redis Cluster跨slot。 |
| `group-v2.lua` | yudao消费组初始化、Redis MKSTREAM测试 | 显式处理BUSYGROUP，不吞其他配置错误。 |
| `poll-v2.lua` | yudao XPENDING超时分批恢复，Redis XCLAIM测试 | 不删除旧记录，不创建重复消息；先恢复最多100条，后读取10条新消息；无消息返回JSON空数组。 |
| `complete-v2.lua` | yudao成功后ACK | Redis中预约完成状态和ACK原子执行；MySQL成功但Redis失败可安全重消费。 |
| `compensate-v2.lua` | 原始Lua原子库存/资格修改、yudao订单失败与库存一致性边界 | SQL失败墓碑已提交才执行；一次性恢复库存、移除资格、DLQ及ACK。非预占状态重复执行不重复加库存；不采用无依据的通用重试。 |
| `migrate-legacy-v2.lua` | yudao Pending恢复、Redis XCLAIM/XREADGROUP/XACK | 仅显式cutover开关启用，在v1生产者已停止时迁移原预扣消息，不再次扣Redis。未自动与v1消费者并行。 |
| `db/migration/V20261130_02__seckill_order_idempotency.sql` | 原始hmdp表、yudao数据库幂等事务要求 | 增量唯一约束/可空幂等key/失败墓碑，不覆盖旧表。已有重复记录需人工核对，禁止擅删历史订单。 |
| `order/SeckillOrderIntegrationTest.java` | yudao Stream恢复测试、事务订单测试及原始schema | 独立26380 Redis及23306 MySQL，仅测试库可清空；真实1000请求/rollback/重复消费/Pending/补偿/迁移验证。不mock核心SQL与Lua。 |

## 配置与异常方式

`hmdp.seckill.consumer-enabled=true`、`concurrency=2`、`pending-idle-ms=30000`、`max-attempts=5`、`migrate-legacy=false`、`reconcile-interval-ms=60000`。未知数据库提交结果不补偿、不ACK；失败只记录订单ID/尝试次数和异常，不吞数据库错误。当前为Redis单实例部署，不将本Lua用于Redis Cluster。

Dify及Dify plugins用于Python Agent，不用于替代Java订单事务；本批没有复制它们的业务实现。商城支付、物流、多租户、完整插件市场均未移入。

## 千请求同时起跑验证

SeckillOrderIntegrationTest#thousandConcurrentRequestsDoNotOversell 追加 JDK21 CountDownLatch 双门控，并采用 newVirtualThreadPerTaskExecutor。已先读取 OpenJDK/jdk21u 的 src/java.base/share/classes/java/util/concurrent/CountDownLatch.java#Driver 与 Executors.java#newVirtualThreadPerTaskExecutor。旧40线程池无法使1000任务同时到达起跑门控，新增断言先失败；改为每任务一个虚拟线程后再运行真实Redis/MySQL验收。不从该离线用例推导生产吞吐，不复制JDK示例中的空catch。
