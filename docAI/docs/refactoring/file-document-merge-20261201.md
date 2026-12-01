# 文件与文档服务合并记录（2026-12-01）

后续补正：本记录中保留的双默认桶配置已经移除，当前只使用minio.bucket-name/MINIO_BUCKET_NAME，详见 [统一桶补正](unified-bucket-20261201.md)。下文有关FILE_STORAGE_BUCKET的描述仅反映当时状态。

用户明确要求将docAI的文件服务与文档服务合为一个服务。基线7a29d0c；保留document-service/服务名document/8084，文件源码与资源实际迁入该模块，独立file-service目录、Maven模块、启动类、镜像构建入口与Compose服务已移除。hm-dianping和共享Core源码不改动。

## 已读实际参考与取舍

- yudao-cloud `ac93202099e5fb2ddcd95413f4146506dedf34d7`：`yudao-server/src/main/java/cn/iocoder/yudao/server/YudaoServerApplication.java` 的统一Spring扫描；`yudao-module-infra/yudao-module-infra-server/src/main/java/cn/iocoder/yudao/module/infra/api/file/FileApiImpl.java#getRegisteredFileContent` 的注册元数据→本地FileService读取；同模块 `service/file/FileServiceImpl.java#getFileContent`、`controller/admin/file/FileController.java`、`dal/dataobject/file/FileDO.java`、`dal/mysql/file/FileMapper.java` 的控制器/文件名与存储路径/持久化分层。借鉴本地业务调用，保留本项目权限与事务；不搬入yudao的租户、存储配置表、商城或RPC框架。
- RuoYi `d6708994364bfbb472c96380d6129e24303b3228`：`ruoyi-admin/src/main/java/com/ruoyi/RuoYiApplication.java` 的单入口；`bin/package.bat`、`ry.sh` 的既有应用打包/运行方式。仅用于合并入口与已有脚本适配，不采用其数据库排除项、旧JVM参数或Shiro。
- Dify `3358a6858e1220c50809f8bfbf4b85fbd01cb500`：`api/app_factory.py` 的配置装配、`api/core/tools/entities/tool_entities.py` 的工具契约，`api/.ruff.toml` 的格式规则。Python仍为原有FastAPI工厂，仅将文件后端归一到文档地址；工具名称/审批/身份合同不变。
- Dify plugins `bac6a2447391a0a19bbe8ac00e145a13147a0d18`：Google Docs/Confluence/Jira动作来源沿用 [既有Agent映射](agent-enrichment-20261201.md)，本轮只变更HTTP后端，不增加平台插件。
- Spring Cloud Gateway `db1a141538bbff65047d005e9eb93b7ba127e3d7`：`spring-cloud-gateway-server-webflux/src/test/java/org/springframework/cloud/gateway/filter/WebsocketRoutingFilterTests.java` 对HTTP URI+Upgrade转ws的实际测试，以及 `.../test/websocket/WebSocketIntegrationTests.java` 中HTTP目标与WebSocket连接的路由。联调复现SockJS info经旧ws://路由返回400后，改用同一document HTTP URI，由框架处理升级；没有自编代理/重试/降级。[实际测试文件](https://github.com/spring-cloud/spring-cloud-gateway/blob/db1a141538bbff65047d005e9eb93b7ba127e3d7/spring-cloud-gateway-server-webflux/src/test/java/org/springframework/cloud/gateway/filter/WebsocketRoutingFilterTests.java)。

既有存储意图、Outbox和broker确认代码的实际来源继续见 [存储映射](storage-reference-map.md)。下表迁移文件仅作包名/XML类型引用与行尾空白整理；FileStorageConfig另外把后台默认桶配置移至file.storage.bucket-name，保留doc-ai默认值，避免覆盖文档默认桶。SecurityConfigTest改为导入统一安全配置。没有改表名、历史桶或对象key。

## 其他逐文件映射

