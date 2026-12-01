# Python 到 Java 的实际接口

文件与文档共用document-service（8084），`/api/files/**`和`/api/documents/**`由同一进程提供。Java内部导入不再走FileServiceClient；Python仅使用DOCUMENT_BASE_URL。实际统一Java接口见 [OpenAPI](document-file-openapi.json)。

来源为 `agent-service/app/tools/catalog.py`、Java `DocumentController`、`JwtAuthenticationFilter` 与现存 AI/File 控制器，不创建新的业务 API。工具调用同时发送 `Authorization: Bearer <用户access JWT>` 和 `X-Service-Token: <JAVA_SERVICE_TOKEN>`，后者必须与 Java `DOC_AI_AGENT_SERVICE_TOKEN` 匹配；身份、用户资源权限分别验证。`X-Trace-Id` 为 runId，`Idempotency-Key` 为 runId:stepId。Python 不直接读业务 MySQL，也不将令牌放入模型上下文。

| Java 路径 | 方法 | 参数/用途 |
| --- | --- | --- |
| `/api/documents/search` | GET | keyword/category；仅可访问文档 |
| `/api/documents/{documentId}` | GET | 资源授权后的真实正文/版本 |
| `/api/documents/{documentId}/metadata` | GET | 资源授权后的元数据/状态/版本，不访问 MinIO 正文；删除索引使用此接口 |
| `/api/documents/{documentId}/versions` | GET | 历史版本 |
| `/api/documents/{documentId}` | DELETE | 需写权限；Python 工具先审批 |
| `/api/files/{fileId}` | DELETE | 文件资源授权；Python 工具先审批 |
| `/api/ai/summarize`、`/api/ai/analyze`、`/api/ai/keywords` | POST | content 及可选长度/数量；普通 Java 文本能力 |
| `/api/ai/download/url` | GET | objectName/bucketName；Java 校验存储资源 |
| `/api/ai/files/restore` | POST | recycleId 及可选 bucketName/newObjectName；管理员审批 |
| `/api/ai/files/versions` | GET | objectName/bucketName |
| `/api/ai/files/versions/switch` | POST | objectName/targetVersionId/bucketName；管理员审批 |
| `/api/ai/recycle-bin` | GET | bucketName；资源权限 |

响应沿 Java `Result`：`code=200` 时取 data；HTTP 错误或非200业务 code 显式抛错。普通调用连接2秒、读取5秒、禁自动重定向；没有无依据重试写请求或把失败伪装结果。业务实体和精确参数 schema 以实际控制器、DTO、OpenAPI 及工具目录为准。

## 本轮增加的工具绑定

| Java接口 | 对应工具/行为 |
| --- | --- |
| POST `/api/documents` | document.create；title及可选fileId/category/tags，导入内容仍由Java从已授权文件读取 |
| PUT `/api/documents/{documentId}` | document.metadata.update；仅开放title/category/tags/changeLog，不允许通过该工具提交content |
| POST `/api/documents/{documentId}/restore/{versionNumber}` | document.version.restore；原Java事务保存/恢复历史正文，继续发布文档事件 |
| GET/POST `/api/documents/{documentId}/comments` | 评论列表/创建，create可带parentId回复同文档评论 |
| GET/DELETE `/api/documents/{documentId}/comments/{commentId}` | 评论详情/删除；读写权限、路径归属及删除作者分别检查 |
| GET `/api/documents/{documentId}/comments/{commentId}/replies` | 查询同文档评论回复 |
| GET/POST `/api/documents/{documentId}/annotations` | 批注列表/创建；位置使用原DTO行号/偏移 |
| GET/PUT/DELETE `/api/documents/{documentId}/annotations/{annotationId}` | 批注详情/修改/删除，沿用原文档权限和批注作者规则 |
| GET `/api/documents/{documentId}/annotations/line/{lineNumber}` | 按行查询批注 |

上述业务写工具均先执行现有冻结审批。模拟面试的简历由document.get授权读取，面试不直接写Java简历正文；上传仍为POST /api/files/upload，返回fileId后才导入文档。新Python面试API见agent-openapi.json。

## 文档事件合同

文档创建、更新、删除和版本恢复成功提交时，同事务写 `document_index_event`。定时投递使用默认 `docAI.agent.runs.v1` quorum queue，消息持久化、messageId=eventId、mandatory + broker confirm。未确认或不可路由保持未投递状态并记录尝试。

外层 JSON 仅有 `type=document.changed.v1`、eventId、encryptedPayload。Fernet 加密内层含 eventId/userId/documentId/version/knowledgeBaseId/bearer；userId 为已认证操作者，不能由客户端指定。Java `DOC_AI_AGENT_TOKEN_VAULT_KEY` 与 Python `TOKEN_VAULT_KEY` 必须相同。worker 解密、绑定事件 ID、校验原用户 JWT 后执行；过期任务暂停等待用户重新授权。重复投递不覆盖既有结果或新的授权凭据。

默认事件知识库为 `default`、用户为触发修改的操作者。人工索引的其他知识库由显式 API 管理。索引始终回查 Java 当前版本；删除仅清理该用户/知识库/文档。索引、事件同步和删除共用 Redis 所有权锁；写入后来源版本改变只清理本次点并标记失败。对应测试和上游文件见 [事件映射](../refactoring/document-events-reference-map.md)。
