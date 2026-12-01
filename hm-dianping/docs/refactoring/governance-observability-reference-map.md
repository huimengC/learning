# 服务治理与遥测参考映射

已阅读的实际来源：

- yudao-cloud@ac93202099e5fb2ddcd95413f4146506dedf34d7 `yudao-gateway/src/main/resources/application.yaml` 的 lb 路由、`yudao-gateway/Dockerfile` 的独立 JRE 镜像、`yudao-framework/yudao-spring-boot-starter-monitor/src/main/java/cn/iocoder/yudao/framework/tracer/config/YudaoMetricsAutoConfiguration.java` 的服务指标标识。
- alibaba/spring-cloud-alibaba@2025.1.0.0 `spring-cloud-alibaba-examples/sentinel-example/sentinel-spring-cloud-gateway-example/pom.xml`；同目录 `sentinel-openfeign-example/src/main/java/com/alibaba/cloud/examples/configuration/SentinelRulesConfiguration.java`、`sentinel-core-example/src/main/java/com/alibaba/cloud/examples/TestController.java`、`sentinel-circuitbreaker-example/src/main/resources/sentinel-circuitbreaker-rules.yml`。
- 同 SCA 仓库 `spring-cloud-alibaba-starters/spring-cloud-alibaba-sentinel-gateway/src/main/java/com/alibaba/cloud/sentinel/gateway/scg/SentinelSCGAutoConfiguration.java`、`spring-cloud-circuitbreaker-sentinel/src/main/java/com/alibaba/cloud/circuitbreaker/sentinel/SentinelCircuitBreaker.java`、`feign/SentinelFeignClientProperties.java`；Sentinel@1.8.9 `sentinel-core/src/main/java/com/alibaba/csp/sentinel/Tracer.java#setExceptionsToIgnore`。
- Alibaba/Sentinel `sentinel-demo/sentinel-demo-spring-cloud-gateway/src/main/java/com/alibaba/csp/sentinel/demo/spring/sc/gateway/GatewayConfiguration.java#initGatewayRules`。
- Spring Framework v7.0.11 `spring-web/src/main/java/org/springframework/http/client/JdkClientHttpRequestFactory.java`；Boot v4.0.10 `starter/spring-boot-starter-opentelemetry/build.gradle`、`module/spring-boot-micrometer-tracing-opentelemetry/src/main/java/org/springframework/boot/micrometer/tracing/opentelemetry/autoconfigure/otlp/OtlpTracingProperties.java` 和 `OtlpTracingConfigurations.java`。
- nacos-group/nacos-docker `example/standalone-derby.yaml`；nacos@3.2.4 `naming/src/main/java/com/alibaba/nacos/naming/controllers/v3/InstanceControllerV3.java` 与 `misc/UtilsAndCommons.java`；真实测试只注册隔离测试命名空间中的实例。
- OpenTelemetry Collector `examples/local/otel-config.yaml`；collector-contrib@v0.166.0 `exporter/prometheusexporter/testdata/config.yaml`；Prometheus@v3.16.0 `documentation/examples/prometheus.yml`；Grafana@v13.3.2 `conf/provisioning/datasources/sample.yaml`。

| 文件 | 借鉴与适配 | 未采用/原因 |
| --- | --- | --- |
| gateway-service/.../config/SentinelRulesConfig.java | 官方 GatewayFlowRule/GatewayRuleManager；本项目实际 route ID，沿用已有可配置 QPS 100 | 不抄示例的 IP/参数特例、不在限流时提供假数据 |
| gateway-service/pom.xml、ai-service/pom.xml | 官方 Gateway Sentinel 示例与 starter：包括实际启动所需的 datasource-extension | 不靠 enabled=true 的空配置声称启用 |
| gateway-service/.../application-discovery.yml、各 Java application*.yml | yudao lb 路由；实际服务名 user/file/document/ai-service；Nacos 地址和凭据外置；启用匹配版本的 compatibility verifier | Python 保持独立显式 URI，不编造其自动注册能力；保留直连开发模式 |
| ai-service/.../client/DocumentServiceClient.java | Spring JDK 请求工厂 2s 连接/5s 读取、NEVER redirect；官方 SentinelResource 标注实际外部边界 | 不重试写请求，不跟随重定向携带用户请求 |
| ai-service/.../config/DocumentCircuitConfig.java、document-service/.../config/ServiceCircuitConfig.java | SCA DegradeRule 和 Tracer 异常分类；HTTP 4xx/业务错误不算上游故障，服务异常才熔断 | 不抄示例的成功字符串 fallback；不把授权拒绝扩散为全服务故障 |
| document-service/.../service/SentinelCircuitBreakerTest.java、ai-service/.../service/DocumentClientTransportTest.java | 实际 YAML 绑定、真实 HTTP/AOP 代理验证熔断、403 不熔断和不跟随重定向 | 不用只断言配置值代替行为测试 |
| common/pom.xml、hm pom.xml、各 application.yml | Boot 4 官方 OTel starter 和新的 management.opentelemetry.tracing.export.otlp.* 属性；通过 OTEL_ENABLED 启用，离线默认关闭 | 不使用 Boot 3 旧属性、不硬编码外部采集凭据 |
| docAI pom.xml、common/pom.xml | 保留上游依赖管理样式；依据实际 OTel sender 与 okhttp-jvm:5.2.1 POM，将 okhttp/okhttp-jvm/okhttp-sse 对齐 5.2.1、okio/okio-jvm 对齐 3.16.1，JVM API 作为 compile 依赖 | 原来的 OkHttp 4/5 双实现和 Okio 3.6 造成真实 MinIO NoSuchMethodError，不能保留；不压低 OTel 版本掩盖冲突 |
| docker-compose-infra.yml | Nacos 官方 auth token/identity 外置；原 Redis 没有 Cluster 初始化，改为单副本 | 不把两个独立 Redis 容器称为集群；不提供默认生产密钥 |
| docker-compose-observability.yml、deploy/observability/*.yml | 上述官方监控 Compose/receiver/exporter/scrape/datasource 实例；OTLP HTTP 接收、Prometheus、Grafana，独立持久卷、UI 绑定本机 | 不臆定性能 SLO/报警阈值、不增加替代追踪后端；traces 当前导出到 Collector debug，需接既有后端才能长期查询 |
| hm Dockerfile、docAI 五个 Java Dockerfile | yudao 单 JAR/JRE 镜像，匹配已验证 Java 21 | 不继续使用 JDK17 执行 Java21字节码 |
| hm src/test/java/com/hmdp/RedissonTest.java | redisson/redisson@redisson-3.17.7 `redisson/src/test/java/org/redisson/RedissonLockTest.java#testReentrancy` | 原示例不再启动整个业务环境或连接默认6379；仅在 cache.integration=true 访问隔离 Redis16680，验证重入和另一线程竞争 |

真实隔离 Nacos 注册发现后 HTTP 返回200，超过测试 QPS 返回429；结果 E:/refactor-evidence/nacos-sentinel-http.json。Java 21 镜像 java -version 已验证。实际 Python FastAPI 也已把 HTTP traces 与 metrics 经 OTLP HTTP 发到本机接收器（agent-actual-otel-export.json）；未声称外部 Grafana 或生产告警已联通。Collector Windows 验证工具下载受网络超时影响，监控配置只做结构解析，未将其标记为整套监控运行验收。
