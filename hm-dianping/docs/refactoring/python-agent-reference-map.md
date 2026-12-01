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

## hm 真实 Java 接口

catalog 的每个路径均逐项读取过 `src/main/java/com/hmdp/agent/AgentBusinessController.java`，Java 文件映射见 `agent-java-reference-map.md`。`AgentTokenController/AgentDelegationSecurity` 签发的 JWT 由共享 Core 验证，服务令牌在 Java 再验证。订单接口只查询当前用户；政策空表返回空列表；反馈写入真实表，以 runId:stepId 为业务幂等键。

`agent-service/tests/test_java_integration.py` 参考本项目 AgentBusinessSecurityTest、FastAPI JWT/TestClient、RedisSaver 实际恢复示例，使用隔离 Java HTTP、MySQL 和 Redis：Java 签发令牌→Python 验签→实际工具查询→独立审批→真实反馈写入与重复请求同 ID。模型规划使用确定性替身，不验证在线效果。测试凭据为临时生成，不是用户生产凭据。

本轮实际日志：`E:/refactor-evidence/hm-agent-java-integration.log`，2 项通过，其中 1 项为真实 Java 集成、1 项为 catalog 协议测试。


## 独立交付包

`agent-service/wheels/*.whl`、`requirements-tested.txt`、`tests/core/*.py`、`REFERENCE_MAPPING.md` 是共享 Core 的构建产物与原测试原样同步，来源、具体实现及未采用部分与共享映射一致。`core-bundle.json` 记录 wheel 与测试 SHA256。`Dockerfile.dockerignore` 参考 Dify 容器依赖/应用复制与 secrets 排除模式，限定上下文为本项目 Agent，避免将业务代码及本机凭据发送到构建器；不复刻 Dify 完整镜像。

## Core 1.1.0 交付

独立 wheel、Dockerfile、pyproject、CI 安装路径、core-bundle.json、tests/core 与本地运行文档同步升级1.1.0。引用现有 Dify api/Dockerfile 与实际 Python 包/测试配置，仅更新发布工件路径，不引入新运行时。SHA256 与源码/测试/约束摘要见 core-bundle.json；共享 Core 的逐文件映射随包同步到 agent-service/REFERENCE_MAPPING.md。生产运行说明与工作流文档均从现有源码和验证记录整理，不作为新增方案。
