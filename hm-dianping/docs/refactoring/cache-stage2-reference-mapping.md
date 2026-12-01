# 缓存阶段逐文件参考映射

本表记录实际阅读后适配的代码；不把其他项目整套平台引入，也不替代用户方案。

## 固定参考

- **Y**：`YunaiV/yudao-cloud`，commit `ac93202099e5fb2ddcd95413f4146506dedf34d7`。
  - Y-CACHE：`yudao-framework/yudao-spring-boot-starter-redis/src/main/java/cn/iocoder/yudao/framework/redis/config/YudaoCacheAutoConfiguration.java`：属性化TTL、JSON缓存、事务感知。
  - Y-MQ：`yudao-framework/yudao-spring-boot-starter-mq/src/main/java/cn/iocoder/yudao/framework/mq/redis/config/YudaoRedisMQConsumerAutoConfiguration.java#redisMessageListenerContainer`、`core/RedisMQTemplate.java#send`、`core/pubsub/AbstractRedisChannelMessageListener.java#onMessage`：注册ChannelTopic、convertAndSend、按消息执行回调。
  - Y-LOCK：`yudao-module-im/yudao-module-im-server/src/main/java/cn/iocoder/yudao/module/im/dal/redis/rtc/ImRtcCallLockRedisDAO.java#doLock`：有限等待/租期、取得后finally检查owner释放。
  - Y-ORDER：`yudao-module-mall/yudao-module-trade-server/src/main/java/cn/iocoder/yudao/module/trade/service/order/TradeOrderUpdateServiceImpl.java#createOrder`：业务数据同事务写入。
  - Y-TEST：`yudao-framework/yudao-spring-boot-starter-mq/src/test/java/cn/iocoder/yudao/framework/mq/redis/core/job/RedisPendingMessageResendJobTest.java`：成功/失败/重复处理与状态验证；Web模块`GlobalExceptionContentTypeResolverTest#setUp`的真实Spring上下文测试。
  - Y-CONFIG：`yudao-module-system/yudao-module-system-server/src/main/resources/application-local.yaml`的management.endpoints.web.exposure；`yudao-framework/yudao-spring-boot-starter-redis/.../config/YudaoRedisAutoConfiguration.java`的共享RedisConnectionFactory/序列化。
- **RV**：`yangzongzhuan/RuoYi-Vue`，commit `c61d958abbe5b7fc125fbfd60dfdd6b85c36cb94`，`ruoyi-framework/src/main/java/com/ruoyi/framework/config/ThreadPoolConfig.java#threadPoolTaskExecutor`：有限线程数和队列；`ruoyi-common/.../utils/Threads.java#shutdownAndAwaitTermination`生命周期。
- **C**：`ben-manes/caffeine` tag `v2.9.3`，`caffeine/src/main/java/com/github/benmanes/caffeine/cache/Caffeine.java`（newBuilder/maximumSize/expireAfterWrite/recordStats/build）与 `caffeine/src/test/java/com/github/benmanes/caffeine/cache/CacheTest.java`（getIfPresent/get/invalidate）。Caffeine.java本地SHA256 `236663A5D7DF3FBD4D4A379EA80342C164A6BE86DE6C8E0E62D276E8069B9E50`。
- **R-BLOOM**：`redisson/redisson` master，`redisson/src/main/java/org/redisson/RedissonBloomFilter.java`（tryInit/add/contains/isExists）、`redisson/src/test/java/org/redisson/RedissonBloomFilterTest.java`（testInit/test/testNotInitializedOnAdd）。2026-11-30取源码，原样保存 `E:/refactor-references/redisson/`；文件SHA256分别 `DEAFDD784E1CD7623727889E1699D4DB26A5526FCF843EBBF799832331C1F8E0`、`F5AE695CBC0738DE04AF554DDD4E97FF9864B0D752B4618C153F644415FF2540`。使用项目现有Redisson3.13.6单元素API，没有照搬新版批量API。
- **O**：`gruelbox/transaction-outbox` master，`transactionoutbox-core/src/main/java/com/gruelbox/transactionoutbox/DefaultPersistor.java#save/#lock/#selectBatch/#update`、`TransactionOutboxImpl.java#processNowInternal/#updateAttemptCount`。2026-11-30通过raw.githubusercontent.com读取；本地SHA256分别 `209ED89D6B9A51EE4DCB116094626005882C6542C6B11059C9EAECA434CDF1A2`、`856E68FBF3767846E9100FFC3889CDD9C1FC60E6DF4BF9AFCB53D853B3DE777A`。Git克隆失败，不虚构commit SHA；完整已读文件在 `E:/refactor-references/transaction-outbox/` 可复核。
- **M**：`micrometer-metrics/micrometer` tag `v1.5.14`，`micrometer-core/src/main/java/io/micrometer/core/instrument/binder/cache/CaffeineCacheMetrics.java#monitor`：recordStats前提、bindTo与cache指标。没有手写缓存统计替代库。
- **SI**：`spring-projects/spring-integration` commit `9ad669d3d96778ac5517b82cf3e49bc98c97f0bc`，`spring-integration-redis/.../util/RedisLockRegistry.java`，RedisSpinLock/RENEW_SCRIPT的Lua比较后变更模式；适配到商铺缓存版本比较填充。原始unlock.lua未改。

## 每文件适配

