# 工作流与状态

Java `/api/v1/agent/token` 用现有登录身份换取短期委托 JWT。Python 验签后创建本人任务，将加密用户令牌和投递意图持久化到 Redis；队列通知 worker，LangGraph 执行计划、授权工具、真实 Java 结果和回答。实际 HTTP 接口见 [OpenAPI](../api/agent-openapi.json) 与 [Java 契约](../api/agent-internal.md)。

参数不足进入 input_required，原任务 resume 补齐；写入工具进入 action_required，只能确认被冻结参数。输入续接不会消耗或跳过写审批。取消保留已有结果并停止后续执行。JWT 过期进入 authentication_required，用户用新的委托 JWT reauthorize 原任务，不能由后台伪造登录身份。

Redis8/RedisSaver 保留检查点；API dispatcher 在 broker 恢复后重投，worker XAUTOCLAIM 恢复 Stream Pending。业务反馈使用稳定 Idempotency-Key，未知写结果需先查询 Java，不能盲目重放。详细来源见本项目 Python 映射和 agent-service/REFERENCE_MAPPING.md；模型使用边界及离线验证见测试报告。
