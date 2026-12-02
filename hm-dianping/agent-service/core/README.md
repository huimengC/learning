# Learning Agent Core

两个项目共用的 Python 3.12+ 运行时。业务适配器、环境变量和部署文件分别保存在两个项目各自的 `agent-service`；不会由 Python 直接读写业务 MySQL。参考来源及适配范围见 [REFERENCE_MAPPING.md](REFERENCE_MAPPING.md)。

## 本地安装与离线测试

从当前 Core 目录执行（随业务项目交付时位于 agent-service/core）：

```powershell
python -m pip install -e ".[test]"
$env:TEST_AGENT_REDIS_URL='redis://127.0.0.1:27380/0'
python -m pytest tests -q
```

业务部署从 agent-service 目录安装 `./core .`，无需另一个业务项目或工作区第三个目录。运行方式见上一级 README。Core 1.2.0 使用官方 MCP 2.3.0 的 stdio 客户端/工具服务端；SDK 管理握手和子进程关闭，每次任务执行复用一个连接。业务目录和鉴权仍由各适配器声明。

`TEST_AGENT_REDIS_URL` 必须指向专用于测试的 Redis 8（需要 JSON/Search 能力）；未配置时仅实际 RedisSaver 恢复用例跳过，其余用例仍运行。模型和 Java HTTP 协议测试使用确定性测试端点；Qdrant 测试使用本地真实客户端存储，不需要 API Key。测试不会验证在线模型回答质量、真实 embedding/rerank 或生产可用性。

## 运行

按各项目 `agent-service/README.md` 安装对应适配器，再复制该项目 `.env.example` 为 `.env` 并在本机填入配置。API：`python -m uvicorn app.main:create_app --factory --port 8090`；worker：`python -m app.main`。两个进程必须使用同一项目的 Redis、队列和配置。hm 使用独立部署时映射宿主机端口 8091，docAI 使用 8090。

任务状态为 queued/running/input_required/action_required/authentication_required/success/failed/cancelled。工具参数缺失或主动询问用户会暂停；输入补齐后执行的写操作仍需单独审批。审批绑定任务、用户、工具及实参摘要，10 分钟失效、仅消费一次。过期用户令牌暂停任务，用户用新令牌调用 reauthorize 后恢复。取消不回滚已完成的业务操作。

Redis 保存任务、事件、加密的用户委托令牌及 LangGraph 检查点。模型提示和检查点不包含 Bearer 凭据。`TOKEN_VAULT_KEY` 应持久保管，API 与 worker 必须一致，轮换前先处理待执行任务。Redis 数据卷及模型配置必须按部署环境隔离。

知识库启用时使用 dense+sparse/RRF 与 Jina rerank，逐结果重新调用 Java 检查文档权限和版本。真实模型、BM25 模型首次下载、RabbitMQ broker 恢复和远端 Qdrant 性能仍需按部署手册验收。没有配置模型密钥时不能启动正常模型任务；不提供伪造回答或假索引。