| 文件 | 参考、必要适配 | 未采用内容/原因 |
| --- | --- | --- |
| `pom.xml`、`document-service/pom.xml`、`DocumentServiceApplication.java` | RuoYi/yudao启动与模块组合；移除file模块，扫描两个Mapper包，统一依赖 | 删除独立入口与重复配置，不保留薄代理服务；未新建共享业务模块 |
| `document-service/.../service/impl/DocumentServiceImpl.java`、`dto/DocumentCreateDTO.java` | yudao FileApiImpl本地读取，原FileController的originalFileName优先；权限失败转换为本项目既有PERMISSION_ERROR(603) | 移除FileServiceClient及FeignAuthForwardConfig/ServiceCircuitConfig、显式远程熔断依赖和专属Sentinel测试；不把错误转为空文档 |
| `document-service/.../config/RabbitMQConfig.java`、`resources/application{,-local}.yml` | 合并基线两个真实配置的队列/绑定，保留单个MinIO、RabbitTemplate、转换器、安全链；上传限制与文件配置从原模块迁入 | 不双重声明Bean、不启用Bean覆盖；文档Redis默认DB2，旧file DB1派生缓存不自动搬迁 |
| 原file-service的pom/Dockerfile/README/application配置与FileServiceApplication、Security/Minio/RabbitMQConfig、FileApplicationTests | 被统一模块与现有配置替代；旧构建产物归档至工作区外 `E:/refactor-evidence/retired-file-service-20261201` | 不保留第二个JAR/监听端口；不删除业务存储数据 |
| `gateway-service/.../GatewayConfig.java`、`resources/application{,-discovery}.yml`、`GatewayAgentRouteTest.java` | 同一document URI承载两组HTTP路径与协作路由；SCG实际Upgrade转换测试 | 删除file-uri/document-ws-uri独立字段；不更改前端URL或STOMP认证规则 |
| `agent-service/app/main.py`、`app/tools/catalog.py`、`.env.example` | Dify配置工厂/工具合同；API/worker统一file_base_url与document_base_url；file.delete直接使用document客户端 | 不改Core wheel、hm适配器或工具权限；docAI不再要求FILE_BASE_URL |
| `document-service/.../service/DocumentServiceImplTest.java`、`agent-service/tests/test_document_tools_java_integration.py` | 既有服务测试与yudao本地文件读取；覆盖读取失败、权限拒绝、原始文件名选解析器，专用工具联调也改为单一Java地址 | 保留其他测试，不运行全面回归 |
| `docker-compose-services.yml`、`docker-compose-jwt.yml`、`build-docker.sh`、`deploy.sh`、`prometheus.yml`、根`.env.example` | 基线实际构建/服务/secret拓扑：移除file，保留四个Java服务；构建tag与Compose一致，三项FILE_STORAGE变量显式注入document | 未执行生产部署，不删除现场旧容器/卷，不引入新部署平台 |
| 根readme/DEPLOY/INSTALLATION、`agent-service/README.md`、`docs/deployment/{local-development,production,unified-document-service}.md`、`docs/api/{java-internal.md,document-file-openapi.json}`、本记录及progress/verification/test-report | 从上述源码与实际统一服务OpenAPI导出整理运行入口、迁移路径与结果 | 历史文档保留并标明旧拓扑失效；不把先前全面测试记为本轮结果 |

Java `...` 指本模块的 `src/main/java/com/javaee/documentservice`，测试指 `src/test/java/com/javaee/documentservice`。完整迁移清单附后，每一行的业务实现继承该原文件及上述文件存储实际参考，不是新增自编实现。

## 验证记录

全模块Java21 clean package成功；合并边界聚焦Java **37通过**、Agent工具 **21通过**，没有执行全面测试。Java日志 `E:/refactor-evidence/merged-document-final-green.log`，网关收尾日志 `merged-gateway-ws-green.log`，Python日志 `merged-agent-focused-tests.log`。

单地址专用工具联调另行启用后 **1通过**，日志 `merged-document-tools-integration.log`：同一Java进程承接实际上传、工具审批、文档/版本/评论/批注、RedisSaver和简历面试会话，模型明确为离线fixture。document/gateway/agent三个更新镜像均构建成功，日志 `merged-{document,gateway,agent}-image.log`；没有启动生产容器。

仅启动统一document、user、gateway及Python API，旧文件端口18092没有监听。真实隔离MySQL/MinIO/Redis/RabbitMQ下，网关上传/下载/本地导入/保存/版本/删除、Agent工具35项和面试列表均通过；跨用户导入拒绝返回既有603业务码，事务回滚。记录 `merged-document-http.json`。初次权限测试错误地把HTTP403当成本项目业务码，读取实际枚举后校正为603；不改动既有枚举。

SockJS info经网关200，原生WebSocket Upgrade101，记录 `merged-websocket-http.json`；本轮只验证握手转发，STOMP鉴权/订阅规则代码未改变，不将其冒充全面协作测试。初次RabbitMQ启动未就绪的连接失败保留日志，连接后队列/持久Outbox正常工作。

Compose实际解析仅有user/gateway/ai/document，覆盖三项FILE_STORAGE变量验证能进入document容器。只读审查指出的环境注入遗漏已修复并复核；local卷挂载要求见部署说明。未配置在线模型、未迁移已有业务库、未推送GitHub。

## 完整文件迁移清单

