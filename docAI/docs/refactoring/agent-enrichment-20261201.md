# docAI Agent 增强执行记录

本轮只落实用户“参考实际 GitHub 项目丰富 docAI Agent 功能和工具”的请求，沿用已交付 Java 业务接口、Python HTTP 工具、冻结审批和原架构。不修改 hm-dianping，不配置在线密钥，不上传 GitHub。

## 已读参考

- Dify `3358a6858e1220c50809f8bfbf4b85fbd01cb500`：`api/core/tools/entities/tool_entities.py` 的工具输入/输出契约。
- Dify plugins `bac6a2447391a0a19bbe8ac00e145a13147a0d18`：`tools/google_docs/tools/{google_docs_create_document.py,google_docs_create_document.yaml,docs_ops.py#create_document}`；`tools/aliyuque/tools/{update_document.py,update_document.yaml}`；`tools/confluence/tools/confluence_{add,delete,list}_comment.py` 及 add YAML；`tools/jira/tools/jira_{get,update}_comment.py`。借鉴按业务动作分工具、显式参数、固定 HTTP 方法/路径、读取和写入分离；不接入这些外部平台/OAuth，不复制其平台凭据或把错误包装为成功。
- RuoYi `d6708994364bfbb472c96380d6129e24303b3228`：`ruoyi-common/src/main/java/com/ruoyi/common/core/controller/BaseController.java` 的认证上下文用户来源。
- yudao-cloud `ac93202099e5fb2ddcd95413f4146506dedf34d7`：security starter 的 `SecurityFrameworkUtils.java#getLoginUserId`；`yudao-module-pms/yudao-module-pms-server/src/main/java/cn/iocoder/yudao/module/pms/{controller/admin/kb/interaction/PmsKnowledgeDocumentCommentController.java,service/kb/interaction/PmsKnowledgeDocumentCommentServiceImpl.java}`；对应 `src/test/.../service/kb/interaction/PmsKnowledgeDocumentCommentServiceImplTest.java`。借鉴认证操作者、文档访问、评论所有权、回复同文档验证；保留本项目 Result/BusinessException/软删除，未引入 PMS 模块和管理后台。

## 实施与验证清单

- [x] 修正现有评论接口固定 userId、缺失文档权限和回复归属校验；9项身份/跨文档测试先失败后通过。
- [x] 新增14个文档创建、元信息更新、版本恢复、评论和批注工具；写入使用现有冻结审批，HTTP 交给 Java。
- [x] knowledge.query 返回真实授权检索片段、编号来源和模型回答；空来源不生成回答。工作台显示文档ID、检索版本、片段、索引内容哈希和原文链接。
- [x] 用户补充范围：增加上传简历的模拟面试，含5个工具、独立受鉴权API和Vue页面。按Dify官方面试示例、会话所有权和已有Redis事务适配。
- [x] 工具schema/权限/审批、真实Java文件导入和业务调用、Redis检查点与面试恢复、浏览器交互已验证。镜像与最终数量见测试报告。

裁定：可选偏好未回复时，优先现有 Java 接口能承接的文档工作流，不新增联网、任意代码执行或插件市场。版本恢复仍由 Java 事务/MinIO/事件链负责；正文编辑仍通过 document.write_patch 交前端保存。管理 API 沿用已有边界。

用户随后明确选定文档/版本/协作、知识库问答与引用溯源，并增加基于上传简历的模拟面试；上述交付已包含三项范围。hm-dianping 与共享 Core 源码未修改。

## 新增实际参考

