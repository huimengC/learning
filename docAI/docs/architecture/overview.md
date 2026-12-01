# 按用户方案落实的边界

Java 负责业务数据、资源授权和事务；本项目 agent-service 负责 Python FastAPI/LangGraph 编排、任务、审批与工具调用。共享 Core 是可构建的公共包，各服务携带固定 wheel，运行时互不依赖。API 与 worker 分进程，任务/事件/检查点存 Redis，写工具审批绑定用户、任务、工具和完整参数摘要，业务服务再次鉴权。

hm 保留模块化单体、Caffeine/Redis/MySQL 查询链、Bloom 和缓存 Outbox，Lua/Streams 秒杀订单与补偿；docAI 保留用户/文件/文档/普通 AI Java 微服务，Agent 旧 Java 编排已清除，知识库在 Python/Qdrant，Vue 通过 Gateway 调用。文件/文档存储跨资源一致性采用用户方案允许的持久意图/Outbox/Saga，未引入 Seata 或替代业务框架。

这是当前实现说明；没有新增方案外的目标架构、业务模块或后端平台。工具列表由实际注册定义生成，HTTP 契约由实际 FastAPI routes 导出。具体实现、取舍和限制以参考映射、测试报告和恢复手册为准。
