# MCP 重构与代码整理执行记录（2026-12-02）

## 已实现的调用链

宿主 LangGraph 规划 → SDK Client `tools/list` → 原权限/参数检查 → 补输入及写审批 → SDK `tools/call` → 项目自己的 `app.mcp_server` → 原业务 handler → Java 二次授权或本地模型工具 → 标准 CallToolResult → 原结果/检查点持久化。

使用官方 Python SDK **mcp==2.3.0** 的 **stdio** 传输，每次任务执行或恢复启动一个工具进程，该次执行内复用连接，结束/中断后 SDK 关闭连接和子进程。每个并发任务的连接放在 ContextVar 中，用户身份、runId 不共享。`user.ask` 是宿主图的中断控制工具，仍在宿主执行。列表 HTTP 接口保留静态目录/权限元数据，规划时从 MCP 实际发现业务工具。

子进程仅接受由可信宿主通过 Fernet 加密委托的 Java access token，并每次调用重新验证签名、scope、role 和 JSON Schema。步骤 ID/知识库 ID 放在协议扩展 `_meta`，不会成为模型可改的身份字段。宿主继续承担写审批、一次性审批绑定、非幂等写入保护和取消。这里没有公开 MCP HTTP 端口，没有远程 OAuth/token passthrough，也不允许客户端提供命令或任意工具服务器。MCP 故障会失败，不切回直接业务调用。

## 全量清点与清理

基线跟踪文件清点：docAI 的 Java/Python/JS/Vue/TS/Lua/HTML 共 **375 文件、32,047 行**；hm-dianping 共 **115 文件、5,867 行**。扫描完整文件重复、跨文件至少 12 个有效行的连续重复片段、Java private 方法的全项目引用，再检查 Agent、任务/审批、知识库、文档存储、商户缓存/Bloom、秒杀和前端调用链。扫描未发现可直接删除的完整业务文件或无调用 private 方法；空 `__init__.py` 是包入口，保留。

实际清理：
- 将不可读旧 Core wheel 替换成 `agent-service/core/` 源码；原 `tests/core/` 移至 `core/tests/`，不保留相同测试的第二份副本；参考映射入口链接到源码中的唯一详细表。
- 合并已包含在 requirements-tested.txt 中的六项遥测版本，移除重复 requirements-telemetry.txt 及 Docker 重复安装层。
- 相同业务 URL 的 HTTP 客户端复用连接池，避免文件与文档合并后仍建立两个等价池。
- 明确 ToolDefinition.timeout/retry_policy 是兼容目录元数据；保留已发布字段，实际 HTTP timeout 与 READ 有界重规划继续由原实现控制。
- 展开密集 Python 单行分支和 Java 存储/订单语句，移除静态确认未使用的导入；注释解释状态游标、结果引用、审批摘要、锁/Outbox、索引版本和缓存回填版本。
- docAI 删除只打印日志的上传进度回调，编辑器统一 Blob 下载生命周期，去除重复的 append 分支和模型调试输出；下载桶使用返回元数据/服务端默认值，移除旧 doc-ai 硬编码。

两个项目各携带 Core 源码副本是独立部署所需，core-bundle.json 逐文件摘要用于核对；它们不是重复的运行路径。未合并不同业务的存储事务、缓存/秒杀补偿或权限边界。

## 实际参考与适配范围

先读取实际文件后实现，Core 全部源码/测试的逐文件来源见 `agent-service/core/REFERENCE_MAPPING.md`。本轮新增或修改适配文件如下：