- Dify同固定提交 `api/constants/recommended_apps.json#/app_details/127efead-8944-4e20-ba9d-12402eb345e0/export_data`：官方 **AI Front-end interviewer** 的 chat 模式和开放问题/真实经历/具体例子提示。原始DSL快照 `E:/refactor-references/agent-sources/dify-official-interviewer-template.yml`。适配为用户指定岗位、受授权的真实简历、逐题交流和实际问答报告；不采用示例的旧gpt-3.5模型、采样参数或Dify SaaS。
- Dify `api/services/conversation_service.py#ConversationService.get_conversation`：按应用/用户归属取会话；结合现有 Core RunStore 的 Redis持久化。模拟面试独立命名空间及索引，普通聊天接口不能读取面试历史。Redis MGET一次读取状态和历史，事务一次提交两者。
- Dify `api/core/tools/utils/dataset_retriever/dataset_retriever_tool.py#DatasetRetrieverTool._run`、`api/services/agent/knowledge_citations.py#knowledge_sources_from_tool_part`：来源文档/版本/片段/内容证据来自可信检索输出；编号从1开始；不是从模型生成的引用反推资源。`web/app/components/base/chat/chat/citation/index.tsx`：独立展示来源与版本。适配Vue转义文本和现有editor路由，不复制React/SaaS界面，也不把当前文档链接冒充历史版本链接。
- RuoYi-Vue3 `3c2b70c30ff933721a8b54430142bba236c1821e` 的 `src/views/system/user/profile/userInfo.vue`、`src/components/FileUpload/index.vue`：表单绑定、明确标签、认证上传和服务端成功回执。适配现有Vue3/ElementPlus和fileApi/docApi；不搬入管理后台、拖拽排序或其公共上传地址。
- redis-py `v7.4.1/redis/lock.py#__exit__/do_release` 和 `tests/test_transactions.py` 的WATCH/MULTI。面试提交事务监视锁key并比较owner token，租约失效的旧请求不能覆盖已结束报告；只在释放失效锁时按官方模式记录具体告警，保留原提交冲突。
- Spring Boot `v4.0.10/starter/spring-boot-starter-cache/build.gradle`、`module/spring-boot-cache/src/test/java/org/springframework/boot/cache/autoconfigure/CacheAutoConfigurationTests.java#redisCacheExplicit`。真实文件服务启动暴露common的@EnableCaching缺少Boot4独立cache模块；补齐官方starter，未新增自编CacheManager或通过关闭缓存掩盖问题。

## 逐文件映射

