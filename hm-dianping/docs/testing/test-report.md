# 测试与验证记录（2026-12-01）

最新精简复核按用户要求**不运行全面测试**：Java构建、商户与Agent桥接HTTP冒烟、Python API/worker启动通过，见 [本轮记录](../refactoring/simplification-20261201.md)。下文55等数量是此前全面测试记录；退休CacheClient的专属测试随实现删除，不代表当前测试数量。

本项目 Java 选定回归 **55 项通过**，失败0、错误0、跳过0，测试及打包成功。共享 Python Core **41项**和本项目适配器**1项**通过，实际安装随项目交付的 wheel，真实 Redis8/RedisSaver；不是只测试工作区源代码。两个项目共享的 Core 用例是同一套，不将它们重复相加。

Java 命令：mvn -B -Dtest=*Test -Dcache.integration=true clean package。Windows PowerShell 请将 -D 参数作为完整字符串加引号。Java日志 E:/refactor-evidence/hm-final-offline.log。Python从 agent-service 运行 `python -m pytest tests -q`，TEST_AGENT_REDIS_URL 指向专用 Redis8；测试数据不可写进现有业务实例。

Java 启用 HMDP_ORDER_INTEGRATION=true 和 cache.integration=true，使用独立 MySQL16606/23306与Redis16680/26380。秒杀测试用1000个虚拟线程在同一起跑门控等待，再同时发请求：库存100时只接受100，数据库100个订单、Redis/DB库存0；这不是生产吞吐指标。旧40线程池无法达到1000个同时起跑者，新增门控断言先失败，再按JDK21实际实现适配通过。另有重复投递、数据库回滚、Pending恢复、补偿重放、发布Outbox恢复、缓存失效/Bloom/锁边界测试。

本轮 Python 的专用 Java 实例联调用例1项因未启动测试业务实例而跳过；此前相同工具契约已在隔离Java/MySQL/Redis完成真实委托JWT、订单、政策、反馈与审批联调，日志 hm-agent-java-integration.log（2项含适配器）。不把这项跳过写成通过。

两套 Python 独立容器以及Java Gateway→Python 容器的真实HTTP验证：health200、匿名401、已签名合法访问200、客户端伪造userId422；报告 E:/refactor-evidence/final-container-http-110.json。docAI无知识库配置时18个工具，hm13个工具。6个Java镜像构建，容器java -version为Java21；Python容器uid1000。

Nacos3.2.4隔离实例 + Gateway lb路由访问测试后端返回200，Sentinel测试QPS超限返回429；首次发现缓存/健康检查问题保留失败记录，最终结果 nacos-sentinel-http.json。真实FastAPI OTLP HTTP导出收到traces及http.server.duration/active_requests/response.size；agent-actual-otel-export.json。未对生产Nacos2.2/MySQL现场做迁移。

## 验证边界

按用户决定，未配置线上模型、embedding、rerank API Key；没有在线模型效果、远端Qdrant性能/语料检索质量或生产压测结论。Qdrant测试使用真实客户端本地存储，对本地payload索引能力的warning保留。CI工作流/YAML与Compose已做解析，并在本地执行对应测试；未推送GitHub或运行Actions。监控Compose未整体运行，Collector验证工具下载超时，未宣称生产告警已联通。

文档事件自动索引链已在 docAI 通过真实 Java HTTP CRUD/MySQL/MinIO/RabbitMQ/Redis 与本地 Qdrant 联调。模型管理与索引状态按 Dify 实际控制器保留独立 API，实际注册工具清单不冒称包含这些管理工具。

最终随包 Core1.1.0：`hm-agent-110-tests.log` **42项通过、1项专用Java联调跳过**（41 Core+1 adapter），使用安装的wheel。专用hm Java工具全链路沿用此前实际联调证据，没有把本轮跳过算通过。

独立镜像 learning/docai-agent:independent 与 learning/hmdp-agent:independent 已重建，容器实测Core1.1.0和uid1000。两项目core-bundle.json记录相同wheel摘要及各自完整约束、源码/测试摘要，已与实际文件逐项比对。OpenAPI由当前create_app实际路由导出，docAI38路径（含条件启用知识库），hm24路径；不是手写假接口。
