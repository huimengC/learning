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

## docAI 配置

文件与文档共用DOCUMENT_BASE_URL（默认http://document:8084）。docAI装配时将Core的file_base_url归一到该值，不再要求FILE_BASE_URL；API和worker一致。Java侧文件导入已改为本地调用。见 [统一服务说明](../docs/deployment/unified-document-service.md)。

JWT_ISSUER=docAI，JWT_AUDIENCE=docAI-api；用户先在 Java 登录。JAVA_SERVICE_TOKEN 与 Java 的 DOC_AI_AGENT_SERVICE_TOKEN 一致（至少 32 字符），仅服务端持有。Java/Python 端口和路径以本项目 Compose 为准。

RabbitMQ 使用本项目独立 quorum 队列，确认发布、手动 ACK。知识库启用时需要 Qdrant、真实 embedding 模型和 Jina rerank 凭据；没有凭据的离线测试禁用该功能或使用测试提供者。知识库任务使用 Java 获取的真实文档内容与版本，不信任客户端传入的文档内容。Gateway 将旧 /api/ai/agent/**、RAG 和 agent- 前缀任务路由到本服务。前端使用带 Bearer 的 SSE。旧 Java 编排已按用户指示删除。


运行时依赖统一固定在 requirements-tested.txt，包含 MCP 与遥测导出器；Docker 和本机安装使用同一清单。

## docAI 1.1.0 功能增强

基础注册37个工具（含user.ask），知识库启用后39个；实际可见性按scope/role过滤，普通用户不能看到原有file.restore/file.version.switch管理员工具。新增文档创建、元信息更新、文档历史版本恢复、评论/回复和批注工具；业务文档写入先冻结审批，再调用Java。

模拟面试入口 `/interview`，先上传或选择简历文档，再输入岗位、题数并逐题回答。页面使用 `/api/v1/agent/interviews` 的本人会话接口；Agent可调用interview.start/answer/get/list/report。会话独立于通用聊天，简历权限每次由Java复核，重复题号/过期锁写入不会推进或覆盖会话。简历作为资料发送给所配置模型，当前仅完成离线替身验证。详情见 [面试指南](../docs/agent/interview-guide.md)。

knowledge.query 现返回回答和编号来源；工作台展示文档ID、检索版本、片段及索引内容哈希，原文链接打开当前文档。空来源不生成回答。实际工具schema见 [agent-tools.json](../docs/api/agent-tools.json)，完整接口见 [OpenAPI](../docs/api/agent-openapi.json)。来源/适配/未采用内容见 [本轮映射](../docs/refactoring/agent-enrichment-20261201.md)。

## MCP 工具调用

固定依赖官方 Python SDK `mcp==2.3.0`，每次执行/恢复任务启动一个私有 stdio 工具进程（`python -m app.mcp_server`），该次执行内复用连接。宿主用 `tools/list` 发现业务工具，审批后用 `tools/call` 调用；不存在直接调用业务工具的生产 fallback。无需新增端口或手动启动 MCP 服务。`user.ask` 属于 LangGraph 人机交互，保留在宿主。

Java access token 通过已配置 Fernet 密钥加密后委托给该任务子进程；子进程再次验证签名、scope/role 和工具参数。写审批、幂等键、检查点与取消语义保持原契约。这里只支持由本服务启动的可信本地进程，不对外提供 HTTP MCP/OAuth 服务，也不接受用户指定服务器命令。

离线检查：`python -m pytest tests core/tests -q`。共享代码不再以不可读 wheel 和重复测试副本交付，每个项目的 core/ 可单独安装；两个项目内的 Core 副本用于保持独立部署。
