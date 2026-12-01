# 文件与文档存储一致性参考映射

已先阅读 yudao-cloud@ac93202099e5fb2ddcd95413f4146506dedf34d7 的 `yudao-module-infra/yudao-module-infra-server/src/main/java/cn/iocoder/yudao/module/infra/service/file/FileServiceImpl.java`、同模块 `framework/file/core/client/s3/S3FileClient.java`，以及 gruelbox/transaction-outbox 快照的 `transactionoutbox-core/src/main/java/com/gruelbox/transactionoutbox/DefaultPersistor.java#save/lock`、`TransactionOutboxImpl.java#processNowInternal/updateAttemptCount`。RabbitMQ 发送参考 yudao `yudao-module-iot/yudao-module-iot-core/src/main/java/cn/iocoder/yudao/module/iot/core/messagebus/core/rabbitmq/IotRabbitMQMessageBus.java#postConfirmed`；快照位于 E:/refactor-references。

| 项目文件 | 具体参考与适配 | 未采用部分 |
| --- | --- | --- |
| file-service/.../storage/FileStorageOperationStore.java | DefaultPersistor 持久记录、事务传播、行锁、尝试次数；CREATE 意图独立提交，DELETE 与元数据 DELETING 同事务 | 不引入反射序列化或分布式事务框架 |
| file-service/.../storage/FileStorageWorkflow.java | TransactionOutboxImpl 事务内持锁执行；写入真实对象后同事务保存元数据与 COMMITTED | 不通过 afterCommit 回调承担唯一投递责任 |
| file-service/.../storage/FileStorageOperationDispatcher.java | processNowInternal：提交对象投递事件、孤立对象补偿、删除对象与逻辑删除元数据；失败持久重试 | 不覆盖存储故障、不中断已提交业务效果 |
| file-service/.../storage/FileEventPublisher.java | IotRabbitMQMessageBus#postConfirmed：mandatory、Correlated ACK、returned message、持久消息与稳定 eventId | 不将无路由 ACK 视为成功，不额外重试整个业务请求 |
| file-service/.../service/impl/FileServiceImpl.java | yudao FileDO 元数据与物理 key 分离、真实流写入；操作均经工作流，路径受限、一次读取；分片顺序流参考 JDK21 SequenceInputStream(Enumeration) | 不猜测缺失元数据、不移动物理对象来修改展示名 |
| file-service/.../service/impl/FileMetadataServiceImpl.java | yudao 元数据查询：只返回 ACTIVE，DELETING 不再暴露 | 不扫描对象存储伪造元数据 |
| file-service/.../controller/FileController.java | 业务事务成为唯一事件来源，DELETE 返回 202；其他接口保持原契约 | 不重复在 Controller 发送上传/删除事件 |
| FileServiceApplication.java、application.yml、file.sql、V20261130_01__file_storage_operations.sql | Outbox 调度、Rabbit confirm/return 与增量表 | 迁移不自动运行到生产库 |
| FileStorageBoundaryTest.java、FileMetadataBoundaryTest.java、FileStorageWorkflowIntegrationTest.java、FileEventPublisherIntegrationTest.java | 上述资源/事务边界、真实隔离 MySQL/本地字节和 RabbitMQ 路由确认 | Mock 只注入真实失败，明确区分实际 broker 测试 |
| document-service/.../storage/DocumentStorageOperations.java | DefaultPersistor#save/lock；持久 WRITE/DELETE 意图、前一 key、行锁、重试时间 | 不在业务表长期存储正文副本 |
| document-service/.../storage/DocumentStorageWorkflow.java | processNowInternal；不可变新对象先写、同事务切换可信指针，提交后清理旧对象、回滚后只补偿新对象 | 不在原 key 原地覆盖造成数据库回滚后内容已改变；不引入 Seata |
| document-service/.../service/impl/DocumentContentServiceImpl.java、DocumentContentService.java | S3FileClient 按精确 key 读取/写入/删除；通过持久工作流写入；按数据库 object_name 读取；保留旧 key 映射以兼容存量 | 存储故障抛业务异常，不返回 null/空正文 |
| document-service/.../service/impl/DocumentServiceImpl.java、mapper/DocumentMapper.java | 事务/行锁边界；创建解析错误传播、空文档也写真实空对象，修改后同步新指针；串行化同一文档写事务 | 不在导入失败时返回不完整文档成功 |
| document-service/.../collaborate/DocumentSnapshotService.java | 相同存储工作流，真实失败向调用方传播 | 不吞快照异常，不把读取失败当空文档 |
| DocumentServiceApplication.java、document.sql、V20261130_02__document_storage_operations.sql | 调度与独立增量操作表 | 不自动迁移现有业务库 |
| DocumentServiceImplTest.java、DocumentStorageWorkflowIntegrationTest.java | 错误传播先失败后通过；真实隔离 MySQL/MinIO 验证元数据回滚、指针提交、孤立补偿、删除回滚和重启续作 | 未使用用户 MinIO 数据或凭据 |

写入意图 PREPARED 至少等待 5 分钟才由调度器补偿，活动事务持有该行锁，SKIP LOCKED 不会删除仍在写入的对象。COMMITTED 写入表示新指针已提交；文档调度器仅清理 previous_key。删除意图与逻辑删除事务绑定，物理删除最终完成。错误保留 attempts/last_error/next_attempt_at，每 5 秒可重试；终态保留以审计。通过 SQL 查看状态，禁止手工将未知对象批量标记成功或批量删除。

文件分片会话仍为单进程临时文件会话；应用重启后须重新上传分片，横向扩容需会话粘性。用户原方案未要求替换分片协议，本轮未新增该协议或未经指定的上传平台。文档旧空正文引用若实际不存在，读取将明确失败，需按真实源文件重建，不能制造空内容。
