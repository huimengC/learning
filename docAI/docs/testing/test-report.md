# 测试与验证记录（2026-12-01）

最新文件/文档合并验证：Java聚焦37项、Python工具聚焦21项通过；统一服务真实HTTP/持久存储及网关SockJS200/WebSocket101通过，未执行全面测试。证据与边界见 [本轮记录](../refactoring/file-document-merge-20261201.md)。下文此前全量数量不是合并后的重新执行结果。

最新精简复核按用户要求**不运行全面测试**：Java/Vue构建与实际服务启动、网关登录/上传/导入冒烟通过，见 [本轮记录](../refactoring/simplification-20261201.md)。下文122/75/7项为此前Agent增强验证，不代表精简后重跑结果。

本轮 docAI Agent 增强的最终验证：Java **122项通过，失败0、错误0、跳过0**；随项目安装的 Python Core及适配器 **75项通过、2项专用联调跳过**；新增真实Java工具联调单独启用后 **1项通过**；Edge/Playwright **7项通过**，Node单元测试 **7项通过**，Vite构建成功。仅在本机修改与验证，未上传GitHub或部署生产。

## Java业务与启动

使用Java21和Maven，在独立MySQL23306、RabbitMQ25679、MinIO19091启用 DOC_AI_FILE_INTEGRATION、DOC_AI_FILE_BROKER_INTEGRATION、DOC_AI_DOCUMENT_STORAGE_INTEGRATION 后运行：

```powershell
mvn -o -B '-Dtest=*Test,!AllModelsTest' '-Dsurefire.failIfNoSpecifiedTests=false' clean package
```

全模块测试和打包成功，日志 `E:/refactor-evidence/docai-enrichment-full-java.log`。122项包含新增9项评论身份/权限/跨文档回复回归及1项Boot4缓存装配回归。保留原JWT、资源权限、WebSocket、文件Saga/Outbox、broker确认、文档存储补偿和事件用例。AllModelsTest依赖在线模型凭据，本次明确排除，不计入122项。

真实文件服务首次启动暴露common缺少Boot4独立cache模块；按官方starter补依赖，装配测试先失败后通过，实际文件/文档服务随后均启动并完成HTTP联调。user、file、ai、document、gateway五个Java镜像均已根据最新JAR重新构建，日志 `docai-enrichment-{模块}-image.log`。

## Python与真实Java工具联调

在agent-service使用项目交付wheel和实际Redis8.4/RedisSaver运行 `python -m pytest tests -q`：**75通过、2跳过**，其中共享Core41、docAI适配器34，不重复累计共享Core。日志 `E:/refactor-evidence/docai-enrichment-full-python.log`。跳过的是需要专用Java环境变量的事件联调和新增工具联调；不是普通功能测试失败。真实Qdrant本地存储的payload索引限制保留为warning。

新增 `tests/test_document_tools_java_integration.py` 在专用环境单独运行 **1通过**，日志 `E:/refactor-evidence/docai-enrichment-real-java.log`。覆盖实际文件上传→MySQL/MinIO→Feign文档解析、元信息更新、版本恢复、评论/回复及跨用户/跨文档拒绝、批注、冻结审批、真实RedisSaver、基于上传简历的面试API和服务重新装配后恢复会话。模型是明确标记的确定性fixture。

原文档事件专用联调在上一交付阶段单独运行 **1通过**，日志 `E:/refactor-evidence/document-events-http-integration-final.log`；本次没有将该历史记录冒称为新增工具联调。它覆盖实际Java CRUD、MinIO、RabbitMQ手动ACK、Redis及本地Qdrant，当前Java事件用例仍包含在122项回归中。

关键回归保留红灯→绿灯证据：评论鉴权、工具合同、空来源知识回答、面试历史不能通过普通聊天接口旁路读取、锁租约失效的旧回答不能覆盖已结束报告。后两项分别见 `docai-interview-history-{red,green}.log`、`docai-interview-lease-{red,green}.log`；只读审查已复核修复。

## 浏览器与引用

执行 `npm run test:unit` **7通过**，`PW_CHANNEL=msedge` 下 `npm run test:e2e` **7通过**，`npm run build` 成功，保留已有大bundle警告。日志 `E:/refactor-evidence/docai-enrichment-browser.log`、`docai-enrichment-vite-build.log`。

浏览器覆盖原任务输入续接、冻结审批、失败展示、HTML清洗和PPT iframe隔离，以及新简历上传/逐题作答/报告、面试失败不虚构问题、知识回答编号来源/转义片段/原文路由。API和模型使用明确fixture。临时移除新页面和引用区后的有效红灯为3失败，恢复后7通过，日志 `docai-ui-valid-red.log`。早期fixture误拦/src/api模块已修正为只拦应用/api路径。

## 实际镜像与HTTP

已构建 `learning/docai-agent:enriched`，容器为非root uid1000，adapter与共享Core均为1.1.0。真实Python容器HTTP→Java文件上传/文档读取→本地OpenAI兼容协议fixture验证结果：health200、匿名401、伪造actor422、跨用户403、面试创建201、完成回答200、重复回答409。实际简历进入模型上下文，用户Bearer未进入模型请求。报告 `E:/refactor-evidence/docai-enrichment-container-http.json`，没有连接线上模型。

实际注册工具默认37、启用知识库39；普通USER默认可见35，另外2项为管理员工具。OpenAPI由应用工厂/实际容器导出：默认28路径，启用知识库42路径；工具定义39项，见 [默认OpenAPI](../api/agent-default-openapi.json)、[完整OpenAPI](../api/agent-openapi.json)、[工具定义](../api/agent-tools.json)。

## 历史基础验证与边界

上一交付已验证Gateway→Python身份/路由、隔离Nacos3.2.4发现与Sentinel429、FastAPI实际OTLP HTTP导出；报告分别为 `final-container-http-110.json`、`nacos-sentinel-http.json`、`agent-actual-otel-export.json`。本轮没有修改hm-dianping或共享Core源码，不把这些历史验证计入新功能测试数量。

按用户决定，不配置线上模型、embedding、rerank凭据：未验证在线模型面试/评分效果、远端Qdrant性能、真实语料检索质量或生产压测。监控Compose未整体运行，未宣称生产告警已联通。CI/Compose此前已解析并验证，本次没有推送或运行GitHub Actions。所有本轮数据库/存储联调使用专用测试实例，没有迁移现有业务库。
