# Python 文件参考映射

本表描述最小适配，不把上游项目整体复制到两个业务系统。Dify 固定为 `3358a6858e1220c50809f8bfbf4b85fbd01cb500`，Dify plugins 固定为 `bac6a2447391a0a19bbe8ac00e145a13147a0d18`；其他来源为 2026-11-30 读取的实际源码快照，保存在 `E:/refactor-references/agent-sources/`。基础 FastAPI、检查点、消息队列能力由四个首选项目以外的官方库实现，原因是它们没有直接提供可独立使用的 FastAPI/LangGraph 运行时。

## 已读取的上游文件

- Dify：`api/core/tools/tool_manager.py`（工具注册/权限），`api/core/tools/entities/tool_entities.py`（Pydantic 工具参数），`api/configs/app_config.py`（Settings），`api/providers/vdb/vdb-qdrant/src/dify_vdb_qdrant/qdrant_vector.py`（Qdrant CRUD/filter），`api/controllers/inner_api/wraps.py`（独立服务身份）。
- Dify plugins：`agent-strategies/cot_agent/strategies/function_calling.py`、`ReAct.py`（有界工具执行、观测结果再决策），Jina rerank provider 的实际实现快照 `agent-sources/jina-rerank.py`。
- LangGraph：[plan-and-execute.ipynb](https://github.com/langchain-ai/langgraph/blob/23961cff61a42b52525f3b20b4094d8d2fba1744/docs/docs/tutorials/plan-and-execute/plan-and-execute.ipynb)，`libs/langgraph/langgraph/types.py` 的 interrupt/Command；快照 `langgraph-types.py`、`interrupts.mdx`、`persistence.mdx`。
- redis-developer/langgraph-redis：[langgraph/checkpoint/redis/__init__.py](https://github.com/redis-developer/langgraph-redis/blob/main/langgraph/checkpoint/redis/__init__.py)，RedisSaver.setup/from_conn_string 生命周期，快照 `redis-saver.py`、`redis-saver.md`。
- FastAPI：[docs_src/security/tutorial004.py](https://github.com/fastapi/fastapi/blob/master/docs_src/security/tutorial004.py) 的 Depends、PyJWT、HTTPException；[docs_src/events/tutorial003.py](https://github.com/fastapi/fastapi/blob/master/docs_src/events/tutorial003.py) 的 asynccontextmanager/lifespan 资源释放；StreamingResponse/SSE/测试示例快照 `fastapi-sse.py`、`fastapi-tests.py`。
- RabbitMQ：[python/worker.py](https://github.com/rabbitmq/rabbitmq-tutorials/blob/main/python/worker.py)、`python/new_task.py`：quorum、持久消息、prefetch、手动 ACK；快照 `rabbit-worker.py`、`rabbit-task.py`。
- redis-py：WATCH/MULTI 事务用例快照 `redis-transactions.py`。审批比较后删除另外参考已读取 Spring Integration RedisLockRegistry 的 Lua 所有权比较删除。
- qdrant/qdrant-client：混合查询和本地 fusion 测试快照 `qdrant-hybrid.py`、`qdrant-local-fusion.py`；LangChain SemanticChunker 实现快照 `semantic.py` 的句子窗口/余弦距离/百分位切分。

## 逐文件适配

| 文件 | 参考符号与借鉴点 | 本项目适配 | 未采用及原因 |
| --- | --- | --- | --- |
| `src/learning_agent/__init__.py` | Dify Python 包组织 | 包入口 | 无业务注册副作用 |
| `schemas.py` | Dify tool_entities；LangGraph Plan/PlanExecute | 范围、角色、风险、唯一步骤和有序依赖契约 | 不引入 Dify DB 模型或租户体系 |
| `settings.py` | Dify DifyConfig/BaseSettings | 模型、Java、队列、公钥、凭据保险库的外部配置 | 不读取仓库中的生产密钥 |
| `auth.py` | FastAPI get_current_user；Dify inner_api_only | 固定 RS256 + iss/aud/exp/sub/access；服务身份另由 Java 验证 | 不采用教程 HS256、示例账户数据库 |
| `store.py` | redis-py pipeline/WATCH；RedisLockRegistry 解锁脚本 | 按项目和用户隔离任务/对话，原子状态变更、一次审批，取消保留已完成结果 | 不用进程内字典作为生产持久层 |
| `tools.py` | Dify ToolManager/ToolParameter；Dify plugin function calling | JSONSchema 输入、权限允许清单；HTTP 双身份；user.ask interrupt | 不允许用户上传任意代码进入主进程；没有插件市场 |
| `model.py` | Dify plugin function calling 的模型请求/结果解析模式 | OpenAI-compatible HTTP 请求、结构化计划 | 不执行模型输出的 Python/SQL，不伪造失败结果 |
| `runtime.py` | LangGraph StateGraph/plan-and-execute、interrupt/Command；Dify ReAct | 计划→工具→回答，有限重规划、预算、冻结步骤、人审、幂等效果记录 | 不引入 Tavily，不让模型绕过 Java 资源授权；取消不宣称撤销已完成写入 |
| `api.py` | FastAPI Depends/StreamingResponse；Dify run/conversation 边界 | v1 任务、SSE、输入/审批续接、重新授权，以及旧 Vue 响应兼容 | 不把服务令牌传前端；SSE 不自动重新提交任务 |
| `bootstrap.py` | RedisSaver.from_conn_string；Dify 配置/提供者装配 | API/worker 共享组件、Fernet vault、队列消费、过期授权暂停 | 不继承 Servlet 请求上下文，不伪造异步登录身份 |
| `queue.py` | RabbitMQ worker/new_task；redis-py Streams | docAI quorum 持久队列与 confirms；hm Redis group/XAUTOCLAIM；处理后 ACK | 未采用教程 sleep/print；不将队列通知当作业务提交凭证 |
| `knowledge.py` | Dify QdrantVector；Qdrant hybrid/fusion；SemanticChunker；Jina provider | 固定/章节/语义切块、hash/version 去重、dense+sparse RRF、真实重排、Java 二次授权 | 不保留 Redis 模拟向量检索；本地 Qdrant 不用于性能结论 |
| `knowledge_api.py` | FastAPI 路由/依赖；Dify 索引/检索接口隔离 | 独立知识库接口及旧 RAG 兼容、委托任务 | 不接受客户端声称的用户身份或任意文档内容替代 Java 真值 |
| `tests/test_runtime.py` | LangGraph persisted/interrupt 测试；redis-py 事务测试 | 权限、冻结续接、人审重放、取消、失败后保留结果、跨用户隔离 | 模型使用确定性替身，不能证明在线推理质量 |
| `tests/test_api.py` | FastAPI JWT/TestClient 示例 | RSA/JWT 用途、任务所有权、输入后独立审批、SSE | 无真实用户密钥 |
| `tests/test_approval_binding.py` | RedisLockRegistry compare-and-delete 测试模式 | 非绑定消费失败后合法审批仍可用 | 无宽松 fallback |
| `tests/test_http_model.py` | Dify function calling/HTTP 调用测试模式 | 双身份、路径参数、请求/业务错误、模型协议 | MockTransport 是协议验证，不是 Java 全链路联调 |
| `tests/test_knowledge.py` | Qdrant 本地 fusion 测试 | 真实本地存储与过滤，模拟 embedding/rerank，Java 授权重查 | 无在线 embedding 性能/质量结论 |
| `tests/test_redis_persistence.py` | RedisSaver 示例与重建运行时恢复测试 | 真 Redis 8 检查点、人审后重建 worker 继续 | 未配置专用端点明确跳过 |
| `tests/test_bootstrap.py` | FastAPI docs_src/events/tutorial003.py | TestClient 实际应用工厂启动/关闭，验证组件资源释放 | 不用仅导入模块替代启动验收 |
| `requirements-tested.txt` | 实测环境的包版本与 importlib.metadata 依赖闭包 | 固定运行时版本；Windows 专属包带平台标记；Docker 安装同一约束 | 不是全平台性能保证，Linux 镜像另行构建验证 |
| `pyproject.toml` | Dify Python 包声明/官方库安装方式 | src 布局，Python 3.12，测试依赖 | 不引入 Dify 整体依赖图 |
| `.gitignore` | Dify 忽略环境/构建文件的方式 | 忽略密钥、venv、缓存和打包产物 | 不忽略业务源码 |
| `README.md`、本表 | 用户交付要求、实际运行命令/测试记录 | 部署边界、证据与限制 | 文档不是新的替代重构方案 |

Java 用户表 role 为 USER/ADMIN，实际 RequestUserContext#isAdmin 忽略大小写；auth.py 同步将签名角色标准化为小写，避免已授权管理员在 Python 工具目录中被错误排除。对应 tests/test_api.py 的角色契约测试先失败后通过。

## 持久投递与长任务

`src/learning_agent/queue.py#DispatchOutbox` 及 `api.py#enqueue`、`bootstrap.py#lifespan` 参考已读取 gruelbox/transaction-outbox 的 `transactionoutbox-core/src/main/java/com/gruelbox/transactionoutbox/TransactionOutboxImpl.java#processNowInternal/updateAttemptCount`、DefaultPersistor#save/lock，以及 redis-py `tests/test_transactions.py#TestPipeline`。适配为 Redis MULTI 原子持久化加密凭据和投递意图、分条 Redis 所有权锁、broker 确认后移除、失败保留尝试次数/下次时间；API 存活期间后台重投，重启会继续。取消/过期任务不再发布。未引入反射序列化、数据库业务访问或请求内无限重试。消息可能至少投递一次，由原任务锁/检查点及业务幂等保证不重复业务效果。

RabbitQueue 参数参考 pika `examples/heartbeat_and_blocked_timeouts.py#main`：心跳覆盖最大任务预算，连接/阻塞等待有界，错误向调用者传播。broker 断连时 worker 退出并由容器 restart 恢复；未伪装消息已 ACK。SSE 在 authentication_required 时结束，客户端需重新授权原任务。对应 `tests/test_api.py` 新增 broker 故障恢复/dispatcher 重建和取消投递用例，先失败后通过。

## 遥测导出

`src/learning_agent/observability.py`、`settings.py`、`bootstrap.py` 参考 Dify `api/configs/observability/otel/otel_config.py`、OpenTelemetry 官方 `docs/examples/basic_tracer/basic_trace.py`、`exporter/opentelemetry-exporter-otlp-proto-http/src/opentelemetry/exporter/otlp/proto/http/trace_exporter/__init__.py#OTLPSpanExporter`。使用 Resource(service.name)、BatchSpanProcessor 和 OTLP HTTP traces/metrics，ENABLE_OTEL 显式启用，标准 OTEL_EXPORTER_OTLP_* 环境变量配置接收端，关闭进程时 flush/shutdown。`runtime.py` 只记录工具名/runId，`tools.py` 用官方 propagate.inject 注入 W3C traceparent；不采集 Bearer、提示词或业务正文，不把用户/任务 ID 放入指标标签。`tests/test_observability.py` 使用真实本机 OTLP HTTP 接收和 protobuf 解码，先缺失实现失败后通过；不是外部监控平台验收。pyproject/requirements 增加与实测 SDK 1.45.2 一致的 exporter 依赖。未复制 Dify 云端分析、SaaS租户或商业追踪后台。

工具 output_schema 默认值严格采用已读取 Dify ToolEntity 的 Field(default_factory=dict)，未明确约定结构的旧 HTTP 返回不假称全部为 object。具体 HTTP 类型以 Java DTO 为准，暂不人为补造所有响应字段。

API Bearer 解析与 OpenAPI securitySchemes 采用 FastAPI@0.165.0 fastapi/security/http.py#HTTPBearer 的实际 Depends 用法；auto_error=False 仅保留本项目原401响应，由 principal 拒绝缺失凭据。tests/test_api.py 的 OpenAPI 契约测试先失败后通过，未新增OAuth登录端点或改变Java签发边界。

## 1.1.0 文档事件

`document_events.py`、`store.py#create`、`bootstrap.py#worker` 参考 Dify 固定提交 `api/tasks/document_indexing_task.py#_document_indexing` 的持久阶段、redis-py `tests/test_transactions.py` 的 WATCH/MULTI 与 RabbitMQ `python/worker.py` 的处理后 ACK。对 Java 标准 Fernet Token 解密后按 Pydantic schema 校验、绑定事件 ID；固定任务 ID 的创建与加密委托凭据同事务，重放不覆盖已有结果或续授权。worker 校验原始 RS256 JWT、issuer/audience/access/expiry 和任务用户，过期进入 authentication_required。未迁入 Celery/SQLAlchemy，也不以队列身份绕过最终用户权限。

`knowledge.py#sync` 参考 Dify QdrantVector 的过滤/删除和索引任务从当前资源取数；调用 Java metadata 重新授权，deleted 只删除当前用户/知识库/文档向量，不读取已删除正文；迟到事件同步 Java 当前内容版本。`tests/test_document_events.py` 验证篡改/重放/错配/过期，`tests/test_knowledge.py` 验证真实本地 Qdrant 的版本复用与删除隔离；模型为明确 fixture。实际 Java→RabbitMQ→Python 联调位于 docAI adapter tests。完整 Java 文件、迁移、配置映射见 docAI/docs/refactoring/document-events-reference-map.md。

任务/索引管理沿用 Dify `api/controllers/console/app/workflow_run.py#WorkflowRunDetailApi` 与 `api/controllers/console/datasets/datasets_document.py#DocumentIndexingStatusApi` 的受鉴权 HTTP 管理接口，不将它们注册为可递归触发自身的模型工具。相应能力已存在 api.py/knowledge_api.py；不新增平台或插件市场。

并发修复直接参考同一 Dify 提交 `api/services/knowledge/indexing/adapters/execution.py#_process_chunk` 和 `adapters/cleanup.py#delete_index_entries` 使用同一 Redis 所有权锁，以及 `api/services/knowledge/indexing/execution.py#DocumentIndexingService._run/_discard` 在来源删除后清除本次写入。适配：index/sync/delete 在同用户/知识库/文档 Redis 锁内读取并修改；写入后再次读取 Java metadata，版本/状态变化只删除本次点 ID 并明确失败，等待真实后续事件或用户重试。没有无限重试，没有持有 Java 数据库事务执行 embedding。tests/test_knowledge.py 两个真实竞态/版本变化用例先失败后通过。


## MCP 1.2.0 与可读性整理（2026-12-02）

已实际读取官方 `modelcontextprotocol/python-sdk@v2.3.0`：
- [docs_src/client_transports/tutorial004.py](https://github.com/modelcontextprotocol/python-sdk/blob/v2.3.0/docs_src/client_transports/tutorial004.py)：Client/StdioServerParameters 与 async with。
- [examples/servers/simple-tool/mcp_simple_tool/server.py](https://github.com/modelcontextprotocol/python-sdk/blob/v2.3.0/examples/servers/simple-tool/mcp_simple_tool/server.py)：Server 回调、ListToolsResult/CallToolResult、stdio_server 与 anyio.run。
- [src/mcp/server/lowlevel/server.py](https://github.com/modelcontextprotocol/python-sdk/blob/v2.3.0/src/mcp/server/lowlevel/server.py)：构造器注册 on_list_tools/on_call_tool。
- Dify `api/core/tools/mcp_tool/tool.py#MCPTool._invoke`、`provider.py#MCPToolProviderController`：把协议工具适配回既有工具目录和调用结果；保留业务授权。

| 本次文件 | 参考什么 / 如何适配 | 不采用什么及原因 |
| --- | --- | --- |
| src/learning_agent/mcp_transport.py | 上述官方 stdio Client/Server；AnyIO BlockingPortal 同步桥；现有 auth/tools 校验；Fernet 委托上下文绑定任务、用户；SDK _meta 传步骤/知识库 ID | 不手写 JSON-RPC，不引入公开 HTTP MCP/OAuth，不接受动态服务器命令；业务仅需本地可信工具进程 |
| src/learning_agent/bootstrap.py | 原 Dify Settings/资源装配与 SDK stdio 生命周期；抽出 catalog_components，不让工具进程递归初始化运行时；相同服务 URL 复用 HTTP 池 | 不为 MCP 再建队列/检查点实例，不保留直接执行业务工具的生产 fallback |
| src/learning_agent/runtime.py | 原 LangGraph plan-and-execute / interrupt / Command；通过注入执行器发现、调用 MCP 工具；审批、结果引用和幂等状态不迁移 | user.ask 留宿主，否则子进程无法暂停宿主检查点；直接 registry 注入只用于独立单元测试 |
| src/learning_agent/schemas.py | 原 Dify 工具实体和现有接口契约；解释权限/幂等含义；保留已发布 timeout/retry_policy 目录字段的兼容输出 | 不把兼容元数据视为实际运行控制；实际 HTTP 超时和 READ 有界重规划继续由实现管理 |
| src/learning_agent/auth.py、tools.py、store.py、queue.py、knowledge.py、model.py | 沿用本表原逐文件上游；解释 JWT 边界、审批绑定、取消、投递、索引过滤/版本与读取结果的用途 | 不删除真实权限检查、锁、补偿或失败记录，不逐行翻译语法 |
| src/learning_agent/api.py、knowledge_api.py、document_events.py、observability.py、settings.py | 原逐文件映射不变；按 Dify api/.ruff.toml 整理导入和格式，移除静态确认未使用的导入 | 不增加抽象或更改接口/状态协议 |
| tests/mcp_fixture.py、tests/test_mcp_transport.py | SDK simple-tool 实际进程调用；真实 RSA/JWT，Fakeredis/InMemorySaver 的原运行时测试方式；覆盖发现/调用、服务端拒绝、并发用户、补输入及审批恢复 | 确定性业务/模型替身，无在线模型质量结论；生产从不加载测试工具目录 |
| tests/test_api.py、test_approval_binding.py、test_bootstrap.py、test_document_events.py、test_http_model.py、test_knowledge.py、test_observability.py、test_redis_persistence.py、test_runtime.py | 上表原测试来源；仅整理导入与展开密集语句，随 Core 原样交付 | 不另保留 tests/core 的相同测试副本 |
| pyproject.toml、requirements-tested.txt、README.md | SDK 固定 mcp==2.3.0 及实际依赖闭包；源码分发和本机实际执行命令 | 不随源码额外交付旧版 wheel；Windows 专属 pywin32 带平台标记 |

MCPToolError 将工具失败转为标准 isError/structuredContent，宿主只对既有 READ、网络超时/上游 5xx 场景作有界重规划。写失败仍保留原幂等/对账边界。可信宿主负责审批，工具服务端独立检查签名、权限和参数；此实现不应直接改为公开 HTTP 监听。

依赖清理：原 requirements-telemetry.txt 的六个版本已全部存在于 requirements-tested.txt，移除重复文件与 Docker 重复安装层；运行时仍包含并验证原 OTLP 导出器。


最终审查修复：MCPError 使用官方 SDK 的 src/mcp/shared/exceptions.py（MCPError/ErrorData 公开接口），在调用业务 handler 前单独认证；标准协议错误 data 标记 authentication_required 与 tool_dispatched=false。宿主仅对此已证明未派发的失败释放本次写入标记并暂停任务；实际派发后结果未知仍保留 started。SDK async task group 关闭时会包装宿主异常，因此 session 先正常关闭传输再原样重抛宿主异常，不吞错误。令牌在发现/规划阶段过期的实际 stdio 用例与已审批写入恢复均从失败到通过。

源码分发 .gitattributes 参考 git/git 的 .gitattributes 中 text eol=lf（https://github.com/git/git/blob/master/.gitattributes）；交付源码先规范为 LF，再计算摘要，Git 对象字节逐文件验证。原 Windows 字节摘要验证发现 46 处不匹配，修复后为 0。
