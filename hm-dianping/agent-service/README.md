# Python Agent 服务

该服务随项目包含固定版本的 Core 源码（core/），可独立复制和部署；Core 源代码及测试随当前项目交付，业务工具目录为 `app/tools/catalog.py`。API 与 worker 分进程；生产任务和检查点保存在 Redis，不依赖单个进程内存。

## 配置与启动

两个项目分别使用自己的虚拟环境或镜像，避免将同名 app 适配包安装到同一个部署环境。

1. 将 `.env.example` 复制为 `.env`，在本机填写模型凭据、Java 服务令牌与 Fernet 加密密钥；不要提交该文件。API 和 worker 使用相同配置。
2. JWT 公钥必须来自对应 Java 签发端，Python 只挂载公钥。服务令牌还必须配置到 Java；用户 Bearer 和服务令牌都需要通过。
3. 用 Python 3.13 安装：从本目录运行 `python -m pip install -c requirements-tested.txt ./core .`。最低 Python 版本为 3.12；本轮实际验证版本为 3.13.9。
4. API：`python -m uvicorn app.main:create_app --factory --host 0.0.0.0 --port 8090`；worker：`python -m app.main`。在本目录启动，才能读取本项目的 .env。
5. 也可在 Java 项目根目录用 `docker compose -f docker-compose-agent.yml up --build -d`。调用前提供 `AGENT_JWT_PUBLIC_KEY_FILE`、`AGENT_BUSINESS_NETWORK`，先确保 Java/模型和需要的消息中间件已可用。

Redis 8 的 JSON/Search 模块是 RedisSaver 所需能力。配置 AOF 和持久卷；不要将测试 Redis 当作生产数据。容器通过业务网络调用 Java，不把业务私钥或生产 .env 复制进镜像。Docker 构建上下文为本 Java 项目根目录，专用 ignore 规则只发送 agent-service，不依赖其他项目。Core 源码和测试摘要见 core-bundle.json；更新 Core 后同步源码、约束并验证两个服务。

## HTTP 契约

启动后 `/docs`、`/openapi.json` 是实际 FastAPI 路由生成的接口文档。受保护路由都需要 `Authorization: Bearer <access-token>`。

- `POST /api/v1/agent/runs`：提交任务，202 返回 runId/traceId/eventsUrl。
- `GET /api/v1/agent/runs/{runId}`：读取本人任务；`GET .../events` 为 SSE，支持 Last-Event-ID。
- `POST .../resume`：输入续接传 `{"input": {...}}` 或字符串；确认写操作传 `{"token":"审批令牌","approved":true}`。输入续接不能代替写审批。
- `POST .../reauthorize`：令牌过期任务用新令牌重新授权；`POST .../cancel` 取消后续执行。
- `GET /api/v1/agent/tools`：按当前用户 scope/role 返回工具；`/api/v1/agent/conversations` 管理本人对话。

错误不会伪装成功。401 为凭据问题，403 为权限问题，404 为资源不存在，409 为状态/审批冲突，422 为输入契约错误。任务内执行失败记录 failed/error；已完成工具结果保留，取消不回滚已提交业务效果。

## 验证范围

本轮按用户要求只进行离线模型验证：真实 RSA/JWT、Redis 检查点、HTTP 协议、工具授权和输入/审批状态机；模型返回由确定性测试替身提供。没有使用用户 API Key，没有验证在线模型效果、真实 embedding/rerank 质量或生产吞吐。详细来源在 `docs/refactoring/python-agent-reference-map.md` 和共享 Core 的 REFERENCE_MAPPING.md。

## hm-dianping 配置

先启用 Java hmdp.agent.enabled，并配置 HMDP_AGENT_PUBLIC_KEY、HMDP_AGENT_PRIVATE_KEY、HMDP_AGENT_SERVICE_TOKEN；运行对应数据库迁移。使用已有 Redis 登录令牌调用 Java POST /api/v1/agent/token，取得 5 分钟委托 JWT，再用它访问 Python Agent。JWT_ISSUER=hm-dianping，JWT_AUDIENCE=hm-agent-api；JAVA_SERVICE_TOKEN 与 Java 的 HMDP_AGENT_SERVICE_TOKEN 一致。

Java 默认 8081，Python Compose 暴露 8091。反向代理时，token 端点仍转发 Java，其余 Agent 路由转发 Python。仅提供真实商户、优惠券、库存、本人订单、已发布客服政策和反馈工具；不允许 Agent 直接修改秒杀库存或创建订单。

实际 Java 联调用例：tests/test_java_integration.py。需要专用测试 Java 实例、测试 MySQL 与 Redis；环境变量 HMDP_JAVA_TEST_URL、HMDP_TEST_PUBLIC_KEY、HMDP_TEST_SERVICE_TOKEN_FILE、TEST_AGENT_REDIS_URL。测试登录令牌只存在隔离 Redis db5 的 login:token:offline-integration，绝不能在正式环境创建；记录见 E:/refactor-evidence/hm-agent-java-integration.log。


运行时依赖统一固定在 requirements-tested.txt，包含 MCP 与遥测导出器；Docker 和本机安装使用同一清单。

## MCP 工具调用

固定依赖官方 Python SDK `mcp==2.3.0`，每次执行/恢复任务启动一个私有 stdio 工具进程（`python -m app.mcp_server`），该次执行内复用连接。宿主用 `tools/list` 发现业务工具，审批后用 `tools/call` 调用；不存在直接调用业务工具的生产 fallback。无需新增端口或手动启动 MCP 服务。`user.ask` 属于 LangGraph 人机交互，保留在宿主。

Java access token 通过已配置 Fernet 密钥加密后委托给该任务子进程；子进程再次验证签名、scope/role 和工具参数。写审批、幂等键、检查点与取消语义保持原契约。这里只支持由本服务启动的可信本地进程，不对外提供 HTTP MCP/OAuth 服务，也不接受用户指定服务器命令。

离线检查：`python -m pytest tests core/tests -q`。共享代码不再以不可读 wheel 和重复测试副本交付，每个项目的 core/ 可单独安装；两个项目内的 Core 副本用于保持独立部署。
