# 本地部署与运行

运行环境：Java 21、Maven 3.9+、Python 3.13（Core 最低 3.12）、Node 24（docAI）。保留用户原方案的 Java 业务核心 + 独立 Python Agent 边界，不把 Python 放入 Java 进程。不需要复制另一个业务项目；agent-service 已携带固定 Core wheel、两份依赖约束和原测试副本，摘要见 core-bundle.json。

## 构建

在本项目根目录：`mvn -B -DskipTests package`。docAI 前端在 vue-test-app 执行 `npm ci`、`npm run build`。Java Dockerfile 均为 Java21 JRE；docAI 可用 `docker compose -f docker-compose-services.yml -f docker-compose-jwt.yml build`，hm 用 `docker build -t learning/hmdp-java:local .`。

Python 从 agent-service 目录安装：`python -m pip install -c requirements-tested.txt -c requirements-telemetry.txt wheels/learning_agent_core-1.1.0-py3-none-any.whl .`。先把 `.env.example` 复制为本机 `.env` 并自行填写配置；本轮按用户要求没有创建带可用模型凭据的 .env。API：`python -m uvicorn app.main:create_app --factory --host 0.0.0.0 --port 8090`；worker：`python -m app.main`。二者必须使用同一项目的配置和持久存储。

## 身份与中间件

RSA 公钥 X.509 PEM、私钥 PKCS#8 PEM，保存在项目外。签发方独占私钥；Agent 只读公钥，用户 Bearer 与 JAVA_SERVICE_TOKEN 独立验证。TOKEN_VAULT_KEY 为 Fernet 密钥，API/worker 一致并持久保管。禁止将实际密钥放入镜像、文档或 Git。

Python RedisSaver 使用 Redis8 的 JSON/Search，开启 AOF 和独立卷。不要把现有业务 Redis7 当作检查点 Redis。两个项目的数据库、队列、Redis namespace、卷均隔离；不能使用测试密码/临时容器承载业务数据。

`docker-compose-agent.yml` 从本项目根目录构建 API/worker。设置 AGENT_JWT_PUBLIC_KEY_FILE（Java 公钥文件）和 AGENT_BUSINESS_NETWORK（Java 所在网络），然后在已配置项目 `.env` 的机器上执行 `docker compose -f docker-compose-agent.yml up --build -d`。本轮只验证离线环境，未执行生产部署。

## 遥测

Python 设置 ENABLE_OTEL=true、OTEL_EXPORTER_OTLP_ENDPOINT；Java 设置 OTEL_ENABLED=true 和 OTEL_EXPORTER_OTLP_TRACES_ENDPOINT / OTEL_EXPORTER_OTLP_METRICS_ENDPOINT。默认关闭外部导出，普通业务不会依赖采集端成功。`docker-compose-observability.yml` 提供 Collector + Prometheus + Grafana，使用同一业务网络并要求本机 GRAFANA_ADMIN_PASSWORD；Collector 不映射到外网，UI 仅绑定127.0.0.1。现有 docker-compose-monitoring.yml 是原 Swarm 节点监控，不是本次 Agent 遥测入口。

真实离线 HTTP 导出观测到 http.server.duration、http.server.active_requests、http.server.response.size，记录在 test-report。Collector Prometheus namespace 为 learning；在 Grafana Explore 选择 Learning Prometheus 后按实际 /metrics 指标查询。traces 当前进入 Collector debug，长期存储请接已有 OTLP 平台；没有在本项目擅自选择新追踪数据库或编造 SLO 阈值。

## 离线验证边界

模型、embedding、rerank 请求在测试中由确定性替身提供；没有调用用户在线模型，也没有验证生产性能。真实 MySQL、Redis、RabbitMQ、MinIO、Nacos 和浏览器验证结果见 ../testing/test-report.md。Qdrant 测试使用真实本地客户端存储，远端服务和语料检索质量尚需部署后验收。监控 Compose 做了结构校验；整套 Grafana/Collector 容器运行尚未验收。

## hm-dianping Java 服务

先在业务库核对并执行 src/main/resources/db/migration 的 V2__shop_cache_outbox.sql、V20261130_02__seckill_order_idempotency.sql、V4__customer_agent_support.sql、V5__seckill_publication_outbox.sql 增量脚本并核对原数据重复键，秒杀切换按 ../runbooks/seckill-recovery.md 操作。不能同时运行旧版和 v2 消费者。应用参数外置 HMDP_DATABASE_*、HMDP_REDIS_*；JAR 默认8081，Docker 使用同一变量。秒杀消费者控制 hmdp.seckill.consumer-enabled，发布 Outbox/缓存失效任务仍需对应新表。

Java Agent 桥接配置 HMDP_AGENT_ENABLED、HMDP_AGENT_PUBLIC_KEY、HMDP_AGENT_PRIVATE_KEY、HMDP_AGENT_SERVICE_TOKEN。用原 Redis 登录令牌调用 POST /api/v1/agent/token 交换5分钟委托 JWT；Python JWT_ISSUER=hm-dianping，JWT_AUDIENCE=hm-agent-api，JAVA_SERVICE_TOKEN 与 Java 保持一致。Python 仅查询商户/优惠券/秒杀快照/本人订单、查已发布政策和审批后提交反馈，不能绕过 Java 秒杀或直接改库存。Python Compose 的宿主端口8091，Java仍为8081，反向代理分别配置即可。