| 原文件（基线7a29d0c） | 当前文件 | 适配 |
| --- | --- | --- |
| `file-service/src/main/java/com/javaee/fileservice/config/FileStorageConfig.java` | `document-service/src/main/java/com/javaee/documentservice/file/config/FileStorageConfig.java` | 包名/XML类型引用迁移；业务与既有参考不变；默认桶配置归入file.storage |
| `file-service/src/main/java/com/javaee/fileservice/controller/FileController.java` | `document-service/src/main/java/com/javaee/documentservice/file/controller/FileController.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/controller/FileMetadataController.java` | `document-service/src/main/java/com/javaee/documentservice/file/controller/FileMetadataController.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/dto/FileDownloadDTO.java` | `document-service/src/main/java/com/javaee/documentservice/file/dto/FileDownloadDTO.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/dto/FileQueryDTO.java` | `document-service/src/main/java/com/javaee/documentservice/file/dto/FileQueryDTO.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/dto/FileUploadDTO.java` | `document-service/src/main/java/com/javaee/documentservice/file/dto/FileUploadDTO.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/entity/FileMetadata.java` | `document-service/src/main/java/com/javaee/documentservice/file/entity/FileMetadata.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/entity/UploadResult.java` | `document-service/src/main/java/com/javaee/documentservice/file/entity/UploadResult.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/enums/FileTypeEnum.java` | `document-service/src/main/java/com/javaee/documentservice/file/enums/FileTypeEnum.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/enums/StorageTypeEnum.java` | `document-service/src/main/java/com/javaee/documentservice/file/enums/StorageTypeEnum.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/exception/FileNotFoundException.java` | `document-service/src/main/java/com/javaee/documentservice/file/exception/FileNotFoundException.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/exception/FilePermissionException.java` | `document-service/src/main/java/com/javaee/documentservice/file/exception/FilePermissionException.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/exception/FileUploadException.java` | `document-service/src/main/java/com/javaee/documentservice/file/exception/FileUploadException.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/listener/FileMessageListener.java` | `document-service/src/main/java/com/javaee/documentservice/file/listener/FileMessageListener.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/mapper/FileMetadataMapper.java` | `document-service/src/main/java/com/javaee/documentservice/file/mapper/FileMetadataMapper.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/service/FileMetadataService.java` | `document-service/src/main/java/com/javaee/documentservice/file/service/FileMetadataService.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/service/FileService.java` | `document-service/src/main/java/com/javaee/documentservice/file/service/FileService.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/service/impl/FileMetadataServiceImpl.java` | `document-service/src/main/java/com/javaee/documentservice/file/service/impl/FileMetadataServiceImpl.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/service/impl/FileServiceImpl.java` | `document-service/src/main/java/com/javaee/documentservice/file/service/impl/FileServiceImpl.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/storage/FileEventPublisher.java` | `document-service/src/main/java/com/javaee/documentservice/file/storage/FileEventPublisher.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/storage/FileStorageOperationDispatcher.java` | `document-service/src/main/java/com/javaee/documentservice/file/storage/FileStorageOperationDispatcher.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/storage/FileStorageOperationStore.java` | `document-service/src/main/java/com/javaee/documentservice/file/storage/FileStorageOperationStore.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/storage/FileStorageWorkflow.java` | `document-service/src/main/java/com/javaee/documentservice/file/storage/FileStorageWorkflow.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/util/FileUtils.java` | `document-service/src/main/java/com/javaee/documentservice/file/util/FileUtils.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/util/RabbitMQUtil.java` | `document-service/src/main/java/com/javaee/documentservice/file/util/RabbitMQUtil.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/java/com/javaee/fileservice/util/RedisUtil.java` | `document-service/src/main/java/com/javaee/documentservice/file/util/RedisUtil.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/main/resources/db/migration/V20261130_01__file_storage_operations.sql` | `document-service/src/main/resources/db/migration/V20261130_01__file_storage_operations.sql` | 原内容迁入统一模块，存储表/索引保持不变 |
| `file-service/src/main/resources/file.sql` | `document-service/src/main/resources/file.sql` | 原内容迁入统一模块，存储表/索引保持不变 |
| `file-service/src/main/resources/mapper/FileMetadataMapper.xml` | `document-service/src/main/resources/mapper/FileMetadataMapper.xml` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/test/java/com/javaee/fileservice/config/FileStorageConfigTest.java` | `document-service/src/test/java/com/javaee/documentservice/file/config/FileStorageConfigTest.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/test/java/com/javaee/fileservice/config/SecurityConfigTest.java` | `document-service/src/test/java/com/javaee/documentservice/file/config/SecurityConfigTest.java` | 包名/XML类型引用迁移；业务与既有参考不变；导入统一SecurityConfig |
| `file-service/src/test/java/com/javaee/fileservice/controller/FileControllerIdentityTest.java` | `document-service/src/test/java/com/javaee/documentservice/file/controller/FileControllerIdentityTest.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/test/java/com/javaee/fileservice/service/FileEventPublisherIntegrationTest.java` | `document-service/src/test/java/com/javaee/documentservice/file/service/FileEventPublisherIntegrationTest.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/test/java/com/javaee/fileservice/service/FileMetadataBoundaryTest.java` | `document-service/src/test/java/com/javaee/documentservice/file/service/FileMetadataBoundaryTest.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/test/java/com/javaee/fileservice/service/FileStorageBoundaryTest.java` | `document-service/src/test/java/com/javaee/documentservice/file/service/FileStorageBoundaryTest.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
| `file-service/src/test/java/com/javaee/fileservice/service/FileStorageWorkflowIntegrationTest.java` | `document-service/src/test/java/com/javaee/documentservice/file/service/FileStorageWorkflowIntegrationTest.java` | 包名/XML类型引用迁移；业务与既有参考不变 |
