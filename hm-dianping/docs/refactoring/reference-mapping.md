# hm-dianping：本轮实际审计、实现与参考映射

日期：2026-11-29（Asia/Shanghai）。工作目录：`E:\myfile\hm-dianping`。
基线提交：`a129c68147419d7d64f0c18fec7e9f021e07026f`，本地分支由主线程创建；本子任务不提交、不推送。
本记录描述已检查/已实现的事实，不新增总体方案或替代用户的实施阶段。

## 1. 参考源码版本

| 代号 | 仓库 | 已读取的固定版本 |
| --- | --- | --- |
| R | https://github.com/yangzongzhuan/RuoYi | `d6708994364bfbb472c96380d6129e24303b3228` |
| RV | https://github.com/yangzongzhuan/RuoYi-Vue | `c61d958abbe5b7fc125fbfd60dfdd6b85c36cb94` |
| Y | https://github.com/YunaiV/yudao-cloud | `ac93202099e5fb2ddcd95413f4146506dedf34d7` |
| SI | https://github.com/spring-projects/spring-integration | `9ad669d3d96778ac5517b82cf3e49bc98c97f0bc` |

RV 是若依前后端分离的实际 Spring Security 实现。R 的对应文件是 Shiro，实现不相同，未把它写成 Spring Security 代码来源。SI 是用户允许补充优质开源来源后读取的 Spring 官方源码，用于补充显式 token 锁和有时限的轮询实现；没有增加 Spring Integration 依赖。

## 2. 现有业务调用与假设

以下路径均相对 hm-dianping 根目录。只检查活动代码，不把多段注释掉的旧版秒杀实现算作当前事务保证。

| 范围 | 已核对的实际调用和状态 | 尚未建立的前提 |
| --- | --- | --- |
| 登录 | `config/MvcConfig.java` 先运行 RefreshTokenInterceptor(order=0)，再运行 LoginInterceptor(order=1)；`utils/RefreshTokenInterceptor.java:28-44` 从 authorization 读取 Redis 登录 token，查询 HASH，将 UserDTO 放入 UserHolder 并刷新 TTL；`LoginInterceptor.java:13-20` 检查 UserHolder，未登录返回 HTTP 401。 | 当前登录前提由 Redis Hash 内容建立；本轮测试没有执行实际 Redis token 查找。 |
| 券接口 | `controller/VoucherController.java` 的 GET `/voucher/list/{shopId}` 查询列表，POST `/voucher` 调用 save，POST `/voucher/seckill` 调用 addSeckillVoucher。原 MvcConfig 白名单覆盖 `/voucher/**`。 | 原配置对券 POST 的登录要求：nothing found。本轮仅补登录门禁；券管理角色/资源授权尚未实现。 |
| 商铺 | `controller/ShopController.java` 的 GET `/{id}` -> `service/impl/ShopServiceImpl.java:44-46` -> CacheClient.queryWithPassThrough -> Redis -> MyBatis getById；不是当前就运行互斥/逻辑过期。ShopServiceImpl.update 有事务注解，更新数据库后直接 DEL Redis，操作发生在提交前。 | Caffeine L1、商铺布隆过滤器、持久化 Outbox、跨实例本地缓存失效：nothing found。 |
| 缓存 | `utils/CacheClient.java` 原 queryWithMutex 在递归重试返回后仍执行 finally DEL；原锁值固定 `1`。逻辑过期持锁后投递静态固定线程池任务，线程池队列无界。`SimpleRedisLock.java` 和 `resources/unlock.lua` 已有线程标识比较删除，但原 CacheClient 没有使用。 | 原 CacheClient 的持锁者身份检查和关闭线程池：nothing found。`unlock.lua` 原文件在本地存在，本轮复用且不修改。 |
| 秒杀入口 | `controller/VoucherOrderController.java` POST `/voucher-order/seckill/{id}` -> `VoucherOrderServiceImpl.java:191-207` -> 当前 UserHolder 身份、RedisIdWorker ID、执行 seckill.lua。 | 新的活动时间/请求幂等参数没有在该入口实现。 |
| Lua | 本地 `src/main/resources/seckill.lua:17-31` 实际存在；在单次 Lua 中检查库存、检查用户 SET、减库存、SADD 用户、XADD `stream.orders`。 | 不应继续采用上传仓库文本中“本地缺少 Lua”的结论。脚本未检查活动时间；现有脚本假设库存 key 存在。 |
| 消费 | `VoucherOrderServiceImpl.java:75-92,104-121` 从 `stream.orders` 读，却 ACK `s1`；固定 g1/c1；`init:64-65` 启动单线程；`createVoucherOrder:147-187` 获 Redisson 用户锁、查重、条件扣库存、保存订单。 | 活动方法没有事务注解；未获锁/库存不足也正常返回，调用者仍 ACK；消费者组初始化/有界重试/DLQ/库存补偿/对账：nothing found。 |
| 数据库 | `resources/db/hmdp.sql:247-258` 的 tb_voucher_order 只有 ID 主键。 | `(user_id,voucher_id)` 唯一键及 idempotency_key：nothing found。 |

