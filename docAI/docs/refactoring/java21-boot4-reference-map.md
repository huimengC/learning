# Java 21 / Boot 4 迁移参考映射

> 本页记录此前 Java 21 迁移历史。当前基线已调整为 Java 17，见 [最新迁移记录](java17-migration-20261202.md)。

实际采用 Java 21、Spring Boot 4.0.10。docAI 的 Spring Cloud 为 2025.1.5、Spring Cloud Alibaba 为 2025.1.0.0，MyBatis-Plus 为 3.5.18。版本来自实际 Maven Central 元数据与构建结果，不直接采用方案中未验证的新版本。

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
| `ai-service/pom.xml` | R1、R2 | Java 21、Boot 4.0.10 与对应 starter/BOM；移除旧版强制依赖，使用已验证版本。 |
| `ai-service/src/main/java/com/javaee/aiservice/agent/OpenAIAIService.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `ai-service/src/main/java/com/javaee/aiservice/agent/PromptEngineeringService.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `ai-service/src/main/java/com/javaee/aiservice/async/AsyncAIJobListener.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `ai-service/src/main/java/com/javaee/aiservice/async/AsyncAIJobMessage.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `ai-service/src/main/java/com/javaee/aiservice/async/AsyncAIJobService.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `ai-service/src/main/java/com/javaee/aiservice/async/AsyncAIJobVO.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `ai-service/src/main/java/com/javaee/aiservice/config/AiRabbitMQConfig.java` | R1、R4 | Jackson 3 JSON serializer/message converter；不启用任意类名多态反序列化。 |
| `ai-service/src/main/java/com/javaee/aiservice/config/SecurityConfig.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `ai-service/src/main/java/com/javaee/aiservice/controller/AsyncAIController.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `ai-service/src/main/java/com/javaee/aiservice/controller/SkillController.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `ai-service/src/main/java/com/javaee/aiservice/dto/HtmlPptRequest.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `ai-service/src/main/java/com/javaee/aiservice/service/VolcanoAIService.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `ai-service/src/main/java/com/javaee/aiservice/skills/HtmlPptSkill.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `ai-service/src/main/java/com/javaee/aiservice/skills/SkillExecutorService.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `ai-service/src/main/java/com/javaee/aiservice/skills/SkillRegistry.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `ai-service/src/main/resources/application.yml` | R1、R3 | 迁移 Redis/Gateway 属性；hm 外部化数据库与 Redis 配置；移除已删除 Java Agent 配置。 |
| `ai-service/src/test/java/com/javaee/aiservice/async/AsyncAIJobListenerTest.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `common/pom.xml` | R1、R2 | Java 21、Boot 4.0.10 与对应 starter/BOM；移除旧版强制依赖，使用已验证版本。 |
| `common/src/main/java/com/javaee/common/config/RedisConfig.java` | R1、R4 | Jackson 3 JSON serializer/message converter；不启用任意类名多态反序列化。 |
| `common/src/main/java/com/javaee/common/config/security/BaseSecurityConfig.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `common/src/main/java/com/javaee/common/model/Result.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `common/src/main/java/com/javaee/common/model/dto/PageDTO.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `common/src/main/java/com/javaee/common/model/dto/UserDTO.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `common/src/main/java/com/javaee/common/model/vo/PageVO.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `common/src/main/java/com/javaee/common/model/vo/UserVO.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `common/src/main/java/com/javaee/common/utils/FileUtils.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `docker-compose-jwt.yml` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `document-service/pom.xml` | R1、R2 | Java 21、Boot 4.0.10 与对应 starter/BOM；移除旧版强制依赖，使用已验证版本。 |
| `document-service/src/main/java/com/javaee/documentservice/collaborate/EditOperationHandler.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `document-service/src/main/java/com/javaee/documentservice/config/DocumentSchemaInitializer.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `document-service/src/main/java/com/javaee/documentservice/config/RabbitMQConfig.java` | R1、R4 | Jackson 3 JSON serializer/message converter；不启用任意类名多态反序列化。 |
| `document-service/src/main/java/com/javaee/documentservice/config/WebSocketConfig.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `document-service/src/main/java/com/javaee/documentservice/listener/CollaborateMessageListener.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `document-service/src/main/java/com/javaee/documentservice/service/impl/DocumentServiceImpl.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |
| `document-service/src/test/java/com/javaee/documentservice/config/WebSocketConfigTest.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `document-service/src/test/java/com/javaee/documentservice/controller/AnnotationAuthorizationTest.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `document-service/src/test/java/com/javaee/documentservice/service/DocumentServiceImplTest.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `file-service/pom.xml` | R1、R2 | Java 21、Boot 4.0.10 与对应 starter/BOM；移除旧版强制依赖，使用已验证版本。 |
| `file-service/src/main/java/com/javaee/fileservice/config/RabbitMQConfig.java` | R1、R4 | Jackson 3 JSON serializer/message converter；不启用任意类名多态反序列化。 |
| `file-service/src/main/java/com/javaee/fileservice/service/impl/FileServiceImpl.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |
| `file-service/src/test/java/com/javaee/fileservice/controller/FileControllerIdentityTest.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `file-service/src/test/java/com/javaee/fileservice/service/FileMetadataBoundaryTest.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `file-service/src/test/java/com/javaee/fileservice/service/FileStorageBoundaryTest.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `gateway-service/pom.xml` | R1、R2 | Java 21、Boot 4.0.10 与对应 starter/BOM；移除旧版强制依赖，使用已验证版本。 |
| `gateway-service/src/main/java/com/javaee/gateway/config/GatewayConfig.java` | R1、R5 | 保留 Python 优先路由与文档协作路由，删除旧全局 Agent WebSocket；测试使用 Spring 7 API。 |
| `gateway-service/src/main/java/com/javaee/gateway/config/RabbitMQConfig.java` | R1、R4 | Jackson 3 JSON serializer/message converter；不启用任意类名多态反序列化。 |
| `gateway-service/src/main/resources/application.yml` | R1、R3 | 迁移 Redis/Gateway 属性；hm 外部化数据库与 Redis 配置；移除已删除 Java Agent 配置。 |
| `gateway-service/src/test/java/com/javaee/gateway/config/GatewayAgentRouteTest.java` | R1、R5 | 保留 Python 优先路由与文档协作路由，删除旧全局 Agent WebSocket；测试使用 Spring 7 API。 |
| `gateway-service/src/test/java/com/javaee/gateway/filter/AuthGlobalFilterTest.java` | R1、R5 | HttpHeaders.containsHeader 取代移除的 containsKey；仍断言伪造身份头已清除。 |
| `pom.xml` | R1、R2 | Java 21、Boot 4.0.10 与对应 starter/BOM；移除旧版强制依赖，使用已验证版本。 |
| `user-service/pom.xml` | R1、R2 | Java 21、Boot 4.0.10 与对应 starter/BOM；移除旧版强制依赖，使用已验证版本。 |
| `user-service/src/main/java/com/javaee/user/service/UserService.java` | R1 | 按官方迁移 recipe 调整 imports/API、注解与序列化声明；保留原业务方法。 |
| `user-service/src/main/java/com/javaee/user/service/impl/UserServiceImpl.java` | R1、R2 | MyBatis-Plus Spring IService/ServiceImpl 新包名；原业务保持。FileServiceImpl 的业务修复另见文件边界映射。 |

## 验证边界

逐模块 clean 构建与选定离线回归执行，最终结果以 docai-boot4-verified.log 为准。AllModelsTest 依赖真实模型凭据，按用户指示排除；不能据此声称在线模型或完整生产部署通过。

构建运行所用独立 Microsoft JDK 路径为 E:/refactor-tools/jdk21/jdk-21.0.13.1+2，没有修改全局 JAVA_HOME。生产及 CI 需要对应 JDK 21。数据表迁移需要先执行 SQL；本轮没有改写用户现有业务库。
