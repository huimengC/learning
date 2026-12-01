# 代码精简与启动复核（2026-12-01）

按用户要求检查重复、废弃和难读代码，只做构建与启动冒烟，不运行全面测试。本轮基线为本地提交 b9bc80f；不改变架构、Agent工具合同或原业务权限。

## 清理与逐文件参考

| 文件 | 实际参考、必要适配 | 未采用及原因 |
| --- | --- | --- |
| `common/src/main/java/com/javaee/common/security/StorageBucketPermissionService.java` | 将基线中file-service的BucketPermissionService原样迁至已有common模块；删除document-service的相同副本。参考RuoYi `ruoyi-framework/src/main/java/com/ruoyi/framework/web/service/PermissionService.java` 集中权限判断、yudao-cloud `yudao-framework/yudao-spring-boot-starter-security/src/main/java/cn/iocoder/yudao/framework/security/core/util/SecurityFrameworkUtils.java` 读取认证上下文。保留本项目桶映射、默认拒绝、本人桶和管理员规则 | 不引入Shiro、yudao租户/ORM或新权限模型。AI服务的RequestUserContext适配不同，保留其实现；新类名避免同名Bean冲突 |
| `file-service/.../service/impl/FileServiceImpl.java`、`document-service/.../service/impl/DocumentContentServiceImpl.java` | 仅改为注入上述公共类，HTTP接口与存储流程不变 | 不合并两个微服务或更改存储事务 |
| `file-service/.../security/BucketPermissionService.java`、`document-service/.../security/BucketPermissionService.java` | 删除重复文件，实际校验实现迁至common，不是删除鉴权 | 不保留空壳继承/代理包装 |
| `file-service/src/test/java/com/javaee/fileservice/service/FileStorageBoundaryTest.java` | 随共享类迁移更新原测试中的类型/import，保留场景 | 本轮仅编译测试源文件，未重新执行整套测试 |
| `user-service/.../config/SecurityConfig.java`、`file-service/.../config/SecurityConfig.java` | 参考yudao-cloud同security starter的 `config/YudaoSecurityAutoConfiguration.java#passwordEncoder` 单个BCrypt Bean；保留passwordEncoder名称，返回具体类型以满足现有注入 | 删除重复创建同类编码器的bCryptPasswordEncoder方法；不改变算法、强度或用户密码 |
| `common/.../utils/{DateUtils,FileUtils}.java`、`file-service/.../util/{Md5Utils,PathUtils}.java`、`document-service/.../util/DiffUtil.java` | 对基线实际类、import及调用检索后删除无调用工具。common.FileUtils与实际使用的fileservice.util.FileUtils区分核对；后者保留 | 不把无调用功能搬到新抽象，也不删除实际文档比较服务 |
| `agent-service/app/{main,interview}.py`、`app/tools/catalog.py` | Dify `api/core/tools/entities/tool_entities.py`、`api/services/conversation_service.py` 与 `api/.ruff.toml`（120列）及其pyproject中的Ruff。展开一行多语句、整理import；InterviewService.list的嵌套推导式改为顺序遍历和明确的summary字段 | 不新增框架/运行依赖、不改变工具schema/会话隔离/锁事务；除list遍历外，忽略import排列后AST与基线一致 |
| `vue-test-app/src/views/editor/EditorView.vue` | 对本地实际Vue脚本/模板绑定检索，删除无调用typeEffect定时器函数，保留既有SSE显示 | 不修改编辑、保存、版本或Agent交互合同 |
| 本记录、`docs/refactoring/{progress.md,verification.json}`、`docs/testing/test-report.md` | 依据本轮构建日志与实际HTTP结果，区分此前全面测试和本轮冒烟 | 不将历史122/75/7项重新标记为本轮测试结果 |

Java `...` 为对应模块的 `src/main/java/com/javaee/{fileservice,documentservice,user,common}`。所有删除均可从基线Git历史恢复。独立Agent服务携带的Core wheel/依赖约束及测试副本按原独立部署要求保留，没有用跨项目路径取代。

参考固定提交：RuoYi `d6708994364bfbb472c96380d6129e24303b3228`；yudao-cloud `ac93202099e5fb2ddcd95413f4146506dedf34d7`；Dify `3358a6858e1220c50809f8bfbf4b85fbd01cb500`。本轮已重新阅读本地Git参考检出中的上述实际文件。[Dify格式配置](https://github.com/langgenius/dify/blob/3358a6858e1220c50809f8bfbf4b85fbd01cb500/api/.ruff.toml)；[yudao单编码器配置](https://github.com/YunaiV/yudao-cloud/blob/ac93202099e5fb2ddcd95413f4146506dedf34d7/yudao-framework/yudao-spring-boot-starter-security/src/main/java/cn/iocoder/yudao/framework/security/config/YudaoSecurityAutoConfiguration.java)。Dify plugins工具来源继续沿用 [Agent增强映射](agent-enrichment-20261201.md)，没有新接外部平台。

## 构建与启动结果

- Java21：全模块 `mvn -o -B '-DskipTests' clean package` 成功；收尾修改后 `package` 再成功。测试源文件正常编译，不执行用例。日志 `E:/refactor-evidence/simplification-docai-{build,final-build}.log`。
- Vue：`npm run build` 成功，保留已有大bundle提示。最终日志 `E:/refactor-evidence/simplification-vue-final-build.log`。
- 实际启动user/file/ai/document/gateway五个Java进程，Python API和worker；连接隔离MySQL、Redis8.4、RabbitMQ、MinIO。没有修改已有业务基础设施。
- 真实网关注册/BCrypt登录200、Agent工具查询200（普通用户35项）、文件上传200、Feign导入文档并读取正文200。共享桶权限类在实际文件与文档服务中完成装配和调用。
- 同步hm-dianping启动结果见其同名记录。汇总HTTP证据 `E:/refactor-evidence/simplification-startup.json`，检查后停止本轮测试进程和专用容器。

首次隔离启动脚本导入user.sql时，示例占位符不满足phone长度，已停止该导入；测试只使用其创建的表，并通过真实注册接口创建临时账户。没有将占位符当实际账号。首次冒烟误把文件异步删除202断言为200，已按现有Controller合同校正；最终冒烟通过。

本轮未运行全面回归、在线LLM、性能或生产部署验证；模型密钥仍未配置。JAR与Vue产物已更新，部署Docker时需按运行文档重新构建镜像，本轮不把旧镜像冒称为本次新产物。
