# 本地重构执行记录（2026-11-30）

> 2026-12-02：当前 Java 基线已按新要求调整为 17；下文早期 Java 21 记录为历史。见 [Java 17 迁移记录](java17-migration-20261202.md)。

最新补正：文件/文档默认桶统一到minio.bucket-name（MINIO_BUCKET_NAME，默认document），移除FILE_STORAGE_BUCKET和重复权限映射，AI兼容配置同步。33项聚焦检查与全模块打包通过；见 [参考与验证](unified-bucket-20261201.md)。

最新文件/文档合并已按用户要求落实到document-service（8084），独立file模块/部署及文档→文件Feign调用已移除。37项聚焦Java和21项Agent工具检查通过，统一服务真实上传/导入/版本/权限、SockJS200及WebSocket101通过；未跑全面测试。详见 [合并记录与逐文件映射](file-document-merge-20261201.md)。

最新代码精简复核：删除无调用工具与旧前端函数，文件/文档共用桶权限实现，合并重复BCrypt Bean，展开Python难读逻辑。按用户要求仅构建与启动冒烟；Java、Vue构建成功，五个Java服务及Python API/worker实际启动，网关登录/文件上传/文档导入验证通过。[逐文件映射与证据](simplification-20261201.md)。以下测试数量均为此前执行记录，本轮未重跑全面测试。

## 最新增量：2026-12-01 docAI Agent增强

已按用户补充范围完成文档操作/版本/协作、知识库回答与编号引用、上传简历模拟面试。新增14个文档工具和5个面试工具，默认37项工具、启用知识库39项；面试沿用本项目Python服务，独立受鉴权API、Redis状态和Vue页面。评论接口认证用户/文档归属及Boot4 cache启动依赖一并修复。逐文件实际GitHub参考、适配及未采用部分见 [本轮映射](agent-enrichment-20261201.md)。

本轮最终Java122通过；随包Python75通过/专用联调2跳过，新增真实Java工具联调另行启用后1通过；Node7、浏览器7、构建成功。五个Java镜像和docAI Agent镜像已重建。面试历史旁路和过期锁覆盖问题均先复现后修复并经只读审查复核。详见 [测试报告](../testing/test-report.md) 与 verification.json。

hm-dianping及共享Core源码本轮未修改；仍仅本地交付，没有上传GitHub、合并main或生产部署。用户选择的在线模型/远端检索验收限制继续保留。下文为既有重构历史记录，其中旧数量不代表本轮最终结果。

本记录按用户原方案跟踪执行结果；原文保存在 user-provided-plan.txt。后续“以实际检索为准”和“旧 Java Agent 可以直接清除”指示已应用。只修改本机，没有上传 GitHub、部署生产或改写现有业务数据。

## 当前已实现

- 两个项目均迁移 Java 21 / Spring Boot 4.0.10；docAI Cloud 2025.1.5 / Alibaba 2025.1.0.0。原始 Git 基线保留，当前分支 refactor/user-plan-20261129。
- docAI 外置 RSA、独立 access/refresh 令牌、精确公开端点、服务自身认证、资源权限、内部服务双身份、协作 WebSocket CONNECT/订阅授权；Feign 限时、无通用重试、无认证头日志。
- hm Caffeine L1、版本化 Redis L2、Redisson Bloom、事务 Outbox 失效、预热/指标；订单 Lua 原子预订、事务/唯一键、Stream Pending 恢复、幂等、补偿/DLQ/对账；新增活动库存也使用持久 Outbox 发布。
- 两套 Python FastAPI/LangGraph 服务、工具权限/审批/输入续接/取消、Redis 检查点和加密委托令牌。每项目已携带 Core wheel、约束和测试，能独立构建镜像。docAI RabbitMQ、hm Redis Streams。
- docAI Qdrant dense+sparse/RRF、章节/固定/语义分段、Jina 重排接口、内容版本复用、Java 权限复核；没有伪造索引/回答。
- 旧 Java Agent 编排/RAG/会话组件共 37 个文件已物理删除；清理 Spring AI 依赖，保留普通 Java 文本与文件业务接口。
- 文件服务上传/合并/复制、删除已有持久存储意图与 Outbox：数据库失败可清理孤立对象，确认 RabbitMQ ACK 且可路由后才标记投递成功。
- Vue SSE/原任务续接/冻结参数审批已接入三个入口；删除模拟结果与用户 ID 兜底，Vite 统一经 Gateway。浏览器测试 4 项通过。

## 最近验证证据

日志集中在 E:/refactor-evidence/。hm Java 最终 55 项通过（真实隔离 MySQL/Redis），docAI 全模块测试及打包通过（启用文件数据库和实际 RabbitMQ 测试）；具体数量以 test-report.md 和 Maven XML 为准。Core 更新后 41 项离线测试通过，包含真实 RedisSaver。两套服务打包测试及镜像随变更重跑。

真实隔离 HTTP 已验证 hm Java→Python 工具鉴权/审批、Java 21 Gateway→Python 认证与路由。测试替身只提供确定性模型/故障，不冒充在线模型。用户选择暂不配置凭据：在线 LLM、embedding/rerank 质量和生产性能尚未验证，不再索取密钥。

## 交付状态与未配置环境的验收边界

阶段 0–4 的核心实现已落地。阶段5–7已补齐文档MinIO一致性、Nacos/Sentinel、OTLP导出与运行文档；文档事件自动索引链已落地并完成真实 Java/RabbitMQ/Python 联调；管理能力按 Dify 实际控制器映射为受鉴权 API，详见事件映射。生产模型/远端向量库质量与全套监控部署未验收。分片上传重启续传和完整插件市场不是本轮已实现能力，不对外宣称支持。

本轮补齐的 CI 包含真实中间件 Java 测试、独立 Python 安装包测试和 docAI 浏览器测试，未推送或执行 GitHub Actions。Java21与两套Python独立镜像已构建，真实Gateway→Python容器鉴权/路由通过。

## 回滚与数据边界

docAI 基线 4d707b297f959eda3541d4c8adfe031cd97267bb；hm 基线 a129c68147419d7d64f0c18fec7e9f021e07026f。使用增量 SQL，未在现有业务库自动执行。按对应运行手册停消费者/检查未完成事务后回退应用；不能把 Redis 秒杀初始库存直接覆盖到运行中的活动。RSA 变更会使旧令牌失效，旧 Java Agent 可从 Git 历史恢复，不保留运行时双编排。

## 2026-12-01 本地离线交付收尾

用户授权范围内的本地实现、独立包、配置、接口文档和离线验证已完成。docAI Java112、hm Java55；共享Core41，不重复累计。两套随包测试各42通过/专用联调1跳过，docAI专用事件联调另行启用后1通过。最终结果与限制见 testing/test-report.md 和 verification.json。线上模型、远端检索质量、生产压测及整个监控部署依照用户暂不配置决定保留为环境验收限制，不称已验证。

最终只读审查识别并修复默认queue不匹配、旧wheel未同步和恢复/删除索引竞态；最后一项有先失败后通过的回归证据。审查代理后续因额度中断，主执行器继续核对安全、测试、文档和部署配置。未合并main、未推送GitHub。