| 项目文件 | 参考模块/函数与借鉴 | 本项目必要适配、配置/异常/接口 | 未采用及原因 |
| --- | --- | --- | --- |
| `pom.xml` | C 2.9.3、M binder；已有docAI的JJWT依赖组合（Agent负责人请求统一加入） | 加Caffeine、actuator、Prometheus；按另一任务要求加jjwt-api/impl/jackson0.11.5和BOM管理security-core；未升级Boot/JDK | 不加整个Spring Security starter，不改变MVC登录实现；不引入完整Outbox库的动态方法序列化框架 |
| `config/RedissonConfig.java` | Y-CONFIG共享Redis配置、R-BLOOM客户端 | 从已有spring.redis host/port/database/password/ssl建立单实例客户端，Bean销毁shutdown；集成直接调用此生产配置验证 | 不保留硬编码主机/密码；不伪造Cluster |
| `infrastructure/cache/ShopCacheProperties.java` | Y-CACHE属性、C builder、R-BLOOM tryInit参数 | ConfigurationProperties暴露TTL/大小/Bloom容量/预热和Outbox批次重试；库本身拒绝非法builder参数 | 不增加多租户/动态配置管理 |
| `infrastructure/cache/ShopCacheConfiguration.java` | Y-MQ监听器容器、RV有限线程池 | 为商铺频道注册真实RedisMessageListenerContainer，池4核心/10上限/队列1000、生命周期等待10秒；拒绝策略改Abort，避免shutdown静默丢重建任务 | 不使用RV CallerRunsPolicy的静默shutdown行为，不引入通用消息拦截器抽象 |
| `infrastructure/cache/ShopBloomFilter.java` | R-BLOOM tryInit/add/contains；Y实际Jdbc分页访问风格 | 分批扫描商铺ID，只追加重建；ready+bitset存在才允许拒绝；新建在DB提交前add，失败抛出让事务回滚；丢bitset清ready后再添加 | 不将Bloom当最终数据源；不复制新版批量API/删除重建；不在未扫描完成时否定查询 |
| `infrastructure/cache/ShopCache.java` | C single-key get/TTL/容量；Y-LOCK；原项目RedisData逻辑过期；Y-MQ；SI Lua比较；M监控 | 保持Shop查询结果和DTO；新增独立v2数据key、v1版本/频道；锁内复查/DB加载/版本CAS填充，L1保存可缓存标志防竞态重填；逻辑过期有界异步重建、空值缓存、TTL随机；只对Redis连接失败走DB，DB异常继续传出 | 不复制整个框架/旧静态线程池；不把无缓存当店铺不存在；不吞业务DB异常 |
| `infrastructure/cache/ShopCacheOutbox.java` | O save/lock/selectBatch/update的持久事件与重试字段 | JdbcTemplate同DataSource，recordChange强制MANDATORY事务；保存shop_id/schema_version，行锁、送达时间、失败次数/错误/下次时间 | 不复制通用远程方法参数序列化与代理调度；商铺失效只有明确事件载荷 |
| `infrastructure/cache/ShopCacheOutboxDispatcher.java` | O processNowInternal/updateAttemptCount；Y-MQ发送 | TransactionTemplate锁事件、调用Redis原子失效、标记送达；失败事务回滚后持久重试并error日志/指标；默认250ms、批100行 | 不吞失败/不提前标记成功；重复失效幂等，不引入Seata |
| `infrastructure/cache/ShopCacheWarmup.java` | R-BLOOM初始化、C loading、原项目shop销量字段 | ApplicationRunner完整Bloom扫描并按销量预热配置数量，定时补丢失filter；失败抛出/由调度器记录 | 不新增管理UI/任意脚本加载 |
| `service/impl/ShopServiceImpl.java` | Y-ORDER事务边界，O同事务持久事件，R-BLOOM add | save覆写使用原MyBatis服务，入Bloom后记Outbox；update失败返回原Result失败，成功与Outbox原子提交；查询委托ShopCache | 不重写地理位置/分页业务，不把商铺搬到新微服务 |
| `controller/ShopController.java` | Y业务服务明确成功/失败响应；原Result契约 | 创建保存失败返回Result.fail，不能假成功；路由和合法成功响应保持 | 不增加新协议和控制器架构 |
| `resources/db/migration/V2__shop_cache_outbox.sql` | O DefaultPersistor持久字段/处理状态 | 增量InnoDB表与pending索引，独立schema_version；需显式执行，不覆盖原表 | 不在应用启动无授权改现有数据库结构 |
| `resources/application-cache.yaml` | Y-CONFIG management配置、各库实际参数 | 仅cache profile可覆写默认属性，公开端点配置限health/prometheus；仍经过既有认证 | 不照搬Y全部端点公开或云环境配置 |
| `test/.../ShopCacheDeliveryTest.java` | 用户阶段验收的迁移交付检查、Y-TEST JUnit断言 | 校验迁移资源确实打包；单项证据不等于行为验收 | 不将文件存在检查代替集成测试 |
| `test/.../ShopCacheIntegrationTest.java` | Y-TEST实际Spring上下文/状态断言；R-BLOOM实际Redis操作；O重试/锁处理行为；C cache行为 | 明确可选系统属性，独立MySQL/Redis；12项包含新建/回滚、失效/重试、版本竞态、真实生产Redisson配置、1000请求/预热/指标。Redis断开用注入失败模拟，DB仍真实运行 | 不连现有业务数据库，不虚构生产压测/多机网络分区结果 |

## 异常与适配界限

同库事务为强约束，Redis失效采用至少一次投递；不是跨Redis/MySQL的分布式原子事务。Relay重复操作仅使缓存版本再增加，不改变业务记录。Pub/Sub丢通知由短L1 TTL收敛。业务更新已提交而Relay故障时，事件持续保留并由pending指标暴露；这些实际语义没有写成“任何时刻强一致”。版本竞态测试先红后绿，证据详见运行记录。
