# learning

本仓库包含两个重构后的独立项目：

- [docAI](docAI/)：文档与文件统一服务、用户/AI/网关服务，以及Python Agent、知识库引用与简历模拟面试。
- [hm-dianping](hm-dianping/)：商户多级缓存与布隆过滤器、Lua秒杀及订单恢复、独立Python Agent。

## 运行入口

- [docAI统一文件与文档服务](docAI/docs/deployment/unified-document-service.md)
- [docAI部署说明](docAI/docs/deployment/local-development.md)
- [hm-dianping部署说明](hm-dianping/docs/deployment/local-development.md)

两个项目各自的agent-service已携带Core wheel及固定依赖，不需要工作区外的python-agent-core目录。真实凭据通过本地环境配置；仓库仅提供配置示例。历史验证记录中的本机日志路径不随仓库上传，参考映射、接口说明及验证结果说明保留在各项目docs中。

## 来源版本

本次导入为本地重构结果的源码快照：docAI `c4c94e6`，hm-dianping `d094777`。仅上传这两个项目，不导入其本地Git目录、构建产物或其他工作区项目。
