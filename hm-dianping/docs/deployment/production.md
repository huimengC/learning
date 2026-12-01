# 部署与回滚

构建和配置见 [本地运行](local-development.md)，证据与限制见 [测试报告](../testing/test-report.md)。Java 21 / Boot 4.0.10 镜像使用实际打包 jar；Python API/worker 各自进程，随本项目独立 Core wheel 部署，不依赖 docAI。

先备份 MySQL，再按 `src/main/resources/db/migration/` 的增量 SQL 顺序迁移；存量库不可重新导入全量初始化。版本化缓存/Bloom、秒杀 v2 Lua/Stream、订单唯一约束和库存发布 Outbox 需要一起核对。秒杀切换前停旧消费者并处理 Pending，不能把新初始库存覆盖正在运行的活动。持久化 Redis/数据库并保留幂等记录，恢复步骤见 [秒杀恢复](../runbooks/seckill-recovery.md)。

Java 独占签名私钥，Python 仅公钥；配置匹配的服务令牌、JWT issuer/audience 和持久 Fernet key。独立 Redis8 checkpoint/AOF 与业务 Redis 分开，服务共享同一项目 namespace。Python 只查询 Java 事实、按已发布政策回答，反馈写入先审批；它不能直接更改 Lua 库存或绕过订单事务。

升级/回退前停止接收新任务并检查未完成 run、审批、Redis dispatch 和 Stream Pending。保留原检查点和业务幂等 key，取消不回滚已完成写入。按分阶段 Git 提交回退应用，增量表保留，不直接逆向删除业务数据。敏感配置不入镜像/Git；使用既有 TLS 入口、网络隔离与运维凭据管理。

本轮按用户决定未配置在线模型，未验收生产吞吐、容量、长期故障或整个 Collector/Grafana 平台，不预设 SLO。部署者在目标环境验证真实模型、日志/指标导出和恢复演练后再开放业务。
