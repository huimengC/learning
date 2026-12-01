# Agent 故障恢复

1. 用原 runId 查询 GET /api/v1/agent/runs/{runId}，不要重新提交同一写任务。queued 表示已接受；Redis dispatch:pending 与 dispatch-entry 记录待投递和失败次数，API 重启后后台继续投递，broker 确认后才移除。确认 Redis/队列/worker 的同一项目 namespace 与配置。
2. input_required 通过原任务 resume 提供 input；action_required 只提交冻结审批 token 和 approved，不能改目标实参。错误用户、错误摘要、过期和重放都会被拒绝。取消阻止后续步骤，不回滚已完成业务效果。
3. authentication_required 用新用户令牌调用原任务 reauthorize。API/worker 的公钥、issuer、audience 必须一致；不要把令牌写入提示词或日志。TOKEN_VAULT_KEY 丢失时无法恢复加密委托，需要用户重新授权，不能绕过身份。
4. RabbitMQ 使用持久 quorum 队列、发布确认和手动ACK；进程中断的未ACK消息重投。Redis Streams 使用 Consumer Group 和 XAUTOCLAIM 恢复超时Pending。先恢复相同 Redis checkpoint/队列，再启动 worker，保留任务锁和业务幂等 key；不要随意清空 pending、approval 或 effect 状态。
5. 非幂等写操作若记录 uncertain outcome，先查 Java 业务结果及 Idempotency-Key，再决定人工补偿。不能删 effect=started 盲目重复写入。已完成工具结果在最终模型失败后仍可查询。
6. docAI 知识库故障先查 Java 权限/文档版本、Qdrant collection 和模型维度；不能用无过滤向量检索替代权限失败。重新索引只读 Java 真实正文，索引版本复核后再检索。

本轮仅做离线模型测试；生产队列长时间故障、远端向量库容量与模型质量需在有配置环境验收。不要将临时测试凭据、容器或 namespace 用于业务。

文档事件故障：先查 document_index_event delivered/attempts/last_error/next_attempt_at。RabbitMQ confirm 与不可路由错误会保留记录，恢复相同队列/密钥后调度继续；不能手工标记已投递。队列名默认 docAI.agent.runs.v1，Java 与 Python 必须一致。已消费事件任务 ID 为 agent-event-加去横线的eventId，可用本人 runs/jobs API 查询。JWT过期重新授权原任务，索引失败用 knowledge/jobs/{job_id}/retry；空文档不伪造索引。来源并发变化会清除本次写入并失败，等待后续事件或使用真实新版本重试。事件保留委托凭据的加密载荷，未处理完前不要丢失/轮换Fernet key。
