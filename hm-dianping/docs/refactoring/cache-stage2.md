# 商铺缓存阶段：运行、验证与回滚

2026-11-30，依据用户原方案4.2及阶段2执行；参考映射见 `cache-stage2-reference-mapping.md`。

## 实际落地

- 查询链：Caffeine L1（默认2秒、最多10000项）→ Redis L2 → MySQL。Caffeine按key合并同进程重建，Redisson锁限制跨实例重建。
- Redis L2使用 `cache:shop:v2:{id}`，沿用RedisData的data/expireTime格式。默认逻辑有效30分钟、保留过期值5分钟，并增加最多10%的TTL随机量。空记录缓存2分钟。原 `cache:shop:{id}` 不混读，新版本自然重新加载。
- 逻辑过期时先返回缓存的商铺资料，在有界线程池重建。数据库异常继续抛出；Redis连接不可用时普通商铺查询访问MySQL，并记录redis_unavailable指标。
- 新商铺写入在同一个MySQL事务中保存商铺及Outbox行。商铺ID在提交前进入Bloom：回滚仅留下假阳性，不会在提交后被Bloom误判不存在。Redis不可用导致入Bloom失败时写入回滚，不返回假成功。
- Bloom只在完整扫描数据库后启用否定回答。初始化未完成、ready标志或bitset丢失时，查询绕过Bloom。新增发现bitset缺失会清除ready状态；定时任务重新扫描。重建只追加，不删除旧bitset，避免删除与并发创建之间的假阴性。
- 更新商铺与持久化失效事件在同一数据库事务中提交。Relay锁定Outbox行，原子增加Redis版本、删除L2并广播L1失效，再标记事件已送达；失败回滚，记录重试时间和错误并保留事件。重复投递仅再次失效，不能重复修改业务数据。
- 缓存填充使用版本比较：更新事件已增加版本时，旧查询结果不能回填L2或L1。已开始的那一次查询仍可返回它读取的旧快照，下次读取重新加载。
- Redis Pub/Sub负责跨实例L1失效；断线期间丢失通知时，短L1 TTL使实例重新查询L2。Outbox并不把Pub/Sub变为持久订阅协议。
- 启动扫描Bloom并预热销量最高的前100家商铺；指标覆盖L1、L2、Bloom拒绝、数据库加载、失效、重建失败和待投递事件数量。

## 部署

1. 先在与tb_shop相同的MySQL库执行 `src/main/resources/db/migration/V2__shop_cache_outbox.sql`。这是增量建表，不能跳过。没有自动在生产库执行DDL。
2. 用已有 `spring.datasource.*` 和 `spring.redis.*` 指向该环境。Redisson已读取同一套Redis配置，关闭时执行shutdown。
3. 可用 `--spring.profiles.include=cache` 加载 `application-cache.yaml`；不启用该profile时同名属性仍使用等价默认值。此profile只暴露health和prometheus，不修改登录拦截器。
4. 启动后确认日志出现 `Shop Bloom filter ready`；验证合法商铺查询、创建/更新后事件送达、各实例读取新值。
5. 使用已认证请求访问 `/actuator/prometheus`。重点观察 `hmdp_shop_outbox_pending`、`hmdp_shop_outbox_total{result="failed"}`、`hmdp_shop_cache_total` 和 `cache_*{cache="shop_l1"}`。待投递持续增长需要检查Redis连接及Relay日志。

新商铺的受支持写入入口是ShopService.save；外部直接SQL新增不能自动通知应用，应通过服务入口或完成写入后重新执行数据库扫描。不要删除ready标志后自行设置为1来跳过扫描。

## 真实隔离验证

测试实例是临时无挂载容器：`hm-cache-stage2-mysql`（MySQL8.4.13，localhost:16606）和 `hm-cache-stage2-redis`（Redis7.4.2，localhost:16680）。测试只使用 `hmdp_cachetest`，没有操作既有项目数据库或容器。测试账户是临时测试配置，不能作为生产凭据。

```powershell
mvn '-Dtest=ShopCacheDeliveryTest,ShopCacheIntegrationTest,CacheClientLockTest,VoucherAuthenticationTest' '-Dcache.integration=true' test
```

2026-11-30实跑：26项、0失败、0错误、0跳过；其中新增12项真实MySQL/Redis集成和1项迁移交付检查，旧缓存锁8项、券认证5项一起通过。集成测试平时不自动连接外部服务，必须显式启用cache.integration。日志 `E:/refactor-references/hm-cache-stage2-final.log`；机器结果 `cache-stage2-verification.json`。

真实验证覆盖：三层命中、Bloom未就绪/bitset丢失/创建与回滚、Outbox缺表时业务回滚、跨实例Pub/Sub失效、投递失败持久重试/重复投递、1000个并发商铺查询只有一次数据库加载、Redis断开读降级、版本竞态、逻辑过期异步重建、预热/TTL随机化/指标注册。这不是整体秒杀吞吐量或生产容量结论。

版本竞态用例先在未修复代码上复现：第2次读取错误得到original而非new-version；修复后上述全组通过。早期契约红灯尝试被另一并发任务的临时测试编译错误阻断，未把它记成有效行为红灯。

## 运维与边界

- 投递失败保留Outbox记录，按配置默认5秒后重试；没有静默丢弃或把失败标记成功。排障读取id/shop_id/attempts/last_error，修复Redis后Relay继续处理。已送达行保留供审计，需要按实际留存要求归档。
- 缓存线程池队列容量1000，拒绝策略明确抛出；没有使用静默丢弃策略。重建锁等待1秒、租期10秒；这不是数据库查询超时。超过租期或异常时，owner检查避免释放别人持有的锁，缓存版本检查避免更新事件之后的旧填充。
- 本版本按单Redis实例配置，Lua脚本的两个key不支持直接部署到Redis Cluster跨槽；Cluster迁移需要统一hash tag后再验证，未把旧Compose的多副本误称Cluster。
- 回滚应用时保留新建Outbox表，不删除业务数据；老版使用旧cache:shop前缀，回滚前应清除旧版遗留商铺缓存以免重新读到过期内容。切回新版时继续投递未完成事件。不要回滚数据库表到缺失Outbox的状态后仍运行新版写接口。
