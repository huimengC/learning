# Java 17 迁移记录

用户要求：docAI 与 hm-dianping 统一为 Java 17，调整不兼容代码及相关构建/运行资源，验证后提交 learning/main。本要求覆盖原方案的 Java 21 目标；原方案与历史验证记录保留历史含义。

## 实施边界

在用户指定的现有项目目录及 refactor/user-plan-20261129 分支继续执行，基线 docAI=4a2526d、hm-dianping=c904070；不更换业务架构，不改 Python/MCP 协议或 Redis Lua 业务规则。使用 writing-plans/executing-plans 记录执行，完成后做一次整体只读审查。

框架官方要求已核对：Spring Boot 4.0.10 最低 Java 17；Spring Cloud Alibaba 2025.1.x 对应 Boot 4.0.x、Cloud 2025.1.x，最低 JDK 17。因此先保留 Boot 4.0.10、Cloud 2025.1.5、Alibaba 2025.1.0.0，通过真实 JDK 17 编译、测试、运行及依赖字节码检查决定是否需要进一步调整，不为降级 Java 任意降级兼容库。

## 步骤与验证

- [x] 在真实 JDK 17 上执行 clean package（临时 -Djava.version=17），记录改造前失败：docAI 六处 List.getFirst，hm 测试虚拟线程工厂。
- [x] POM Java 目标统一为 17；docAI 六处仅在已确认非空的 List 上使用 get(0)，保留其他类型的 getFirst。
- [x] 秒杀测试改为 Java 17 固定线程池，仍提交 1000 个请求；起跑屏障只等待实际并发工作线程，避免队列任务无法到达屏障而死锁。
- [x] 五个 Java 服务 Dockerfile 切换 eclipse-temurin:17-jre；CI 继续自动读取 POM，更新当前运行说明。
- [x] JDK 17 干净打包、受影响回归、主类及运行依赖字节码检查、必要启动验证。
- [x] 整体审查与发布材料完成；按授权提交 learning/main，远端提交号和子树核对结果见最终交付回复。

## 已读取的实际参考

| 本次文件 | 仓库/实际文件与借鉴点 | 最小适配与未采用部分 |
| --- | --- | --- |
| pom.xml（两项目） | RuoYi@d6708994364bfbb472c96380d6129e24303b3228 的 pom.xml：java.version=17、统一 Maven 编译目标；Spring Boot 官方 system-requirements | 只统一 Java 版本；RuoYi 的 Boot 4.1.2 与业务依赖不复制，保留本项目已兼容组合 |
| document-service/.../storage/DocumentStorageWorkflow.java、DocumentStorageOperations.java、DocumentIndexEvents.java、file/storage/FileStorageWorkflow.java、FileStorageOperationDispatcher.java | RuoYi 同提交 ruoyi-common/src/main/java/com/ruoyi/common/utils/poi/ExcelUtil.java#exportMultiSheet：检查非空后 List.get(0)；OpenJDK 17 List/ArrayList 的 get(int) | 保留每处原有非空/唯一行检查、事务、锁及错误传播；不把 Spring HttpHeaders 或 Deque 的 getFirst 当成 Java 21 API 改掉 |
| hm src/test/java/com/hmdp/order/SeckillOrderIntegrationTest.java | RuoYi 同提交 ruoyi-common/src/main/java/com/ruoyi/common/config/thread/ThreadPoolConfig.java：有限线程与任务队列；现有 ShopCacheIntegrationTest#oneThousandConcurrentLocalMissesHaveOneDatabaseLoad 的 Executors.newFixedThreadPool/关闭方式；JDK 17 Executors | 测试使用 32 个平台线程处理 1000 请求，保留库存/订单断言；不创建 1000 个本机线程，不保留依赖虚拟线程的 1000 方屏障 |
| 五个 Java Dockerfile | yudao-cloud@ac93202099e5fb2ddcd95413f4146506dedf34d7 的 yudao-gateway/Dockerfile：Temurin JRE、复制实际 Jar、原 Java 命令 | 按本项目目标改为 17-jre；不照搬上游 8-jre、端口、堆大小或业务目录 |
| README、DEPLOY.md、INSTALLATION_AND_USAGE.md（docAI），docs/deployment 当前说明，docs/refactoring/running.md、progress.md、java21-boot4-reference-map.md、本记录 | 实际 POM、Dockerfile、官方兼容要求和本次验证日志 | 当前指令更新 Java 17；不重写用户原方案及历史测试结论 |

