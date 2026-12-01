# Agent 权限与审批

用户身份只来自 Java 签发的 RSA access JWT，拒绝 refresh、错误签发者/受众及客户端 userId 冒充。工具输入按 JSONSchema 验证，工具目录按 scope/role 过滤，每次执行再次授权。写操作使用冻结实参和一次性审批；Java 负责最终资源权限，Python 不直接访问业务数据库。

委托 Bearer 加密保存在 Redis，不进入 LangGraph state、模型提示或 SSE。SSE/任务/对话均检查所有者。令牌过期必须重新授权原任务。工具失败会被记录，不伪造文档、订单、索引、关键词或完成结果。

前端编辑器用实际 Dify DOMPurify 模式清洗生成 HTML；PPT 脚本仅在无 same-origin 权限的 iframe 内运行，不能读取应用本地令牌。模型文本和工具参数不能扩大工具白名单/Java授权范围。