| 新增/修改文件 | 参考与适配 | 未采用及原因 |
| --- | --- | --- |
| `agent-service/app/tools/catalog.py` | Dify ToolEntity、Google Docs create_document、AliYuque update_document、Confluence/Jira评论工具；绑定已有Java文档/批注DTO和路径。14个文档工具、5个面试工具，knowledge.query使用授权来源回答 | 不接外部平台或任意URL/代码工具，不改变普通正文编辑的前端保存边界 |
| `agent-service/app/interview.py` | 官方面试DSL、ConversationService用户过滤、Redis WATCH/MULTI/锁与FastAPI原有HTTPBearer | 简历仍从Java授权读取；面试独立索引、每轮复核、原子提交。未复制Dify ORM/Celery或创建新部署服务 |
| `agent-service/app/main.py` | 原有FastAPI应用工厂/Dify依赖装配，使用partial传递本项目扩展；相同公钥/issuer/audience验签 | 不修改共享Core，不向hm注入面试业务 |
| `agent-service/pyproject.toml` | Dify已有Python包元数据形式，adapter升级1.1.0 | Core仍为已验证1.1.0，不无依据新增依赖 |
| `agent-service/tests/test_catalog.py`、`tests/test_document_tools.py` | Dify工具参数/HTTP契约及原LangGraph审批测试 | 测试真实catalog和runtime，仅替换网络/模型边界；不以工具数量断言代替行为 |
| `agent-service/tests/test_knowledge_tools.py` | DatasetRetrieverTool来源、Qdrant真实本地过滤测试 | 确定性embedding/rerank，验证权限隔离及空来源，不代表在线质量 |
| `agent-service/tests/test_interview.py`、`tests/test_interview_api.py` | Dify会话所有权、官方面试上下文、FastAPI真实JWT/TestClient及Redis所有权锁 | 身份/版本/实际回答/失败不推进、普通历史旁路和过期锁回归；模型为明确fixture |
| `agent-service/tests/test_document_tools_java_integration.py` | 原hm实际Java工具fixture、Dify HTTP工具和持久会话 | 真实Java文件上传/Feign导入/MySQL/MinIO、审批、评论批注、版本恢复、RedisSaver、简历面试；不把替身模型当线上模型 |
| `document-service/.../controller/CommentController.java` | yudao PMS评论controller的getLoginUserId、现有AnnotationController授权模式 | 移除固定用户，读写权限分别校验，child必须属于path文档；不引入PMS接口风格 |
| `document-service/.../service/impl/CommentServiceImpl.java` | yudao PMS评论service的文档访问与回复同文档校验 | 保留原DTO/BusinessException/事务与软删除；不扩展管理员删除权限或引入消息降级 |
| `document-service/.../controller/CommentAuthorizationTest.java`、`.../service/CommentReplyAuthorizationTest.java` | yudao PMS对应service测试与本项目AnnotationAuthorizationTest | 测试已认证actor、匿名/跨文档/无权限写入；不复测Spring本身 |
| `common/pom.xml`、`common/src/test/java/com/javaee/common/config/CacheBootstrapTest.java` | Boot4官方cache starter和CacheAutoConfigurationTests | 复现并修复真实启动缺失模块，Redis配置与CacheManager实际装配；不自编缓存实现 |
| `vue-test-app/src/views/agent/InterviewView.vue`、`src/api/interview.js` | Dify面试会话、RuoYi-Vue3表单与FileUpload，复用本项目认证request/fileApi/docApi | 真实上传回执后才建文档，使用服务端当前题号；纯文本展示；不把浏览器模拟结果写入产品 |
| `vue-test-app/src/views/agent/AgentWorkbench.vue` | Dify citation/index.tsx的来源单独展示 | 文档ID/版本/片段/hash、转义正文、编码路由；不执行引用中的HTML，不伪造历史版跳转 |
| `vue-test-app/src/router/index.js`、`src/views/dashboard/IndexView.vue` | 本项目现有受保护路由与RuoYi界面入口模式 | 仅添加/interview及入口，不另建权限体系 |
| `vue-test-app/e2e/interview.spec.js`、`e2e/knowledge-citations.spec.js` | Playwright tests/page/page-route.spec.ts与既有agent-workbench.spec.js | 真浏览器验证上传/续答/错误和引用转义；API/模型明确fixture。修正测试route只拦截/api，避免误拦/src/api模块 |
| `docs/agent/{tool-catalog,interview-guide,workflow-guide}.md`、`docs/api/agent-*.json`、`docs/api/java-internal.md`、`docs/deployment/local-development.md`、`docs/testing/test-report.md`、`docs/refactoring/{progress.md,verification.json,agent-enrichment-20261201.md}`、`agent-service/README.md` | 从上述实际源码、工厂生成OpenAPI和实测结果整理 | 记录能力、接口与离线限制，不扩展替代方案 |

Java `...` 主源码指 `src/main/java/com/javaee/documentservice`，测试指 `src/test/java/com/javaee/documentservice`。

## 审查修复

1. 评论身份/文档归属9项红灯→绿灯；工具合同20项红灯→绿灯；knowledge.query原先缺answer字段，先失败再返回实际来源与回答。
2. 浏览器夹具最初宽泛匹配误拦/src/api模块，已限定应用/api前缀；临时移除新页面/引用区后的有效红灯3失败，恢复实现后全套7通过。
3. 面试历史与普通会话隔离：撤销简历权限后普通会话旁路先复现，再通过独立键与索引修复；API验证通用history路径404。
4. 过期锁的旧回答覆盖报告先复现；WATCH锁key/token后事务提交修复，旧请求返回冲突且完整报告保留。独立只读审查复核原场景不再成立。
