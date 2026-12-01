# 文档事件自动索引：实际参考与适配

实施前读取 Dify `3358a6858e1220c50809f8bfbf4b85fbd01cb500` 的 `api/tasks/document_indexing_task.py#_document_indexing`：先持久化状态，再在数据库锁外执行索引，失败可见。RabbitMQ 使用实际教程 `rabbitmq/rabbitmq-tutorials/python/worker.py`、`new_task.py` 的持久消息、quorum、手动 ACK。Outbox 复用已读取 gruelbox/transaction-outbox 的 `transactionoutbox-core/src/main/java/com/gruelbox/transactionoutbox/{DefaultPersistor,TransactionOutboxImpl}.java#save/lock/processNowInternal/updateAttemptCount`，并沿用 yudao RabbitMQ 的确认后完成模式。没有用模型生成结果替代真正索引。

| 本项目文件 | 实际实现参考 | 必要适配 | 未采用与原因 |
| --- | --- | --- | --- |
| `document-service/.../storage/DocumentIndexEvents.java` | 上述事务 Outbox；l0s/fernet-java8 `fernet-java8/src/main/java/com/macasaet/fernet/{Key,Token}.java#generate/serialise` | 文档 CRUD 同事务落事件，异步 FOR UPDATE SKIP LOCKED、mandatory + broker confirm；原用户 JWT 和事件身份整体 Fernet 加密；固定 actor 为已认证操作者 | 不传 owner 冒充操作者，不以服务令牌代替用户；不自编加密算法，不迁入 Celery/SQLAlchemy |
| `document-service/pom.xml` | 上述真实 Java Fernet API 与 Maven Central 1.5.0 POM | 引入官方实现，明确校验标准 32 字节 Fernet 密钥；与 Python cryptography 实测互通 | 不采用未发布的 master snapshot |
| `document-service/.../config/RabbitMQConfig.java`、`application.yml` | RabbitMQ 教程与本项目已有 queue Bean/@Value 配置 | 条件声明共享 quorum 队列，显式启用、外部 key、独立 queue；相关发布确认 | 不在 HTTP 请求内阻塞发布，不无条件依赖在线模型 |
| `document-service/.../service/{DocumentService.java,impl/DocumentServiceImpl.java}`、`controller/DocumentController.java` | Dify `api/controllers/console/datasets/datasets_document.py#DocumentApi` 的 metadata 模式；现有 Java assertCanRead/Result | 新增受资源授权的 metadata 只读接口；create/update/delete/restore 同事务 enqueue | 元数据读取不获取已删除 MinIO 正文，不绕过现有资源权限 |
| `document-service/.../resources/db/migration/V20261130_03__document_index_events.sql`、`document.sql` | transaction-outbox DefaultPersistor 的持久请求/重试列与本项目前两次增量迁移 | 增量表、投递状态、尝试次数/时间/错误；全新库脚本同步 | 不改旧业务数据、不自动执行存量库迁移 |
| `document-service/.../service/DocumentIndexEventIntegrationTest.java`、`DocumentServiceImplTest.java` | transaction-outbox 回滚/重投模式、RabbitMQ 真实 confirm；现有本项目存储集成测试 | 隔离 MySQL/RabbitMQ，回滚无事件、路由失败可重试、确认后稳定 ID、不泄露 JWT、key 契约 | 测试密钥仅 fixture，不能用于生产 |
| `agent-service/app/tools/catalog.py` | Dify ToolManager/HTTP Adapter、上述 metadata 实现 | document.metadata 与 KnowledgeService 的 metadata 分别走 Java 实际接口 | 不直接读 MySQL 或已删正文 |
| `python-agent-core/src/learning_agent/document_events.py`、`store.py`、`bootstrap.py` | Dify 索引阶段；redis-py `tests/test_transactions.py` 的 WATCH/MULTI；RabbitMQ worker | 解密严格 schema、事件 ID 绑定、固定任务 ID；任务和加密凭据同事务创建；验证真实 RS256 用户后才执行；重复事件不覆盖结果或重新授权凭据 | 不以可信队列替代 JWT 验证，不给过期用户伪造授权 |
| `python-agent-core/src/learning_agent/knowledge.py` | Dify QdrantVector 的过滤与删除、文档索引任务当前资源读取 | 迟到事件读取 Java 当前版本；删除事件用 metadata 授权后仅清理同用户/知识库/文档的向量 | 不把事件载荷当正文，不读取删除后的 MinIO 内容 |
| `python-agent-core/tests/test_document_events.py`、`test_knowledge.py`、本项目 `agent-service/tests/test_document_events_java_integration.py` | RabbitMQ 手动 ACK、Dify 任务状态、Qdrant 本地 fusion 测试与现有 hm Java HTTP fixture | 加密篡改/身份错配/过期/重放；真实 Java CRUD→MySQL→RabbitMQ→Python→本地 Qdrant | embedding/rerank 使用明确的确定性 fixture，不能作为在线质量或性能结论 |
| `.env.example`、`docker-compose-jwt.yml` | Dify 外部配置、Docker Compose 按服务注入已有模式 | key 只提供给文档事件生产者和对应 Python 服务；默认关闭，部署者显式配置 | 不写实际密钥，不在未配置模型时强行启用 |

`...` 均指对应模块的 `src/main/java/com/javaee/documentservice/`，测试指 `src/test/java/com/javaee/documentservice/`；共享 Core 全路径逐文件表见 `agent-service/REFERENCE_MAPPING.md`。

## 工具名称与管理 API 的裁定

按用户“以实际检索为准”，采用已经读取的 Dify `api/controllers/console/app/workflow_run.py#WorkflowRunListApi/WorkflowRunDetailApi` 和 `api/controllers/console/datasets/datasets_document.py#DocumentIndexingStatusApi` 的独立管理 API 方式。原建议的 `task.create/status` 对应 `/api/v1/agent/runs`、`/api/v1/agent/runs/{run_id}`；`knowledge.index/index.status` 对应 `/api/v1/knowledge/index`、`/api/ai/agent/knowledge/jobs/{job_id}`。它们不注册成允许模型递归创建自身任务的工具。目录仅列实际注册工具，接口能力与模型可调用工具明确区分；不是新增架构。

## 实测

默认事件队列已与 Python 示例统一为 `docAI.agent.runs.v1`。索引/删除并发采用 Dify 同提交 `api/services/knowledge/indexing/adapters/{execution,cleanup}.py` 实际 Redis lock，以及 `api/services/knowledge/indexing/execution.py#DocumentIndexingService._run/_discard` 的“来源变化后清理本次写入”模式。Java 修改在锁外继续进行，Python 写完再次检查 Java version/status，发生变化只删除本次 point IDs 并记录失败；不循环重试掩盖冲突。同文档人工 index、事件 sync、delete 使用同一个锁。两项竞态回归先失败后通过。生产 Redis lock 与现有运行时一致使用有界租期；长任务应按配置预算和运行手册处理。

Java 11 项定向测试通过，包含 4 项新 Outbox 集成用例；Core 39 项通过；真实 Java HTTP CRUD 事件链 1 项通过。日志 `E:/refactor-evidence/document-index-events-java-green.log`、`document-events-core-green.log`、`document-events-http-integration.log`。实际 Java Fernet→Python 解密报告 `java-python-event-interop.json`。完整项目最终数量以 test-report.md 为准。
