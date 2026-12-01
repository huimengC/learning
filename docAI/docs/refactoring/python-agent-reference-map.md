# Python Agent 参考映射

共享运行时逐文件来源、配置/权限/异常模式及未采用部分见 `../../agent-service/REFERENCE_MAPPING.md`（项目自带的 Core 来源清单）。本文件只记录该项目适配。上游固定提交与首次审计保持一致；新增官方参考均已读取真实代码，见共享清单。

| 文件 | 实际参考代码 | 借鉴与必要适配 | 未采用及原因 |
| --- | --- | --- | --- |
| `agent-service/app/__init__.py`、`app/tools/__init__.py` | Dify Python 包目录组织 | 本项目命名空间 | 不增加导入时网络请求 |
| `agent-service/app/main.py` | FastAPI application factory；RedisSaver.from_conn_string；Dify api 配置装配 | 使用本项目 Settings/catalog 创建 API 或独立 worker | 不启动 Java、不在 API 进程内执行队列循环 |
| `agent-service/app/tools/catalog.py` | Dify `api/core/tools/tool_manager.py`、`api/core/tools/entities/tool_entities.py`；Dify plugins `agent-strategies/cot_agent/strategies/function_calling.py` | 注册实际业务 HTTP 接口；输入 JSONSchema、权限/角色/风险/确认规则 | 不将业务数据库暴露为通用 SQL 工具，不引入 Dify SaaS |
| `agent-service/tests/test_catalog.py` | Dify plugins 工具 schema/HTTP 测试模式；本项目实际 Java Controller | 验证真实接口契约的请求方法、路径、身份和业务结果 | MockTransport 只证明协议；不冒充在线模型测试 |
| `agent-service/pyproject.toml` | Dify Python 项目依赖声明、setuptools src/package 组织 | 项目适配器单独安装，依赖学习项目 Core 1.0.0 | 不分别维护两套重复运行时 |
| `agent-service/Dockerfile` | Dify `api/Dockerfile` 非 root 用户/独立工作目录；FastAPI 官方容器启动方式 | Python 3.13 slim，与实际测试版本系列一致；项目内固定 Core wheel 与本项目复制；固定已测依赖约束 | 不把 .env/私钥/Java源码放镜像；不使用全 Dify 镜像 |
| `agent-service/.env.example` | Dify `api/configs/app_config.py` Settings 外部化模式 | 只提供变量名和端口，密钥留空 | 不提供可用生产默认凭据 |
| `agent-service/.gitignore` | Dify .gitignore 的 secrets/build 规则 | 排除本机环境、私钥和缓存 | 保留示例配置、测试和源文件 |
| `docker-compose-agent.yml` | Dify 服务分进程部署；RedisSaver Redis 8 要求；RabbitMQ 官方持久队列模式；Docker awesome-compose secrets 模式 | 每项目独立 API/worker/Redis 与卷、外部 Java 网络、公钥 secret | 不自动连接/改写现有业务数据库，不内置在线模型凭据 |
| `agent-service/README.md`、本表 | 用户交付要求与实际配置/测试 | 运行说明、接口状态、离线限制 | 不增加替代方案 |

普通 HTTP 工具的错误处理来自 Dify 工具边界和 HTTP 客户端契约：HTTP 非成功抛错、Java 业务失败响应抛错、没有假结果。写操作审批绑定冻结后的实参；Java 最终检查资源所有权。

## docAI 接口对应关系

`document.search/get/content.read/metadata/version.list` 对应 document-service `DocumentController.java` 的 search/getById/getVersions；Python 不读取 MySQL。`file.delete` 对应文档或文件服务现有 DELETE；`file.restore/version.switch/download_url` 对应 ai-service `AIController.java` 的同名业务方法；恢复和切换按现有 Java 规则要求管理员。`text.*` 使用现有普通文本 API 或模型编辑；`document.write_patch` 保留旧 `AgentExecutionService` 的 frontend-document-write 前端补丁协议，不声称已保存。`html.ppt.generate` 提供 HTML 内容，交由前端预览。知识库参考 Dify QdrantVector 与 Jina provider；所有结果再次调用 Java 鉴权。

## 前端与普通文本修改

| 文件 | 实际参考 | 适配/未采用 |
| --- | --- | --- |
| `vue-test-app/package.json`、`package-lock.json` | Azure/fetch-event-source `src/fetch.ts` | 固定 2.0.1；不使用不能附加 Bearer 的原生 EventSource |
| `vue-test-app/src/api/agent.js` | Dify `web/service/event-stream.ts`、fetch-event-source#fetchEventSource/onopen/onerror | 带认证的 SSE、任务取消和输入续接；不在断流时重新提交任务 |
| `vue-test-app/src/api/asyncJob.js`、`asyncJob.test.mjs` | 原 runner 的单次提交契约；Dify 先监听流后处理终态模式 | 订阅完成后读取最终任务；测试等待和断流，保留原轮询使用方 |
| `vue-test-app/src/views/agent/AgentWorkbench.vue` | 现有工作台组件与上述 Dify 事件回调模式 | 实时进度、取消、缺参输入框、原任务续接和独立审批 | 
| `ai-service/.../agent/PromptEngineeringService.java` | 已读取 Hutool 5.8.26 `StrFormatter.java#format(CharSequence,Map,boolean)` | 使用现有工具替代 Spring AI PromptTemplate；普通文本模板兼容测试 |
| `ai-service/.../service/PromptCompatibilityTest.java` | 原模板调用与 Hutool 实际 Map formatter 契约 | 先对原实现表征，再替换依赖；摘要/关键字/中文参数测试 |
| `ai-service/pom.xml`、根 `pom.xml`、AI application.yml | Spring AI 原依赖使用定位，Hutool 普通模板来源 | 移除 Spring AI/BOM/废弃自动配置；版本迁移另见升级映射 |
| `docker-compose-jwt.yml` | Dify inner_api_only 服务共享密钥检查 | 增加 Java 侧可选服务令牌 env；用户 Bearer 仍需独立验证 |

按用户追加指示，旧 Java 执行器、知识库、对话状态及全局 Agent WebSocket 已物理删除；代码历史仍可在 Git 追溯。删除清单及新旧测试对应说明见 `legacy-agent-retirement.md`。


## 独立交付包

`agent-service/wheels/*.whl`、`requirements-tested.txt`、`tests/core/*.py`、`REFERENCE_MAPPING.md` 是共享 Core 的构建产物与原测试原样同步，来源、具体实现及未采用部分与共享映射一致。`core-bundle.json` 记录 wheel 与测试 SHA256。`Dockerfile.dockerignore` 参考 Dify 容器依赖/应用复制与 secrets 排除模式，限定上下文为本项目 Agent，避免将业务代码及本机凭据发送到构建器；不复刻 Dify 完整镜像。

## Core 1.1.0 交付

独立 wheel、Dockerfile、pyproject、CI 安装路径、core-bundle.json、tests/core 与本地运行文档同步升级1.1.0。引用现有 Dify api/Dockerfile 与实际 Python 包/测试配置，仅更新发布工件路径，不引入新运行时。SHA256 与源码/测试/约束摘要见 core-bundle.json；共享 Core 的逐文件映射随包同步到 agent-service/REFERENCE_MAPPING.md。生产运行说明与工作流文档均从现有源码和验证记录整理，不作为新增方案。
