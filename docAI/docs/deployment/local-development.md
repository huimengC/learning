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

## docAI Java 服务

文件与文档已合并到document-service（8084），只有user、gateway、ai、document四个Java服务。文件源码、SQL和存储Outbox在同一模块；导入直接调用本地文件业务。详见 [统一服务](unified-document-service.md)。

数据库首次初始化按 user-service/src/main/resources/user.sql、document-service/src/main/resources/file.sql、document-service/src/main/resources/document.sql 创建业务表。存量库只执行增量迁移 `document-service/src/main/resources/db/migration/V20261130_01__file_storage_operations.sql`、`document-service/src/main/resources/db/migration/V20261130_02__document_storage_operations.sql`，先备份，不重复执行全量脚本。迁移完成后再启动相关调度器。Nacos MySQL schema 与业务表是不同用途，不能混用。

根 .env.example 是 Java/Compose 变量清单。user-service 除公钥外还需 DOC_AI_JWT_PRIVATE_KEY=file:/绝对路径/private.pem；其他服务只需 DOC_AI_JWT_PUBLIC_KEY。Compose 使用 DOC_AI_JWT_PUBLIC_KEY_FILE 和 DOC_AI_JWT_PRIVATE_KEY_FILE 挂载 secret。用 `docker compose -f docker-compose-services.yml -f docker-compose-jwt.yml config --quiet` 检查配置，再启动本次本地构建的镜像。已有 Docker 网络 docai-network 需先准备；Swarm 节点约束来自现有部署模型。

Gateway 默认直连 Docker 服务；设置 SPRING_PROFILES_ACTIVE=discovery 使用 lb://user、file、ai-service、document。配置 NACOS_SERVER_ADDR / NACOS_USERNAME / NACOS_PASSWORD；Nacos 自身启用认证，token/identity 从外部提供。本轮实际发现联调使用独立 Nacos3.2.4、HTTP 测试后端，并验证 Sentinel429；原基础设施模板的 Nacos2.2/MySQL现场升级未自动执行，需按既有部署版本迁移，不可用新空数据库覆盖旧配置。

Python JWT_ISSUER=docAI，JWT_AUDIENCE=docAI-api，服务令牌与 Java DOC_AI_AGENT_SERVICE_TOKEN 相同。QUEUE_BACKEND=rabbitmq，配置实际业务 RabbitMQ 地址。知识库启用 ENABLE_KNOWLEDGE=true 后必须填写真实 embedding/rerank 凭据；在新 Qdrant collection 中按原文档逐一重建索引并检查权限，不把旧 JVM 索引数据直接当作新向量。

Vue 开发执行 `npm run dev`；VITE_API_TARGET 指向 Gateway（默认 http://127.0.0.1:8080），所有 /api 统一转发网关。Agent 浏览器入口 /agent-workbench，旧 Java Agent 静态工作台已删除。PPT 预览在独立 iframe origin 内运行；编辑器插入生成 HTML 前执行 DOMPurify。

## 文档自动索引

存量库还需执行 document-service/src/main/resources/db/migration/V20261130_03__document_index_events.sql。Java DOC_AI_KNOWLEDGE_EVENTS_ENABLED=true、DOC_AI_KNOWLEDGE_EVENT_QUEUE=docAI.agent.runs.v1，后者必须与 Python QUEUE_NAME 一致；Java DOC_AI_AGENT_TOKEN_VAULT_KEY 与对应 Python TOKEN_VAULT_KEY 为同一32字节Fernet密钥。Python ENABLE_KNOWLEDGE=true 后再启用生产者。CRUD/版本恢复提交后异步发布，未配置在线能力时保持开关关闭。失败事件/任务处理见 runbooks/agent-recovery.md。

可选隔离全链测试 tests/test_document_events_java_integration.py：DOC_AI_EVENT_JAVA_TEST_URL、DOC_AI_EVENT_TEST_PRIVATE_KEY/PUBLIC_KEY、DOC_AI_EVENT_TEST_VAULT_KEY、DOC_AI_EVENT_TEST_RABBIT_URL、DOC_AI_EVENT_TEST_QUEUE、DOC_AI_EVENT_TEST_SERVICE_TOKEN 和 TEST_AGENT_REDIS_URL 必须指向专用测试实例/密钥；不要对业务库执行。测试自建文档，使用真实 Java/存储/MQ，但确定性 embedding 和本地 Qdrant。

## 简历面试与新增工具

docAI adapter1.1.0增加/interview页面和/api/v1/agent/interviews接口，复用已有Java文件/文档服务、同一Python进程和Redis，不需要新增业务SQL。MODEL配置与普通Agent相同；简历面试不依赖ENABLE_KNOWLEDGE，引用检索仍需真实Qdrant/embedding/rerank。重新构建docAI agent镜像和Vue即可启用页面；common已补Boot4官方cache starter，Java模块需要重新打包后发布。

隔离工具联调 tests/test_document_tools_java_integration.py 只需一个统一服务地址DOC_AI_TOOL_JAVA_TEST_URL，以及DOC_AI_EVENT_TEST_PRIVATE_KEY/PUBLIC_KEY、DOC_AI_EVENT_TEST_SERVICE_TOKEN 和 TEST_AGENT_REDIS_URL。它验证真实文件上传/Java解析、文档版本/评论/批注、RedisSaver和面试会话；仅可连接专用测试实例。原file.sql含CREATE DATABASE/USE doc_ai，测试自定义schema应过滤数据库切换语句，不能让全量脚本覆盖部署目标选择。