| 本项目文件 | 参考实际源码 / 借鉴点 | 必要适配 / 未采用部分 |
| --- | --- | --- |
| agent-service/.gitattributes | git/git .gitattributes 的 text eol=lf；Core 源码与清单固定 LF，保证 Windows/Linux 摘要一致，不全仓变更其他文件行尾 |
| agent-service/app/mcp_server.py | modelcontextprotocol/python-sdk@v2.3.0 examples/servers/simple-tool/mcp_simple_tool/server.py | 调用现有项目目录和配置；不复制示例业务、不引入动态注册 |
| agent-service/tests/test_mcp_catalog.py | SDK stdio 示例、redis-developer/langgraph-redis RedisSaver、原 Java HTTP 契约测试 | 真实生产装配、MCP 子进程、Redis 检查点与本机 HTTP 测试端点；模型确定性替身，不宣称真实 Java/模型全链路验收 |
| agent-service/core/** | Core 逐文件参考表；官方 SDK Client/Server + 原 Dify 工具实体/注册、LangGraph 图及 Redis 事务 | 随项目分发可读源码与测试；核心变量/方法注释，不重写业务架构 |
| agent-service/pyproject.toml、requirements-tested.txt、Dockerfile、Dockerfile.dockerignore、.gitignore、core-bundle.json | SDK 安装声明；Dify api/Dockerfile 和原部署/忽略配置 | 固定 SDK、源码安装、避免 build/dist/venv 进入镜像；不引入完整 Dify 镜像/插件市场 |
| .github/workflows/maven-baseline.yml | 原 yudao-cloud Maven 工作流、Dify checkout 配置 | 安装源码、校验摘要、运行 core/tests；保留既有隔离服务，不扩大权限 |
| agent-service/README.md、REFERENCE_MAPPING.md、docs/deployment/local-development.md、本记录 | 已验证命令、实际实现、原运行文档 | 更新交付路径/协议边界；历史阶段记录保留历史含义，本记录覆盖旧 wheel 部署方式 |

新增 MCP 逻辑参考：
- [官方 stdio 客户端](https://github.com/modelcontextprotocol/python-sdk/blob/v2.3.0/docs_src/client_transports/tutorial004.py)
- [官方工具服务器](https://github.com/modelcontextprotocol/python-sdk/blob/v2.3.0/examples/servers/simple-tool/mcp_simple_tool/server.py)
- [官方 Server 注册实现](https://github.com/modelcontextprotocol/python-sdk/blob/v2.3.0/src/mcp/server/lowlevel/server.py)
- [Dify MCPTool](https://github.com/langgenius/dify/blob/3358a6858e1220c50809f8bfbf4b85fbd01cb500/api/core/tools/mcp_tool/tool.py) 与同目录 provider.py：协议结果适配回工具目录，保留业务边界；不复制平台租户管理和远程 SSO/OAuth。

## 验证与限制

已完成：两个 Java 项目 Maven `-DskipTests package` 成功；docAI 前端 7 个单元检查通过、Vite 构建成功。Python 使用专用 Redis 8.2.3（JSON/Search）进行离线验证，docAI **85 passed、2 skipped**，hm **51 passed、1 skipped**。包括真实 stdio 工具发现/调用、直接绕过宿主后服务端拒绝越权、并发用户隔离、补输入与写审批恢复、真实 RedisSaver，以及各项目实际 MCP 入口到本机 HTTP 测试端点。未启用的真实 Java 业务集成用例明确跳过；没有用户模型 Key，不验证在线问答/embedding/rerank 质量或生产吞吐。Qdrant 本地 payload 索引提示不影响离线逻辑检查。

Docker 构建尝试在依赖下载阶段约 15 分钟仍未完成，已停止本次构建；没有镜像成功的结论。两个项目已分别从 ./core . 源码安装成功，pip check 无依赖冲突。最终审查的三处阻断问题已修复，审查未列出保留不判断项。

## 执行清单

- [x] 官方 SDK 实际源码、例子、协议边界检索与固定版本。
- [x] stdio 测试先因缺少 MCP 层失败，再实现并通过。
- [x] 两项目接入，审批/续接/权限/业务失败语义保留。
- [x] 全量文件及调用扫描，核心路径可读性、注释与实际重复清理。
- [x] 可读源码交付、单一依赖清单与逐文件摘要。
- [x] 最终审查与修复验证；镜像构建限制已如实记录。
- [x] 发布材料与本地验证完成；发布目标为 learning/main，远端提交结果见最终交付回复。

### docAI 文件参考补充

| 文件 | 参考 / 适配与未采用部分 |
| --- | --- |
| agent-service/app/interview.py | 原 Dify 面试模板与 ConversationService、Redis WATCH/锁栅栏；只补方法职责注释，不改轮次/权限语义 |
| document-service/.../storage/DocumentStorageWorkflow.java、DocumentStorageOperations.java、file/storage/FileStorageWorkflow.java、collaborate/DocumentSnapshotService.java | gruelbox/transaction-outbox 的 transactionoutbox-core/src/main/java/com/gruelbox/transactionoutbox/TransactionOutboxImpl.java#processNowInternal 和 DefaultPersistor#save/lock；解释持久意图、不可变 key、提交后清理与补偿，展开语句；不取消事务/重试记录，旧逐文件映射见 storage-reference-map.md |
| vue-test-app/src/api/file.js | RuoYi-Vue3 src/api/system/user.js#uploadAvatar 的单一 API 请求包装；保留现有 FormData multipart，不照搬其 Content-Type；移除无人消费的调试进度回调 |
| vue-test-app/src/views/editor/EditorView.vue | RuoYi-Vue3 src/plugins/download.js#saveAs 统一下载出口；现有 Blob helper 适配浏览器原生 URL 创建/回收，不新增 file-saver 依赖；合并相同返回值分支，桶以现有响应/后端配置为准 |

前端参考实际读取链接：[uploadAvatar](https://github.com/yangzongzhuan/RuoYi-Vue3/blob/master/src/api/system/user.js)、[download.js](https://github.com/yangzongzhuan/RuoYi-Vue3/blob/master/src/plugins/download.js)，读取于 2026-12-02。


## 最终审查修复

- Git 规范化后的源码摘要检查：修复前 46 处不匹配，固定 core/**、requirements-tested.txt 和 core-bundle.json 为 LF 并重建清单后为 0。测试校验实际 Git blob 字节，覆盖 Linux checkout。
- JWT 在工具发现或规划期间过期时，服务端在进入 handler 前返回有类型的协议错误，宿主保留检查点并进入 authentication_required；重新授权后继续同一任务。仅已证明未派发的写尝试释放自己的 started 标记，实际派发后的不确定写入仍需业务对账。
- docAI MCP 子进程的知识模型/Qdrant 延迟到第一次 knowledge.search/query 初始化；宿主原有知识库初始化和索引 API 不变。Qdrant 不可用时，启用知识功能的目录发现及普通文档读取仍通过实际子进程测试。
- 保留已发布工具目录的 timeout/retry_policy 字段以兼容客户端，并修正删除遥测清单后的安装说明。


最终回归：专用 Redis 8 下 `pytest tests core/tests -q`，docAI 85/85、hm 51/51 通过（另分别 2、1 个真实 Java 集成用例未启用而跳过）。其中令牌过期的发现/派发两条实际 MCP 用例、未派发写标记释放及已派发不确定写标记保留均通过；enabled-knowledge + Qdrant 不可用的普通文档读取通过。详细日志保留在本机 E:/refactor-evidence，源码内保留可复现测试，不提交环境凭据或生成日志。

发布说明：本地两个项目分别提交，再以 Git blob 原始内容同步到 learning 仓库对应目录；保持仓库根其他文件。未自动运行生产数据库迁移或配置用户模型密钥。
