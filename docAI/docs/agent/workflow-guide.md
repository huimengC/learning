# 实际工作流与恢复

API 接受任务后写 Redis 状态、加密用户令牌和投递意图，后台 dispatcher 在 broker 恢复后继续投递。Worker 从相同 Redis/队列取得任务，验证用户 RS256 access JWT，再执行 LangGraph 的计划、工具、观测结果和回答。每次工具调用仍由 Java 验证用户、服务身份及资源权限。实现参考与取舍见 [Python 映射](../refactoring/python-agent-reference-map.md) 和 [Core 逐文件映射](../../agent-service/REFERENCE_MAPPING.md)。

`queued → running → success/failed` 是正常生命周期。缺参数进入 `input_required`，通过原 run 的 resume 传 input；有写审批进入 `action_required`，只能对被冻结的参数提交 token/approved。错误、过期、跨用户或重放审批返回冲突，不执行写操作。令牌过期进入 `authentication_required`，使用新令牌 reauthorize 原 run；cancel 保留已完成结果并停止后续动作，不宣称回滚业务提交。SSE 用 Last-Event-ID 恢复事件读取，不重新创建任务。

docAI 文档 CRUD/版本恢复同事务写加密索引事件。Python 按事件 ID 去重，读取 Java 当前版本；删除时只读授权 metadata，不取已删除对象。索引任务保存在普通任务存储，原 runId 可以查状态、失败重试或重新授权。并发 index/sync/delete 共享同文档 Redis 锁，来源变化会清理本次写入并失败，真实后续事件再同步。空文档无可索引内容时明确失败。自动事件默认同步操作者的 `default` 知识库；其他知识库通过显式索引 API 管理。

任务和索引管理采用 Dify 实际控制器的 HTTP API 边界，不作为可递归调用的模型工具。接口见 [生成的 OpenAPI](../api/agent-openapi.json)，对应原建议工具名的说明见 [工具目录](tool-catalog.md)。没有模型配置时只运行离线 fixture 验证，不产生伪造回答。

新增简历模拟面试使用Dify官方面试模板的角色/上下文方式，仍在本项目Python服务运行。独立interview状态/历史/索引与通用聊天隔离；每轮重查Java简历权限，题号防重复，状态与历史同事务提交，过期锁的旧回答不能覆盖最终报告。使用入口与工具见[面试指南](interview-guide.md)。知识问答保留可信检索来源并单独展示，模型生成的编号不能创建新来源记录。
