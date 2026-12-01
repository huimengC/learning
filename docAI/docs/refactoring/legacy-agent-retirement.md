# 旧 Java Agent 清理记录

用户明确允许直接清除旧 Java Agent。本轮删除下列 37 个旧实现/页面/专属测试文件。普通文本所需的 ChatService、PromptEngineeringService、模型适配器、文件恢复/版本业务 API 与 AIOps 仍保留。

- `ai-service/src/main/java/com/javaee/aiservice/agent/KnowledgeIndexAgent.java`
- `ai-service/src/main/java/com/javaee/aiservice/agent/KnowledgeIndexJob.java`
- `ai-service/src/main/java/com/javaee/aiservice/agent/KnowledgeIndexStatus.java`
- `ai-service/src/main/java/com/javaee/aiservice/agent/execution/AgentExecutionService.java`
- `ai-service/src/main/java/com/javaee/aiservice/agent/execution/approval/AgentApprovalService.java`
- `ai-service/src/main/java/com/javaee/aiservice/agent/execution/event/AgentProgressBroadcaster.java`
- `ai-service/src/main/java/com/javaee/aiservice/agent/execution/event/AgentProgressEvent.java`
- `ai-service/src/main/java/com/javaee/aiservice/agent/execution/model/AgentExecutionRequest.java`
- `ai-service/src/main/java/com/javaee/aiservice/agent/execution/model/AgentPlanStep.java`
- `ai-service/src/main/java/com/javaee/aiservice/agent/execution/model/AgentStepStatus.java`
- `ai-service/src/main/java/com/javaee/aiservice/agent/execution/model/AgentToolResult.java`
- `ai-service/src/main/java/com/javaee/aiservice/agent/execution/reflection/AgentReflection.java`
- `ai-service/src/main/java/com/javaee/aiservice/agent/execution/reflection/AgentReflectionService.java`
- `ai-service/src/main/java/com/javaee/aiservice/agent/execution/task/AgentTaskRegistry.java`
- `ai-service/src/main/java/com/javaee/aiservice/agent/execution/tool/AgentToolDefinition.java`
- `ai-service/src/main/java/com/javaee/aiservice/agent/execution/tool/AgentToolParameterDefinition.java`
- `ai-service/src/main/java/com/javaee/aiservice/agent/execution/tool/AgentToolRegistry.java`
- `ai-service/src/main/java/com/javaee/aiservice/config/AgentWebSocketConfig.java`
- `ai-service/src/main/java/com/javaee/aiservice/config/SegmentConfig.java`
- `ai-service/src/main/java/com/javaee/aiservice/controller/AgentController.java`
- `ai-service/src/main/java/com/javaee/aiservice/controller/RagController.java`
- `ai-service/src/main/java/com/javaee/aiservice/conversation/ContextManager.java`
- `ai-service/src/main/java/com/javaee/aiservice/conversation/ConversationManager.java`
- `ai-service/src/main/java/com/javaee/aiservice/rag/ChapterSegmentStrategy.java`
- `ai-service/src/main/java/com/javaee/aiservice/rag/DocumentSegmenter.java`
- `ai-service/src/main/java/com/javaee/aiservice/rag/DocumentVectorizer.java`
- `ai-service/src/main/java/com/javaee/aiservice/rag/FixedLengthSegmentStrategy.java`
- `ai-service/src/main/java/com/javaee/aiservice/rag/KnowledgeBase.java`
- `ai-service/src/main/java/com/javaee/aiservice/rag/Reranker.java`
- `ai-service/src/main/java/com/javaee/aiservice/rag/SegmentStrategy.java`
- `ai-service/src/main/java/com/javaee/aiservice/rag/SemanticSegmentStrategy.java`
- `ai-service/src/main/java/com/javaee/aiservice/rag/VectorStore.java`
- `ai-service/src/main/resources/static/agent-workbench.html`
- `ai-service/src/test/java/com/javaee/aiservice/agent/KnowledgeIndexAgentTest.java`
- `ai-service/src/test/java/com/javaee/aiservice/agent/execution/AgentExecutionServiceTest.java`
- `ai-service/src/test/java/com/javaee/aiservice/controller/AgentControllerTest.java`
- `ai-service/src/test/java/com/javaee/aiservice/rag/DocumentSegmenterTest.java`

原实现可从本地 Git 基线及前序提交追溯，不在运行时保留第二套编排。共享 Python Core 及两个项目 catalog 替代 Agent 执行、输入续接、审批、任务/对话持久化和 RAG。四个旧组件专属测试随组件一起删除，不计入新通过数量；Python 替代实现使用独立测试验证。清理前的 LegacyAgentRetirementTest 已真实失败，去掉组件注册后通过；物理删除后必须用 clean 构建验证，避免 target 中残留 class 掩盖引用缺口。

附带调整：AsyncAIController 删除 Java Agent 提交端点；AsyncAIJobListener 对历史 agent 消息明确标记失败，提示通过 Gateway 重提，不再从队列载荷伪造用户身份。普通文本队列处理另有保留能力测试。Gateway 删除旧全局 Agent WebSocket 路由，Vue 使用带 Bearer 的任务 SSE；清除 AI 服务的旧对话/向量配置、HNSW/WebSocket 依赖与旧页面白名单。文档协同 WebSocket 属于 document-service，仍保留。

参考边界：用户提供方案的 Java/Python 职责表；Dify ToolManager/工具实体和 LangGraph 运行时实际源码（见 python-agent-reference-map.md）；RabbitMQ 官方 worker 手动确认的明确失败契约。这里是删除旧职责，未另行设计替代架构。

