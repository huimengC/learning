# Java 21 / Boot 4 迁移参考映射

> 本页记录此前 Java 21 迁移历史。当前基线已调整为 Java 17，见 [最新迁移记录](java17-migration-20261202.md)。

实际采用 Java 21、Spring Boot 4.0.10。hm-dianping 的 MyBatis-Plus 为 3.5.18。版本来自实际 Maven Central 元数据与构建结果，不直接采用方案中未验证的新版本。

## 实际源文件

- R1：OpenRewrite/rewrite-spring `src/main/resources/META-INF/rewrite/spring-boot-40.yml`，`org.openrewrite.java.spring.boot4.UpgradeSpringBoot_4_0`；连同其 Boot 3.x、Jakarta、Spring 7、Jackson 3 子 recipes。实际执行插件 6.46.1、recipe artifact rewrite-spring 6.37.1。已先 dry run 再审查补丁，不能靠 recipe 代替测试。参考快照/补丁在 E:/refactor-references/upgrade-hm/。未采用额外模块拆分或业务重写。
- R2：baomidou/mybatis-plus 3.5.18 源码 JAR，`com/baomidou/mybatisplus/spring/service/IService.java`、`spring/service/impl/ServiceImpl.java`；对应 Boot 4 starter 的实际 POM。分页解析器现在是独立 `mybatis-plus-jsqlparser`。删除旧 `mybatis-spring` 强制版本与排除，使用官方 starter 装配。未引入新的 ORM/领域框架。
- R3：Spring Boot v4.0.10 `module/spring-boot-data-redis/src/main/java/org/springframework/boot/data/redis/autoconfigure/DataRedisProperties.java`。使用实际属性名与 SSL 方法；hm 保留现有 Redisson 客户端，不在这里引入集群模式。配置外部化沿用 RuoYi/yudao 的环境配置方式。
- R4：Spring AMQP v4.0.7 `spring-amqp/src/main/java/org/springframework/amqp/support/converter/JacksonJsonMessageConverter.java`；Spring Data Redis 4.0.9 `src/main/java/org/springframework/data/redis/serializer/JacksonJsonRedisSerializer.java`。采用实际构造器与 JSON 消息模式，不保留已不可访问的 permissive subtype validator，不用吞异常掩盖序列化失败。
- R5：Spring Framework v7.0.11 `spring-web/src/main/java/org/springframework/http/HttpHeaders.java#containsHeader`；yudao-cloud `yudao-gateway/src/main/resources/application.yaml` 路由配置与已有 Gateway 测试模式。保留现有资源鉴权和独立的文档 WebSocket，不恢复已删除全局任务广播。
- docAI Alibaba 组合依据 [官方版本说明](https://sca.aliyun.com/docs/2025.x/overview/version-explain/)，Boot 4 / Cloud 2025.1 支持范围；不使用不匹配的旧 Alibaba starter 覆盖 BOM。

## 逐文件记录

下列是本轮修改文件的迁移部分；安全/缓存/秒杀/文件业务/Python 适配的更细来源分别位于对应参考映射。删除的 Java Agent 文件见 legacy-agent-retirement.md（docAI），不在新代码清单中。

| 文件 | 实际参考 | 适配点/未采用 |
| --- | --- | --- |
| `pom.xml` | R1、R2 | Java 21、Boot 4.0.10 与对应 starter/BOM；移除旧版强制依赖，使用已验证版本。 |
| `src/main/java/com/hmdp/agent/AgentBusinessController.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/agent/AgentInternalInterceptor.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/config/MvcConfig.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/config/RedissonConfig.java` | R1、R3 | 使用 DataRedisProperties、getSsl().isEnabled；未配置密码时不发送空 AUTH；保留原 Redisson 单节点配置。 |
| `src/main/java/com/hmdp/controller/BlogController.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/controller/FollowController.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/controller/ShopController.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/controller/ShopTypeController.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/controller/UserController.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/controller/VoucherController.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/controller/VoucherOrderController.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/entity/Blog.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/entity/BlogComments.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/entity/Follow.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/entity/SeckillVoucher.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/entity/Shop.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/entity/ShopType.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/entity/User.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/entity/UserInfo.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/entity/Voucher.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/entity/VoucherOrder.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/order/SeckillOrderWorker.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/service/IBlogCommentsService.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |
| `src/main/java/com/hmdp/service/IBlogService.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |
| `src/main/java/com/hmdp/service/IFollowService.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |
| `src/main/java/com/hmdp/service/ISeckillVoucherService.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |
| `src/main/java/com/hmdp/service/IShopService.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |
| `src/main/java/com/hmdp/service/IShopTypeService.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |
| `src/main/java/com/hmdp/service/IUserInfoService.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |
| `src/main/java/com/hmdp/service/IUserService.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |
| `src/main/java/com/hmdp/service/IVoucherOrderService.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |
| `src/main/java/com/hmdp/service/IVoucherService.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |
| `src/main/java/com/hmdp/service/impl/BlogCommentsServiceImpl.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |
| `src/main/java/com/hmdp/service/impl/BlogServiceImpl.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |
| `src/main/java/com/hmdp/service/impl/FollowServiceImpl.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |
| `src/main/java/com/hmdp/service/impl/SeckillVoucherServiceImpl.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |
| `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |
| `src/main/java/com/hmdp/service/impl/ShopTypeServiceImpl.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |
| `src/main/java/com/hmdp/service/impl/UserInfoServiceImpl.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |
| `src/main/java/com/hmdp/service/impl/UserServiceImpl.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |
| `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |
| `src/main/java/com/hmdp/service/impl/VoucherServiceImpl.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |
| `src/main/java/com/hmdp/utils/CacheClient.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/utils/LoginInterceptor.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/java/com/hmdp/utils/RefreshTokenInterceptor.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/main/resources/application.yaml` | R1、R3 | 迁移 Redis/Gateway 属性；hm 外部化数据库与 Redis 配置；移除已删除 Java Agent 配置。 |
| `src/test/java/com/hmdp/HmDianPingApplicationTests.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/test/java/com/hmdp/RedissonTest.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/test/java/com/hmdp/agent/AgentBusinessSecurityTest.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/test/java/com/hmdp/utils/CacheClientLockTest.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `src/test/java/com/hmdp/utils/ShopCacheIntegrationTest.java` | R1、R3 | 使用 DataRedisProperties、getSsl().isEnabled；未配置密码时不发送空 AUTH；保留原 Redisson 单节点配置。 |

## 验证边界

54 项隔离回归与打包通过，包含真实 MySQL/Redis 缓存和订单；完整 Boot 4 应用启动后以 HTTP 验证商户查询，再用 Java 签发的 JWT 完成 Python 工具联调。日志 hm-boot4-tests-final.log、hm-boot4-http.json、hm-agent-java-integration.log。

构建运行所用独立 Microsoft JDK 路径为 E:/refactor-tools/jdk21/jdk-21.0.13.1+2，没有修改全局 JAVA_HOME。生产及 CI 需要对应 JDK 21。数据表迁移需要先执行 SQL；本轮没有改写用户现有业务库。