本轮未修改商铺读写、Lua、秒杀消费者、订单或数据库结构。

## 3. 每个新增/修改代码文件的参考映射

### 3.1 `src/main/java/com/hmdp/config/MvcConfig.java`（修改）

- 参考 RV：`ruoyi-framework/src/main/java/com/ruoyi/framework/config/SecurityConfig.java`，类 `SecurityConfig`，方法 `filterChain`。已读其精确登录/注册/验证码公开路径、GET 静态资源白名单及 `anyRequest().authenticated()`。
- 参考 R（原则交叉核对）：`ruoyi-framework/src/main/java/com/ruoyi/framework/config/ShiroConfig.java:284-320`，`shiroFilterFactoryBean`；显式匿名路径后以 `/**` 认证规则收束。
- 借鉴：把公开范围限定到现有公开接口，其他接口进入已有认证链。
- 必要适配：本项目使用 MVC 拦截器及 Redis token，不换成 Shiro/JWT/Spring Security。只将 `/voucher/**` 改为 `/voucher/list/*`；现有券列表不要求登录，两个 POST 回到 LoginInterceptor。
- 配置/异常/接口：沿用 MvcConfig.excludePathPatterns、原 LoginInterceptor HTTP 401，保留三个券接口的请求与 Result 响应。
- 未采用：若依用户/角色/菜单体系、Shiro、JWT 过滤器、全部管理后台；这些不属于本次最小修复，也不能直接套入 Redis token 登录。

### 3.2 `src/test/java/com/hmdp/config/VoucherAuthenticationTest.java`（新增）

- 参考 Y：`yudao-framework/yudao-spring-boot-starter-web/src/test/java/cn/iocoder/yudao/framework/web/core/handler/GlobalExceptionContentTypeResolverTest.java`，`setUp`/`tearDown`：AnnotationConfigWebApplicationContext、MockServletContext、注册测试配置、webAppContextSetup、关闭上下文。
- 参考 Y：`yudao-framework/yudao-spring-boot-starter-websocket/src/test/java/cn/iocoder/yudao/framework/sse/core/controller/SseControllerTest.java`，`testConnect_notLogin`、登录 helper 和 teardown：模拟服务端身份，验证 401，清理身份。
- 借鉴：通过真实 MVC 配置验证请求认证；身份使用服务端上下文；测试资源以生命周期清理。
- 必要适配：注册实际 MvcConfig、VoucherController；Redis 与 IVoucherService 使用 Mockito，避免需要数据库/Redis；SecurityContextHolder 替换为现有 UserHolder。成功响应断言使用本项目 `$.success`。
- 配置/异常/接口：JUnit 5 BeforeEach/AfterEach；匿名 POST 普通券和秒杀券断言401且服务无调用；公开列表和两项已登录写入断言200。
- 未采用：SSE、租户、Spring Security 过滤器、实际持久层；测试目标是拦截器路由配置。本轮通过 UserHolder 放入已登录身份，未声称覆盖 Redis 登录本身。

### 3.3 `src/main/java/com/hmdp/utils/CacheClient.java`（修改）

