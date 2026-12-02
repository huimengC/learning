# 文件与文档统一服务

`document-service` 现在同时提供文件上传/下载/分片、元数据、文件存储意图与Outbox，以及文档内容、版本、权限、评论、批注、协作和索引事件。只有一个Spring Boot入口、一个JAR和一个服务名 `document`，默认端口 **8084**。独立的file-service和8082监听已移除。

## 接口与调用

客户端继续经Gateway访问 `/api/files/**`、`/api/documents/**` 和 `/ws/collaborate/**`，路径不变；网关两组HTTP路径指向同一个document路由，WebSocket也指向document。原来绕过网关直连8082的客户端应改连8084。

文档导入通过本地FileMetadataService和FileService读取已授权文件，沿用原始文件名选择解析器；不再调用FileServiceClient、转发身份头或访问自身HTTP接口。读取失败不会生成空文档，权限拒绝使用已有的PERMISSION_ERROR业务码（603），不是HTTP状态码。

Python Agent仅需 `DOCUMENT_BASE_URL=http://document:8084`。API和worker装配时把Core兼容字段file_base_url归一到该地址，文件删除工具也直接使用document客户端。docAI不再要求单独FILE_BASE_URL；AI文本调用仍使用JAVA_BASE_URL。既有简历面试和知识引用接口不变。

## 数据与配置

存量的file_metadata/file_storage_operation和document相关表不改名、不搬迁数据。文件SQL和迁移脚本已搬到 `document-service/src/main/resources/`：`file.sql`、`document.sql`、`db/migration/V20261130_01__file_storage_operations.sql`、`V20261130_02__document_storage_operations.sql`、`V20261130_03__document_index_events.sql`。存量库按已有迁移记录核对，不重复执行全量初始化。若旧部署分别指定了不同数据库，应将这两组表放入统一服务的MYSQL_DATABASE所指数据库；本轮未操作已有业务库。

统一使用原document的Redis配置（默认DB2）；旧file服务DB1中的派生缓存不做自动迁移。文件与文档只有一项默认桶配置：`minio.bucket-name`，由 `MINIO_BUCKET_NAME` 设置，默认document。已移除file.storage.bucket-name、FILE_STORAGE_BUCKET和doc-ai第二套默认权限配置；AI兼容接口也读取同一环境配置。当前用户的文件与文档正文仍共用同一个user-ID桶，沿用既有用户隔离规则。

已有文件与文档记录中的桶名/对象key不改写，不自动删除或搬迁历史桶。旧默认桶中的非用户隔离数据若需要迁移，应按原元数据与对象清单单独迁移；本次配置统一不等同于现场数据迁移。

两类存储共用同一MinIO客户端、数据库连接池、认证过滤链、RabbitTemplate和消息转换器。原文件队列、协作队列和可选索引事件队列均保留。上传限制维持1GB；文件二进制存储的 `FILE_STORAGE_TYPE` 默认minio，`FILE_STORAGE_LOCAL_PATH` 默认/data/file-storage，文档正文仍使用MinIO。Compose显式注入这两项文件参数，并将统一的MINIO_BUCKET_NAME注入document和AI兼容服务。使用local存储时，需要将该容器路径挂为持久卷，例如 `./file-data:/data/file-storage`；只修改.env不会创建挂载。

## 构建与运行

在docAI根目录使用Java17：

```powershell
mvn -B '-DskipTests' clean package
java -jar document-service/target/document-service-1.0.0.jar
```

启动前按 [.env.example](../../.env.example) 和 [本地部署说明](local-development.md) 提供MySQL、Redis、RabbitMQ、MinIO、外部JWT公钥等配置。JAR使用环境变量；根.env用于Compose，不会由Java自动加载。用户服务独占JWT私钥。文件与文档使用同一服务令牌和验签配置。

容器部署使用 `document-service/Dockerfile` 与更新后的 `docker-compose-services.yml` / `docker-compose-jwt.yml`，服务集合为user、gateway、ai、document。先构建最新JAR，再执行 `bash build-docker.sh`，或按原部署文档构建对应镜像；不要继续启动旧file容器。当前使用已有Docker网络/Swarm约束，不自动迁移现场基础设施。

统一服务的Swagger为 `/swagger-ui.html`，实际导出的接口见 [OpenAPI](../api/document-file-openapi.json)。本轮验证和逐文件参考见 [合并记录](../refactoring/file-document-merge-20261201.md)。