官方来源：[Boot 4.0 要求](https://docs.spring.io/spring-boot/4.0/system-requirements.html)、[Alibaba 2025.1.x README](https://github.com/alibaba/spring-cloud-alibaba/blob/2025.1.x/README-zh.md)、[JDK 17 Executors](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/util/concurrent/Executors.html)、[OpenJDK 17 List 源码](https://github.com/openjdk/jdk17u/blob/master/src/java.base/share/classes/java/util/List.java)。

## 结果

| 项目 | 当前取值与处理 |
| --- | --- |
| Java 编译/API 目标 | 两个根 POM 均为 17，子模块继承；docAI release 使用 java.version，hm 继承 Boot 的 maven.compiler.release |
| Spring Boot / Cloud / Alibaba | 4.0.10 / 2025.1.5 / 2025.1.0.0，官方要求与真实 JDK 17 验证均通过，保留现有兼容版本 |
| Java 运行镜像 | 五个 Java Dockerfile 均为 eclipse-temurin:17-jre，实测 Temurin 17.0.21.1 |
| CI | 原 setup-java 从 POM 提取版本，随之选择 Temurin 17；不另设硬编码重复版本 |
| Python Agent / MCP | 保留 Core 1.2.0、MCP 2.3.0，业务接口与工具权限没有因 Java 调整而改变 |

验证结果（本机证据 E:/refactor-evidence）：
- JDK 17.0.3.1 / Maven 3.9.11：两个项目无临时 Java 属性覆盖的 `mvn -B -DskipTests clean package` 均通过；测试源也在 JDK 17 编译。
- docAI 聚焦回归 64 项通过、hm 28 项通过，均无失败或跳过；使用专属 MySQL 8.4、Redis 7.4、MinIO、RabbitMQ。包含文件/文档持久工作流、索引事件、JWT/网关认证及秒杀 1000 请求/32 工作线程。
- 实际打包的 360 个不同运行依赖 JAR，连同应用/启动器，共扫描 97,261 个类条目；其中 5,260 个为 Java 17 可用的多版本条目，未发现 major > 61；74 个 Java 17 不会选择的版本条目不用于结论。
- docAI 四个服务与 hm 的五个 Java 17 镜像全部构建成功，并各自执行 java -version 验证。
- 使用镜像原默认 CMD 实际启动 hm 与 docAI Gateway：hm `/shop/1` 为 HTTP 200/success，网关 `/api/v1/agent/runs` 未授权请求为 HTTP 401。hm 秒杀消费者仅在启动检查中关闭，其真实预占/落单逻辑由上述集成测试验证；网关使用测试公钥并关闭外部 Nacos 注册。
- 启动检查的数据库为专属 hmdp_java17_smoke；旧 MySQL 5.6 种子 SQL 的零日期仅在导入连接中采用兼容 sql_mode，未修改业务 SQL 或数据库全局配置。未使用用户业务数据。

本轮不是完整生产全链路验收；没有在线模型、生产迁移或新架构改造。Python/前端源码没有变化，因此未重复上一轮完整 Python/浏览器检查。

## 最终审查与修正

一次独立只读审查未发现 Java API、编译目标、线程屏障或镜像阻断项。已修正两个 running.md 的当前版本，修正 hm 运维说明为 1000 个请求/最多 32 个并发工作线程，并将参考方法精确标为 exportMultiSheet（用户明确要求精确参考来源，故按交付约束修正）。未留下不判断项或延期问题。


`docs/runbooks/seckill-recovery.md` 参考已执行的 SeckillOrderIntegrationTest，同步真实请求总量和并发上限；不将有界并发测试描述为 1000 个同时运行的线程。