- 参考 Y：`yudao-module-im/yudao-module-im-server/src/main/java/cn/iocoder/yudao/module/im/dal/redis/rtc/ImRtcCallLockRedisDAO.java`，`doLock`：有时限的尝试、成功获得后才进入 try/finally、释放前检查所有权。
- 参考 SI：`spring-integration-redis/src/main/java/org/springframework/integration/redis/util/RedisLockRegistry.java`，UUID `clientId`、`RedisSpinLock.tryRedisLockInner`、`RedisSpinLock.UNLINK_UNLOCK_SCRIPT`、`executeUnlinkUnlockRedisScript`：唯一持有者标识、GET比较后原子删除、带截止时间的循环等待。
- 参考 RV：`ruoyi-framework/src/main/java/com/ruoyi/framework/config/ThreadPoolConfig.java` 的 `threadPoolTaskExecutor`：队列容量1000、显式最大线程数、CallerRunsPolicy；`ruoyi-framework/src/main/java/com/ruoyi/framework/manager/ShutdownManager.java` 的 PreDestroy 关闭时机；`ruoyi-common/src/main/java/com/ruoyi/common/utils/Threads.java#shutdownAndAwaitTermination` 的 shutdown/awaitTermination/shutdownNow 及中断恢复顺序。
- 借鉴：锁所有权贯穿单次重建；只有获得锁的代码才释放；等待有限、不递归；重建任务队列有界；Spring Bean 退出时关闭池。
- 必要适配：保持 StringRedisTemplate 构造器、泛型查询方法和缓存 JSON 格式；本项目逻辑重建跨线程执行，因此使用每次获取的 UUID token（而非线程锁所有者）传入任务；原项目 `unlock.lua` 已实现 GET 比较后 DEL，直接复用；继续用原 `LOCK_SHOP_TTL=10s` 同时作为锁租期/最长等待，轮询间隔沿用50ms；原固定10线程改为实例池、队列1000、CallerRunsPolicy。
- 配置方式：本轮没有新增配置文件，沿用 RedisConstants.LOCK_SHOP_TTL 和资源 unlock.lua。线程池数量10沿用旧实现，容量1000取自 RV；没有引入新依赖。
- 异常方式：未获锁且等待超时抛 IllegalStateException，不假装数据库无记录；InterruptedException 恢复线程中断位后抛出；数据库异常继续抛出且 finally 原子释放；异步重建异常记录 key 和异常并重新抛出；关闭池被中断时 shutdownNow 并恢复中断位。
- 未采用：Y 的整个 Redisson 通话 DAO/业务错误码；SI 的可重入锁、本地锁注册表、Pub/Sub、Redis新版本CAS/CAD探测/回退和续约；RV 的后台通用线程池及120秒关闭等待。这里只适配现有缓存重建锁，不迁移业务，也不添加无依据兼容层。
- 剩余实际边界：复用 CallerRunsPolicy，队列满时调用线程执行重建；与线程池关闭并发的提交可能按 CallerRunsPolicy 丢弃任务，此时已经获得的重建锁保留到原10秒TTL，本轮仅记录、不另扩展策略。锁租期不是数据库调用超时；重建超过租期时，原子比较删除保证不删新 owner，但不保证不会出现并发重建/后写覆盖，尚无慢查询集成验收。

### 3.4 `src/test/java/com/hmdp/utils/CacheClientLockTest.java`（新增）

- 参考 Y：`yudao-framework/yudao-spring-boot-starter-mq/src/test/java/cn/iocoder/yudao/framework/mq/redis/core/job/RedisPendingMessageResendJobTest.java`，`setUp`、`testMessageResend_success`、`testMessageResend_redisException`：Mockito Redis/锁 fixture，业务失败后检查无ACK/锁释放，verify/never及真实任务调用。
- 参考 SI/RV：同3.3中的实际锁所有者协议、有时限等待及有界线程池/关闭方法，作为8项回归所验证的行为来源。
- 借鉴与适配：RedisTemplate/StreamOperations 替换为 StringRedisTemplate/ValueOperations；ConcurrentHashMap 模拟 Redis 原子 setIfAbsent 与比较删除；CountDownLatch 协调异步重建而不是凭固定 sleep 推测完成；JUnit 5 测试清理中断位并调用实际 PreDestroy 方法。
- 8项用例逐一映射：
  1. `failedAcquisitionNeverReleasesAnotherOwner`：Y 的获得成功后才释放 + SI owner检查；被别的owner持有时，中断等待，不应删除其锁。
  2. `interruptedWaitPreservesInterruptFlag`：RV Threads 的中断恢复，等待被中断后保留线程中断位。
  3. `expiredLockDoesNotDeleteNewOwner`：SI GET比较删除；在数据库回调内模拟租期到期后被另一个owner获取。
  4. `eachAcquisitionUsesANewToken`：SI UUID身份模式按当前单次重建适配；两次锁获取token不同。
  5. `databaseFailureReleasesTheOwnedLock`：Y finally释放模式与 SI 原子owner释放；验证异常原样传递且锁释放。
  6. `contentionRechecksCacheWithoutDeletingTheHoldersLock`：SI 循环尝试按缓存链路适配；竞争期间另一请求已填缓存，直接命中且不动对方锁。
  7. `logicalExpiryRebuildUsesAtomicOwnerRelease`：SI owner检查按本项目跨线程重建适配；返回过期数据、运行回调，完成后以相同token原子释放。
  8. `rebuildQueueIsBoundedAndHasAShutdownHook`：RV ThreadPoolConfig/ShutdownManager；检查队列有界及实际关闭钩子。
- 未采用：MQ实例/Redis集群和实际 Lua 解释器。测试验证 CacheClient 的操作顺序、参数和状态，不是实Redis压力测试；未声称完成10秒等待上限的计时测量，也未执行1000并发。

## 4. 红绿验证证据

均在 `E:\myfile\hm-dianping`，JDK17/Maven3.9.11执行。未运行会连接现有业务库的全量测试。

