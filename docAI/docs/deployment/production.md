# 部署、升级与回滚

文件与文档已合并为document-service（8084），移除独立file部署；切换前处理旧实例进行中的上传与未投递Outbox，再切换网关/Agent并停止旧file实例。表名和既有对象key不变，配置/迁移路径见 [统一服务说明](unified-document-service.md)。

当前版本的构建和启动命令见 [本地运行](local-development.md)，真实验证范围见 [测试报告](../testing/test-report.md)。本文件记录当前代码部署要求，不宣称已经在生产环境运行。

Java 21、Boot 4.0.10、Cloud 2025.1.5、Alibaba 2025.1.0.0 使用本项目构建的镜像。配置外置 RSA、公钥只读挂载到验签端，私钥仅用户服务可见；部署环境中设置服务间令牌、数据库/存储/Nacos 凭据。使用原有网络、节点约束和 TLS 入口。原 Nacos2.2/MySQL 部署的升级必须依据现场版本处理，不用本次空白测试实例覆盖现有配置。

先备份业务库，执行 file/document 的增量迁移，再发布应用；不能对存量库执行全量初始化。启用文档事件前执行 `V20261130_03__document_index_events.sql`，生产者 `DOC_AI_AGENT_TOKEN_VAULT_KEY` 与 Python `TOKEN_VAULT_KEY` 一致，生产者 queue 与 Python `QUEUE_NAME` 一致。先配置实际 RabbitMQ、Qdrant、embedding/rerank，再启用两端知识库能力与文档事件开关。Redis8 checkpoint/AOF、RabbitMQ quorum、Qdrant 均使用独立持久卷和项目隔离。

Agent API/worker 使用相同 Core wheel、配置、Fernet key、Redis namespace。升级时先停止接收新任务，处理或保留待执行 run、审批、dispatch/outbox 和 broker Pending，再滚动替换 worker/API。禁止清空 Redis 来“修复”恢复问题。回退前检查新版本任务是否已写业务副作用；取消不能撤销已提交写入。RSA 轮换后安排重新登录，Fernet 轮换前处理旧加密任务/事件。

文档事件回滚先关闭 Java 事件开关并停止相关消费者，保留未投递 outbox 和密钥；不要删除迁移表或直接回滚已执行业务数据。旧 Java Agent 仅保存在 Git 历史，运行时不保留双编排。基础 Git 提交与各阶段提交见 refactoring/progress.md。

线上模型/语料质量、远端 Qdrant、容量/故障压测、Collector/Grafana 整体部署需在有配置的目标环境验收；本轮用户选择不配置在线凭据。现有 Swarm 监控与 Agent OTLP 接入是不同入口，实际 exporter/指标和限制见运行文档。没有预设生产吞吐或 SLO 数字。
