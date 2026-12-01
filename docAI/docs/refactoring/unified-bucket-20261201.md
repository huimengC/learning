# 统一存储桶配置补正

按用户复查意见清理上次合并遗留的两套默认桶配置。只保留minio.bucket-name/MINIO_BUCKET_NAME（默认document），FileStorageConfig直接绑定同一属性，删除file.storage.bucket-name和FILE_STORAGE_BUCKET。document/AI两个运行配置及local配置的权限映射均仅引用统一桶名；Compose将相同变量注入二者。

实际参考：yudao-cloud@ac93202099e5fb2ddcd95413f4146506dedf34d7 的 `yudao-module-infra/yudao-module-infra-server/src/main/java/cn/iocoder/yudao/module/infra/framework/file/core/client/s3/S3FileClientConfig.java` 单个bucket配置，及同模块FileServiceImpl按登记元数据定位对象的方式。沿用本项目UserBucketUtils：同一用户的二进制文件和文档正文使用同一user-ID桶，不合并不同用户的数据或放宽权限。保留历史记录中的对象地址，不自动删除/搬迁已有MinIO桶。

逐文件：FileStorageConfig.java改绑定来源；application.yml/application-local.yml（document和AI）统一桶/权限属性；根.env.example与docker-compose-services.yml删除旧变量并传递唯一桶变量；FileStorageConfigTest.java通过实际Spring属性装配验证默认来源、无登录回退及文件/正文用户桶一致。该回归先失败（doc-ai与统一值不符）再修复。运行文档更新当前规则；旧合并记录作为历史记录保留，以本补正为准。未引入新配置框架、兼容回退分支或存储迁移机制。

验证：33项聚焦Java检查通过，全模块package成功；日志 E:/refactor-evidence/unified-bucket-{red,green}.log。包含实际Spring上下文绑定及既有文件权限/存储、文档导入回归。Compose校验document与AI收到同一个MINIO_BUCKET_NAME，且没有FILE_STORAGE_BUCKET。本轮未进行全面测试或在线模型调用；上次专用中间件容器已不存在，未重复执行真实存储联调，不将历史启动结果记作本轮结果。
