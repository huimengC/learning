# 秒杀活动发布参考映射

2026-11-30；本地实现与验证，不部署现有业务数据库。

| 本项目文件 | 已阅读的实际参考文件/符号 | 适配内容 | 未采用及原因 |
| --- | --- | --- | --- |
| `src/main/java/com/hmdp/order/SeckillPublicationOutbox.java` | gruelbox/transaction-outbox `transactionoutbox-core/src/main/java/com/gruelbox/transactionoutbox/DefaultPersistor.java`，`save/lock` | 事务内写入活动 ID、初始库存；轮询和行锁；失败次数、下次投递时间、错误记录 | 不引入反射调用序列化、全框架自动建表；这里只投递单一库存发布事件 |
| `src/main/java/com/hmdp/order/SeckillPublicationDispatcher.java` | 同仓库 `TransactionOutboxImpl.java#processNowInternal/updateAttemptCount`；yudao-cloud `yudao-framework/yudao-spring-boot-starter-protection/src/main/java/cn/iocoder/yudao/framework/signature/core/redis/ApiSignatureRedisDAO.java#setNonce` | 行锁内投递再标记；失败在独立事务更新重试；Redis SET NX 防止投递重放重置已预扣库存 | 不采用无限同步重试；保留数据库记录，由调度器再次投递 |
| `src/main/java/com/hmdp/service/impl/VoucherServiceImpl.java` | 上述 DefaultPersistor#save；原项目同名类 addSeckillVoucher | 活动、库存和发布事件同一数据库事务，替换不可恢复的 afterCommit Redis SET | 不在请求中等待 Redis；新增活动可能短暂未发布，期间预订不会成功 |
| `src/main/resources/db/migration/V5__seckill_publication_outbox.sql` | DefaultPersistor 的 attempts/nextAttemptTime/processed 字段及本项目 V2 迁移 | 独立库存事件表、活动唯一约束、待投递索引 | 不自动修改生产库；先由运维执行迁移 |
| `src/test/java/com/hmdp/order/SeckillPublicationIntegrationTest.java` | transaction-outbox 的事务持久化/处理测试模式；本项目 SeckillOrderIntegrationTest 隔离配置 | 真实 MySQL/Redis 验证回滚、断连保留、恢复投递、重放不增库存和强制事务 | Redis 连接失败通过 mock 注入，数据持久化和恢复投递用真实服务；不访问现有业务库 |

参考快照：`E:/refactor-references/transaction-outbox/`；yudao-cloud 固定提交见原参考清单。首次缺少实现时测试编译失败记录为 `publication-red.log`；实现后 4 项新测试及 12 项订单测试通过，日志 `E:/refactor-evidence/publication-green.log`。Boot 4 下包含该套件的 54 项测试再次全部通过。

Redis 的初始发布仅适用于**新活动**。活动运行期间不能直接删除库存 key 或重放数据库初始库存。Redis 数据丢失需按秒杀对账手册停止预订、核对数据库库存和未完成预留后恢复；本调度器不会自行覆盖活动库存。投递延迟/失败可查本表的 attempts、last_error、next_attempt_at；已投递记录保留用于审计。