| 命令 | 实际结果 | 日志 |
| --- | --- | --- |
| `mvn -Dtest=VoucherAuthenticationTest test`（修改MvcConfig前） | 5测，2失败、0错误；两项匿名POST实际200、期望401 | `E:\refactor-references\hm-voucher-red.log` |
| 同命令（修改后） | 5测全通过，BUILD SUCCESS | `E:\refactor-references\hm-voucher-green.log` |
| `mvn -Dtest=CacheClientLockTest test`（修改CacheClient前） | 8测，8失败、0错误；所有权删除、中断位、固定token和无界队列等断言均失败 | `E:\refactor-references\hm-cache-red.log` |
| `mvn '-Dtest=CacheClientLockTest,VoucherAuthenticationTest' test`（修改后） | 13测、0失败、0错误、0跳过，BUILD SUCCESS，8.862s | `E:\refactor-references\hm-cache-green.log` |

PowerShell 命令中的 `-Dtest` 多类逗号参数需要引号。首次未加引号是PowerShell解析错误，未启动Maven；以上最后一行为正确引用后的实际结果。

## 5. 已读但尚未适配的直接参考

Y 的以下文件已实际读取，可以作为后续对应局部功能来源；不表示已经实现或可照搬全部代码。

- `yudao-framework/yudao-spring-boot-starter-redis/src/main/java/cn/iocoder/yudao/framework/redis/config/YudaoCacheAutoConfiguration.java#redisCacheManager`：Redis JSON序列化、SCAN批次、`setTransactionAware(true)` 延迟至afterCommit；不等于持久Outbox。
- `yudao-framework/yudao-common/src/main/java/cn/iocoder/yudao/framework/common/util/cache/CacheUtils.java`：Guava LoadingCache 的maximumSize、refreshAfterWrite及异步加载。不是Caffeine商铺L1+RedisL2。
- `yudao-framework/yudao-spring-boot-starter-mybatis/src/main/java/cn/iocoder/yudao/framework/mybatis/config/YudaoMybatisAutoConfiguration.java`：Caffeine用于JSqlParser缓存，不是业务实体缓存。
- `yudao-framework/yudao-spring-boot-starter-mq/src/main/java/cn/iocoder/yudao/framework/mq/redis/config/YudaoRedisMQConsumerAutoConfiguration.java`：consumer group、动态consumer name、手动ACK、容器start/stop。其createGroup的空catch不符合用户约束，不能照搬。
- 同模块 `core/stream/AbstractRedisStreamMessageListener.java#onMessage`：业务处理成功后ACK原Stream，finally执行拦截器清理。
- 同模块 `core/job/RedisPendingMessageResendJob.java#messageResend/#execute`：定时锁、每consumer有界批次pending扫描、超时重投、ACK原记录；不是订单库存补偿状态机，也没有完整DLQ重试上限。
- `yudao-module-mall/yudao-module-trade-server/src/main/java/cn/iocoder/yudao/module/trade/service/order/TradeOrderUpdateServiceImpl.java#createOrder`：服务方法事务边界、业务handler、订单与明细持久化；并非当前hm单次秒杀的可直接完整替代实现。已有复杂trade handler和防御性断言不直接引入。
- `yudao-module-hrm/yudao-module-hrm-server/src/main/java/cn/iocoder/yudao/module/hrm/dal/redis/insurance/HrmInsuranceMonthRecordLockRedisDAO.java#lock`：事务完成后释放Redisson锁与中断处理；与当前CacheClient跨线程显式token模式不相同，未混用。

## 6. 尚未实施与来源缺口

- 布隆过滤器：本子任务在R/RV/Y的Java/Lua/XML中检索 `bloom|布隆` 无直接实现命中。尚未阅读/采用Redisson官方Bloom测试，因此未编造具体参考路径；没有新增布隆代码。商铺新增在 ShopController.saveShop 直接调用shopService.save，当前没有布隆同步更新；初始化、增加记录和切换一致性的实现及测试均未落地。
- Outbox：R/RV/Y检索 `outbox|发件箱` 无直接实现命中。事务感知缓存和afterCommit不提供持久化投递保证，未冒充Outbox交付。
- 完整Caffeine L1+Redis L2、Outbox本地失效、多实例缓存一致性、秒杀DLQ、失败库存补偿、库存对账尚未实施。已发现局部Stream和事务参考，仍需读对应完整实现及真实隔离环境测试。
- 本子任务未检索Dify/Dify Plugins的Python Agent实现；Python Agent目录、接口、安全、工作流及工具迁移均未实施。不能把Java修复称作两套Agent已交付。
- Java21/Boot4升级不在本次源码改动中；没有更改POM。CI、部署文档和总体阶段状态由主线程统一处理。
- 券管理角色授权、实际Redis认证、真实DB事务回归、Lua原子性、1000并发与跨进程故障恢复未验证。本轮13项是明确局部回归结果。
