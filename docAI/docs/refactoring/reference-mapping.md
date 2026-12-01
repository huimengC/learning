> 本文件保留各阶段的检索与验证记录；早期的未验收范围是当时状态，最终结果以 [测试报告](../testing/test-report.md) 和 [执行记录](progress.md) 为准。

# docAI 阶段 0/1：代码上下文、参考映射与验证记录

本记录对应用户上传方案，不另行设计架构。实际修改目录为 `E:\myfile\docAI`，未推送远端。以下记录仅覆盖该代理负责的安全路由、身份来源及其测试；JWT 实现和 CI 由主线程另行记录。

## 已阅读的参考源（固定版本）

| 代号 | 仓库、提交 | 实际文件、符号 | 可借鉴点 | 本次不采用 |
| --- | --- | --- | --- | --- |
| RV-S | `yangzongzhuan/RuoYi-Vue` `c61d958abbe5b7fc125fbfd60dfdd6b85c36cb94` | `ruoyi-framework/src/main/java/com/ruoyi/framework/config/SecurityConfig.java` `filterChain` | 精确公开认证端点、按 HTTP 方法区分静态/公开规则、其他路径 authenticated；无状态 JWT Filter 链 | 不移植菜单、部门、后台完整 RBAC、RuoYi Logout/CORS Bean；保留当前业务路径和现有响应 |
| Y-G | `YunaiV/yudao-cloud` `ac93202099e5fb2ddcd95413f4146506dedf34d7` | `yudao-gateway/src/main/java/cn/iocoder/yudao/gateway/filter/security/TokenAuthenticationFilter.java` `filter`；`yudao-gateway/src/main/java/cn/iocoder/yudao/gateway/util/SecurityFrameworkUtils.java` `removeInternalHeaders` | 在所有分支前清除外来内部身份头，随后只根据验证后的身份重新设置 | 不采用 OAuth2 introspection、tenant、多租户、本地令牌缓存；现有 JwtUtils 仍本地验签 |
| Y-U | 同 Y-G | `yudao-framework/yudao-spring-boot-starter-security/src/main/java/cn/iocoder/yudao/framework/security/core/util/SecurityFrameworkUtils.java` `getAuthentication/getLoginUser/getLoginUserId` | 用户身份来自 Spring Security 上下文，不从请求头推断 | 保留本项目 Long principal 和 UserBucketUtils；不移植 LoginUser DTO/租户 |
| Y-TG | 同 Y-G | `yudao-gateway/src/test/java/cn/iocoder/yudao/gateway/filter/security/TokenAuthenticationFilterTest.java` `testFilter_noToken/testFilter_validToken/doFilterAndGetHeaders` | MockServerWebExchange + AtomicReference 捕获实际过滤后交换对象，检查伪造头/合法身份 | 测试本项目 JWT，而非 OAuth2 缓存；拒绝策略保持本项目网关 401 |
| Y-TM | 同 Y-G | `yudao-framework/yudao-spring-boot-starter-web/src/test/java/cn/iocoder/yudao/framework/web/core/handler/GlobalExceptionContentTypeResolverTest.java` `setUp/tearDown` | AnnotationConfigWebApplicationContext、MockServletContext、MockMvc 轻量真实 MVC 上下文 | 不启动数据库、Nacos、RabbitMQ；不采用其 SSE异常处理场景 |
| Y-TS | 同 Y-G | `yudao-module-pay/yudao-module-pay-server/src/test/java/cn/iocoder/yudao/module/pay/controller/admin/wallet/PayWalletRechargeControllerSecurityTest.java` `loginAdmin/tearDown`及有权限、匿名测试 | 真安全拦截、显式设置已认证用户、测试后清空 SecurityContext | 不采用钱包权限、PermissionCommonApi；测试本项目真实 Web FilterChain |
| J-T | `jwtk/jjwt` 0.11.5 `2c6bdb1d82780b950b9a1736844f222013658b02` | `impl/src/test/groovy/io/jsonwebtoken/JwtsTest.groovy` `testRS256/testRsa` | `Keys.keyPairFor(RS256)`生成测试临时钥匙、公钥验签 | 不在生产自动生成密钥；测试钥匙只存在内存 |
| S-T | Spring Security（主线程下载的实际源码 `E:\refactor-references\stage0\RsaKeyConvertersTests.java`） | `core/src/test/java/org/springframework/security/converter/RsaKeyConvertersTests.java` `pkcs8WhenConvertingPkcs8PrivateKeyThenOk/x509WhenConvertingX509PublicKeyThenOk` | PKCS8/X509 PEM 格式与内存资源加载验证 | 不复制固定测试私钥，不提交生产私钥；来源版本由主线程 JWT 映射补足 |

## 每个新增或修改文件的映射

所有路径相对于 `docAI/`。新增测试的测试端点仅在测试上下文中注册，不成为产品 API。

| 文件 | 参考 | 借鉴与必要适配 | 未采用部分及原因 |
| --- | --- | --- | --- |
| `user-service/src/main/java/com/javaee/user/config/SecurityConfig.java` | RV-S | 仅 POST login/register/refresh 公开，删除 `/api/users/**` 的匿名许可；保留其余现有规则 | 不移植 RuoYi 后台权限体系，本阶段只收紧已有认证边界 |
| `file-service/src/main/java/com/javaee/fileservice/config/SecurityConfig.java` | RV-S | 删除 `/api/files/**` 匿名许可，落入既有 authenticated | 文件资源归属继续使用现有业务服务，未添加新角色设计 |
| `document-service/src/main/java/com/javaee/documentservice/config/SecurityConfig.java` | RV-S | 删除 `/api/documents/**` 匿名许可，保留现有 JWT 过滤器 | WebSocket 另需完整 CONNECT/SUBSCRIBE/来源策略，本次未改 |
| `ai-service/src/main/java/com/javaee/aiservice/config/SecurityConfig.java` | RV-S | 删除 `/api/ai/agent/**` 匿名许可，其他现有业务继续 authenticated | 未迁移 Agent/WS，不复制后台菜单权限 |
| `gateway-service/src/main/java/com/javaee/gateway/filter/AuthGlobalFilter.java` | Y-G、RV-S | 先删除 X-User-Id/X-Username/X-Role 全部值；公开路径仅精确 POST；验证后才重建身份头；保留 Bearer 转发 | 不采用 yudao 的无效 Token 继续转发策略，保持本项目网关 401；未增加第二个 Reactive 认证栈 |
| `document-service/src/main/java/com/javaee/documentservice/security/RequestUserContext.java` | Y-U | 只从已认证且非匿名的 SecurityContext principal 解析 Long；删除 header fallback | 不引入 yudao LoginUser，继续现有 BusinessException |
| `file-service/src/main/java/com/javaee/fileservice/controller/FileController.java` | Y-U | upload/download/delete 事件 userId 改用已认证 principal；保留旧 X-User-Id 参数签名但忽略其值 | 未改变存储实现及 MQ 失败处理，未新增身份包装层 |
| `file-service/src/main/java/com/javaee/fileservice/config/FileStorageConfig.java` | Y-U | 删除匿名时按 X-User-Id 选用户桶的 fallback；已认证 principal 仍映射 UserBucketUtils，非请求后台上下文仍沿用既有配置桶 | 未新增桶模型或权限规则；不把请求头当委托凭证 |
| `user-service/src/test/java/com/javaee/user/config/SecurityConfigTest.java` | Y-TM、Y-TS、J-T、S-T | 实际 SecurityConfig+FilterChain 的匿名、非法/合法JWT、公开接口方法及后缀用例；临时RSA内存PEM | 无外部数据库/MQ；测试路由替身不宣称覆盖业务资源授权 |
| `file-service/src/test/java/com/javaee/fileservice/config/SecurityConfigTest.java` | Y-TM、Y-TS、J-T、S-T | 同上，覆盖真实文件服务过滤链 | 同上 |
| `document-service/src/test/java/com/javaee/documentservice/config/SecurityConfigTest.java` | Y-TM、Y-TS、J-T、S-T | 同上，覆盖真实文档服务过滤链 | 同上 |
| `ai-service/src/test/java/com/javaee/aiservice/config/SecurityConfigTest.java` | Y-TM、Y-TS、J-T、S-T | 同上，覆盖真实Agent API过滤链 | 同上 |
| `gateway-service/src/test/java/com/javaee/gateway/filter/AuthGlobalFilterTest.java` | Y-TG、J-T、S-T | 精确POST公开、伪造身份头清理、无/坏Token拒绝、合法Token身份头替换（含多值）、Authorization保留 | 不依赖 Nacos/MQ/网络，不宣称验证整体WebFlux链 |
| `document-service/src/test/java/com/javaee/documentservice/security/RequestUserContextTest.java` | Y-U、Y-TS | 匿名伪造头不得建立身份，合法 principal 优先且身份保持 | 只测身份解析，不模拟整套权限API |
| `file-service/src/test/java/com/javaee/fileservice/controller/FileControllerIdentityTest.java` | Y-U、Y-TS；现有 `DocumentServiceImplTest` 的注入与捕获副作用模式 | 捕获 upload/download/delete 实际MQ消息，证明actor来自principal而非999伪造头 | Mock 业务服务/消息端口以隔离外部资源，不模拟权限结果 |
| `file-service/src/test/java/com/javaee/fileservice/config/FileStorageConfigTest.java` | Y-U、Y-TS | 证明匿名伪造头无法选user-999；合法principal仍选真实用户桶 | 不启动MinIO，不声称存储集成通过 |

## 已跟踪的身份与权限调用链（上下文事实）

- 原始 `JwtUtils.java:22-23` 是硬编码共享 HMAC key；原 `parseToken:88-97` 把解析异常转成 TokenException。该文件本代理不修改，RS256 与外部配置实现由主线程负责。
- Servlet `JwtAuthenticationFilter.doFilterInternal:28-64` 从 Bearer 验证，成功才将 Long userId 放入 SecurityContext；失败清空上下文，继续过滤链。新增测试使用各模块真实 SecurityConfig 与该真实过滤器，未跳过链。
- 网关 `AuthGlobalFilter.filter` 自行负责 JWT 验证和 401；其 WebFlux SecurityConfig 仍 `anyExchange().permitAll()`。本次验证边界是 GlobalFilter，而非新增 Reactive AuthenticationManager。公开接口先清理伪造身份头，即便无需令牌也不会带入被信任的身份。
- 文件 `FileServiceImpl.upload:54-56`、`download:283-285`、`delete:349-351` 均先调用 `assertMinioBucketAccess`；该函数 `:829-832` 仅在 storageType=minio 时调用 `BucketPermissionService.assertCanAccess`。该服务 `:27-42` 允许管理员、当前用户桶或配置授权组，其余抛 SecurityException；当前用户桶通过已认证非匿名 principal 与 UserBucketUtils 绑定（`:62-70`）。本次改动没有替换这条调用链。**本地存储模式没有相同桶权限调用，不能据此宣称所有存储模式资源级授权已完成。**
- 现有 FileStorageConfig.currentUserId 原始 fallback 允许从请求头选桶；本次已在单元测试观察该行为，再删除该身份来源。
- 文档 FeignAuthForwardConfig 仍转发 Authorization 和原 X-User-Id。本次未修改：下游已收紧为 JWT principal，独立服务身份及用户委托 token 尚需后续实现。不得将现状描述为内部服务身份已完成。
- WS `/ws/**` 规则、origin `*`、CONNECT/SUBSCRIBE 资源授权及 Agent全局topic本次未修改；这些仍是用户方案中的后续未验收内容。

## Dify / Dify Plugins 实际参考和缺口

- `langgenius/dify` commit `3358a6858e1220c50809f8bfbf4b85fbd01cb500`，本地 `E:\refactor-references\dify`。
  - `api/libs/passport.py` `PassportService.issue/verify`：外部 dify_config.SECRET_KEY + HS256；verify 将 PyJWT 有类型异常转换为 Unauthorized。**不是RS256参考**。
  - `api/libs/jws.py` `KeySet/sign/verify`：kid/aud/ttl、严格算法列表、无未知kid回退；仍为HS256。
  - `api/libs/rsa.py` `generate_key_pair/encrypt/decrypt`：RSA2048用于租户凭据加密及存储，不是JWT签发；本次不挪作RS256依据。
  - `api/configs/feature/__init__.py` `SecurityConfig.SECRET_KEY`：Pydantic Settings 环境配置；本次不导入其租户凭据管理、SaaS平台。
  - `api/core/tools/tool_manager.py` `ToolManager`/`WorkflowToolRuntimeSpec`：provider注册与工具运行时契约；依赖Dify模型、SQLAlchemy、plugin daemon，不宜复制进当前项目。
  - `api/core/workflow/graph_topology.py` `WorkflowGraphTopology.from_graph/is_upstream`：工作流图中节点与边解析和依赖关系；不是LangGraph StateGraph代码。
  - `api/core/workflow/nodes/human_input_v2/runtime.py` `HumanInputRuntime.prepare_form`：run绑定的审批生命周期、已持久化form、SecretStr token、异常HumanInputDeliveryError；不是Redis Lua一次消费审批令牌直接实现。
- `langgenius/dify-official-plugins` commit `bac6a2447391a0a19bbe8ac00e145a13147a0d18`，本地 `E:\refactor-references\dify-official-plugins`。
  - `agent-strategies/cot_agent/strategies/function_calling.py` `FunctionCallingParams/FunctionCallingAgentStrategy._invoke`：Pydantic参数、迭代预算、session.model.llm、session.tool.invoke与有类型ToolInvokeMessage；依赖Dify插件SDK，不是FastAPI+LangGraph服务。
  - `agent-strategies/cot_agent/strategies/tool_allowlist.py` `filter_allowed_tools/allowed_tool_names`：按工具identity.name过滤。其空allowlist表示不限制；本项目不能直接当作安全白名单语义复制，必须依业务权限契约适配。
- 已检索上述Dify workflow目录、插件agent-strategies目录，未找到 `langgraph` / `StateGraph` / Redis LangGraph checkpoint直接实现。**这是已检索范围内的缺口，不是四个仓库全球范围不存在的证明。**用户最新允许其他高质量GitHub参考，主线程可继续定位 LangGraph 官方代码；本代理没有自写Runtime、替换架构或伪造参考映射。
- Feign starter当前树中实际Java仅package-info；身份转发参考实际位于security/core/rpc/LoginUserRequestInterceptor.java，该实现从SecurityContext取LoginUser。尚未找到与本项目 FULL日志/Retryer 配置直接对应文件，因此本代理没有猜写Feign配置。

## 红绿验证记录

执行使用离线Maven，测试没有连接数据库、Redis、MQ或MinIO。

1. `mvn -o -fae -pl user-service,file-service,document-service,ai-service -am '-Dtest=SecurityConfigTest' '-Dsurefire.failIfNoSpecifiedTests=false' test`
   - 红：user 4例3失败、file/ai/document 各3例2失败；匿名与无效Token实际200，公开错误方法也200。日志 `docai-security-red.log`。
2. `mvn -o -fae -pl document-service,gateway-service -am '-Dtest=RequestUserContextTest,AuthGlobalFilterTest' '-Dsurefire.failIfNoSpecifiedTests=false' test`
   - 红：文档2例1失败、网关3例3失败；匿名头建立身份、protected路径被白名单放行、伪造头未清除。日志 `docai-identity-red.log`。
3. `mvn -o -pl file-service -am '-Dtest=FileControllerIdentityTest' '-Dsurefire.failIfNoSpecifiedTests=false' test`
   - 红：3例均失败，actor实际999；绿：3例通过。日志 `docai-file-identity-red.log` / `docai-file-identity-green.log`。
4. `mvn -o -pl file-service -am '-Dtest=FileStorageConfigTest' '-Dsurefire.failIfNoSpecifiedTests=false' test`
   - 红：2例1失败，期望shared-bucket、实际user-999。日志 `docai-bucket-identity-red.log`。
5. 安全路由、身份来源修复后，首次绿色 `docai-security-green.log`：20例通过（含原AI RequestUserContextTest 2例）。随后主线程RS256签名迁移，新增5个测试类已改用内存临时RSA PEM初始化。
6. 最终合并选择命令：
   `mvn -o -fae -pl user-service,file-service,document-service,ai-service,gateway-service -am '-Dtest=SecurityConfigTest,RequestUserContextTest,AuthGlobalFilterTest,FileControllerIdentityTest,FileStorageConfigTest' '-Dsurefire.failIfNoSpecifiedTests=false' test`
   - **25例通过，0失败/错误/跳过，BUILD SUCCESS**（user4 + file8 + ai5 + document5 + gateway3）。日志 `docai-security-final.log`。

## 未验收的范围

未验证真实端口暴露、数据库/存储跨用户操作、WebSocket订阅、内部服务身份、密钥部署、Nacos、Sentinel、Agent迁移、RAG、完整回归及负载测试。不能将本次受保护路由及身份来源测试表述为整个阶段1已完成。


## 主执行器补充的逐文件映射

- `common/src/main/java/com/javaee/common/utils/JwtUtils.java`：RuoYi-Vue `c61d958abbe5b7fc125fbfd60dfdd6b85c36cb94` 的 `ruoyi-framework/src/main/java/com/ruoyi/framework/web/service/TokenService.java` 的令牌声明与外部配置模式；RSA 的直接实现来自 jwtk/jjwt **0.11.5 / 2c6bdb1d82780b950b9a1736844f222013658b02** 的 `impl/src/test/groovy/io/jsonwebtoken/JwtsTest.groovy#testRsa/testRS256` 与 `README.md` 的公钥验签/标准声明/required claims 示例。适配：保留原静态调用API与错误枚举，私钥仅签发、公钥仅验签，锁定RS256并验证issuer/audience，access与refresh用途区分；不采用RuoYi的Redis在线会话模型或JJWT测试中的自动生产密钥生成。令牌错误仍返回TokenException；配置错误显式失败，不回退旧密钥。
- `common/src/main/java/com/javaee/common/utils/JwtKeyConfiguration.java`：上述 RuoYi TokenService 的 @Value 外部配置，yudao `yudao-framework/yudao-spring-boot-starter-security/src/main/java/cn/iocoder/yudao/framework/security/config/YudaoSecurityAutoConfiguration.java` 的AutoConfiguration；PEM直接调用 spring-projects/spring-security **6.2.0** 的 `core/src/main/java/org/springframework/security/converter/RsaKeyConverters.java#pkcs8/x509`，不复制或自编密钥解析器。适配资源关闭、可选私钥、必要的公私钥配对检查；不采用自动创建密钥或默认秘钥。
- `common/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`：yudao同一security starter的同名资源文件；只注册本项目JWT配置，不引入整个starter和权限RPC。
- `common/src/test/java/com/javaee/common/utils/JwtUtilsTest.java`：JJWT同提交 `JwtsTest#testRsa/testParseForgedRsaPublicKeyAsHmacTokenVerifiedWithTheRsaPublicKey`，Spring Security 6.2.0 `core/src/test/java/org/springframework/security/converter/RsaKeyConvertersTests.java`；适配JUnit5/AssertJ及临时内存PEM，测试签名用途和真实错误边界，未使用固定生产私钥。
- `user-service/src/main/java/com/javaee/user/service/impl/UserServiceImpl.java`：Dify `api/services/account/login_service.py#refresh` 区分刷新凭据与普通访问凭据，结合上述JJWT声明校验；只把refresh入口改成读取经过用途校验的refresh身份，不替换现有用户数据库或登录逻辑。此处不引入Dify完整session rotation体系。
- `docker-compose-jwt.yml`：docker/awesome-compose 的 `nginx-flask-mysql/compose.yaml` 实际secrets/file与按服务挂载模式；基于本项目服务名适配。只向user分配私钥，其余仅公钥。未采用示例数据库、网络、root密码或镜像。配置文件外置到运行环境，不在Git存储PEM。
- `docker-compose-services.yml`：保留原有服务/部署策略，仅为五个含`${...}`的flow sequence constraint字符串加引号，修复Compose实测解析错误。外部secrets模式与上条相同；未替换已有镜像与部署节点。
- `.github/workflows/maven-baseline.yml` 与 `docs/refactoring/*` 的来源/未采用范围见 `progress.md`。`running.md` 中接口和配置来源为当前已测试的上述源码，不宣称完成新Agent协议。

新增补充来源的必要性：四个指定仓库未找到RS256直接实现；用户最后指示以实际检索内容为准，并允许其他高质量仓库，因此选择项目本来使用的JJWT及Spring Security官方代码，不改变JWT库或额外引入认证服务器。外部来源许可证：JJWT/Spring Security Apache-2.0，Docker Awesome Compose Apache-2.0；RuoYi/Yudao来源许可保留在参考工作副本中，未复制整套框架。Dify/插件只用于所列行为参考，没有复制其平台代码。


## 2026-11-30 Feign治理补充

- common/src/main/java/com/javaee/common/config/FeignGlobalConfig.java：Spring Cloud OpenFeign v4.1.0 spring-cloud-openfeign-core/src/main/java/org/springframework/cloud/openfeign/FeignClientsConfiguration.java#feignRetryer，采用官方NEVER_RETRY默认，避免写操作网络异常造成重复副作用；Logger.NONE关闭认证头/正文日志；2秒连接、5秒读取按用户方案普通工具调用边界适配，禁用自动跨地址重定向。保留配置Bean接口，不引入官方其它编码器/客户端/自动配置体系，不加无依据降级。
- common/src/test/java/com/javaee/common/config/FeignGlobalConfigTest.java：OpenFeign/feign 12.5 core/src/test/java/feign/FeignTest.java#ensureRetryerClonesItself（真实Feign builder+retryer+请求次数断言），适配为内存Client抛IOException测试写入只发起一次，并捕获Logger验证不含Authorization凭据；未采用外部网络测试服务器。红灯2失败、绿灯2通过，联合JWT测试13通过。原始参考副本E:/refactor-references/stage0/FeignClientsConfiguration.java及FeignTest.java；证据E:/refactor-evidence/feign-{red,green}.log。


## 2026-11-30 委托能力、协作消息与Agent路由

- common/utils/JwtUtils.java 与对应JwtUtilsTest：yudao-cloud同固定提交的 yudao-module-system/yudao-module-system-server/src/main/java/cn/iocoder/yudao/module/system/service/oauth2/OAuth2TokenServiceImpl.java#createAccessToken/createOAuth2AccessToken传递授权scopes，结合JJWT标准自定义声明API。将原方案工具能力放入access JWT的scope字符串，refresh不带工具能力；没有新增OAuth2服务器或以scope替代业务所有权。红灯scope缺失、绿灯JWT+Feign13项。
- document-service/config/WebSocketConfig.java：Spring Framework官方 framework-docs/modules/ROOT/pages/web/websocket/stomp/authentication-token-based.adoc 的ChannelInterceptor/CONNECT/setUser真实示例（https://docs.spring.io/spring-framework/reference/web/websocket/stomp/authentication-token-based.html）；yudao-cloud yudao-framework/yudao-spring-boot-starter-websocket/src/main/java/cn/iocoder/yudao/framework/websocket/core/security/LoginUserHandshakeInterceptor.java的身份只来自服务端认证原则；权限复用现有DocumentAccessService的owner/editor/viewer规则。适配SockJS在STOMP CONNECT头验JWT，禁止匿名订阅和向broker直接广播，按真实documentId校验读写权限，配置化明确来源白名单。没有采用URL传JWT、全局匿名订阅或完整yudao用户模型。错误在消息边界显式抛出，不吞异常。
- document-service/config/WebSocketConfigTest.java：yudao同模块LoginUserHandshakeInterceptorTest的匿名/合法用户测试模式，配合Spring官方实际ChannelRegistration拦截器。使用真实JwtUtils与捕获的真实配置拦截器，权限测试只mock DB/访问服务边界，验证传入实际JWT身份而非客户端userId。3项CONNECT红绿，扩展后7项消息权限+原SecurityConfig3项共10通过，日志websocket-{red,green,permissions}.log。
- gateway-service/config/GatewayConfig.java：本项目现有RouteLocatorBuilder配置与yudao-cloud yudao-gateway/src/main/resources/application.yaml按业务域优先路由的真实配置。Python兼容路径必须先于广泛/api/ai/**，新建独立agent-uri属性；普通文本路由保留Java，不复制yudao灰度负载均衡实现。
- gateway-service/config/GatewayAgentRouteTest.java：yudao TokenAuthenticationFilterTest的MockServerWebExchange模式，适配为真实PathRoutePredicateFactory选择器和首匹配路由断言，红灯实际ai错误匹配、绿灯新路由+原gateway认证4项。源码参考快照仍位于E:/refactor-references。


## 2026-11-30 内部服务身份与批注授权

- common/config/security/JwtAuthenticationFilter.java：Dify 3358a6858e1220c50809f8bfbf4b85fbd01cb500 api/controllers/inner_api/wraps.py#inner_api_only/agent_inner_api_only 的独立共享服务凭据边界，保留yudao TokenAuthenticationFilter的用户认证/上下文处理。适配为X-Service-Token与DOC_AI_AGENT_SERVICE_TOKEN，常量时间比较，服务身份不代替用户Bearer；现有用户REST仍使用原JWT，/api/internal/agent/*强制服务凭据。不采用Dify旧SHA1签名或无效身份穿透逻辑。AgentServiceIdentityTest使用MockHttpServletRequest/Response证明未知服务拒绝、internal不能缺服务凭据、服务凭据本身不创建用户，3项红绿；联合JWT/Feign16通过。
- document-service/controller/AnnotationController.java：yudao-module-pms/yudao-module-pms-server/src/main/java/cn/iocoder/yudao/module/pms/controller/admin/kb/interaction/PmsKnowledgeDocumentCommentController.java#createDocumentComment/deleteDocumentComment 使用getLoginUserId身份传递；现有DocumentAccessService精确read/write权限复核。必要适配：移除硬编码user1，用户来自既有RequestUserContext，路径文档ID覆盖DTO输入，子资源批注必须属于该文档。没有迁入PMS菜单/后台RBAC或用户批量装配。AnnotationAuthorizationTest依现有Mockito服务边界测试结构验证真实actor、外文档拒绝、权限先于查询与更新权限，4项红绿，联合协作/文档15通过。
- gateway GatewayConfig/AuthGlobalFilter及对应测试：继续适配Spring STOMP官方代码示例及yudao网关域路由。SockJS HTTP传输入口仅/ws/collaborate和子路径放行（先清伪造头），真正身份在后端STOMP CONNECT校验；不放行相似前缀或其它REST。新增document-ws路由，后端按document ID校验订阅与发送；没有重新信任匿名主题。红灯原路由缺失及HTTP误拦截，绿灯5项。


## 2026-11-30 主线程接手文件元数据边界

- file-service/service/impl/FileMetadataServiceImpl.java：yudao-cloud ac93202099e5fb2ddcd95413f4146506dedf34d7 yudao-module-infra/yudao-module-infra-server/src/main/java/cn/iocoder/yudao/module/infra/service/file/FileServiceImpl.java#createFile/getFilePage及对应FileServiceImplTest，采用真实持久化结果/明确异常，不造文件或目录。适配现有FileMetadataService/Mapper/Result接口，所有存储模式按认证用户bucket过滤；原始排序字符串改为实体字段白名单；分页限制与目录路径依据实际API输入边界；目录从真实元数据汇总。未引入其管理后台、配置中心或整个FileClient体系。FileMetadataBoundaryTest：5项先红后绿（DB读写失败、跨用户本地元数据、原始排序SQL、虚构目录），联合既有身份测试10通过，日志file-metadata-{red,green}.log。
- file-service/service/impl/FileServiceImpl.java：同源FileServiceImpl的权威元数据依赖；LocalFileClient.java#getFilePath与FilePathUtils.java#validatePath为本地根目录规范化检查的直接参考。下载先获取真实元数据并检查其bucket，不能由未跟踪文件ID猜本地路径；上传元数据保存异常必须传播。FileStorageBoundaryTest沿上述FileServiceImplTest和LocalFileClient真实临时目录测试模式，覆盖DB失败不能假成功、外bucket本地文件、缺少元数据、路径越界。当前修复仅覆盖这些边界，完整分片隔离/Outbox存储补偿仍未实施，不能据此称为文件一致性重构完成。日志file-storage-{red,green}.log，4项+metadata5项9通过。

## 最终逐文件来源补全

- `common/src/test/java/com/javaee/common/config/security/AgentServiceIdentityTest.java`：Dify固定提交 `api/controllers/inner_api/wraps.py#inner_api_only` 的独立服务身份边界；yudao-cloud固定提交 `yudao-gateway/src/test/java/cn/iocoder/yudao/gateway/filter/security/TokenAuthenticationFilterTest.java` 的真实过滤器、mock请求、捕获后续调用模式。适配Servlet MockHttpServletRequest/Response及原JwtAuthenticationFilter；验证未知服务401、缺失服务401、合法服务凭据不能创建用户身份。不移植完整OAuth2/RPC/缓存会话。
- `ai-service/src/test/java/com/javaee/aiservice/config/LegacyAgentRetirementTest.java`：Dify/LangGraph职责迁移边界见legacy-agent-retirement.md；实际Spring扫描API额外核对Spring Framework v7.0.11 `spring-context/src/test/java/org/springframework/context/annotation/ClassPathScanningCandidateComponentProviderTests.java#defaultsWithScan/testDefault`。适配扫描本项目实际组件并验证旧执行/RAG组件缺席、普通ChatService保留；不采用上游示例业务包或索引器。这是退出边界的回归验证，不重建旧实现。
- `docs/api/java-internal.md`、`docs/agent/workflow-guide.md`、`docs/deployment/production.md`、`docs/deployment/local-development.md`、`docs/runbooks/agent-recovery.md`、`readme.md`、`DEPLOY.md`、`INSTALLATION_AND_USAGE.md`：从已验证的本项目控制器/DTO/配置/工作流及上述GitHub映射整理当前命令、升级边界与限制；旧文档增加当前入口，不继续将旧Java Agent作为运行路径。不增加新方案或未实现功能。

- `docker-compose-infra.yml`、`docker-compose-gate-user.yml`、`docker-compose-monitoring.yml`：沿用本表已读取的 Compose 实际配置/已有 services 修复方式，只给含 ${...} 的 flow sequence 节点约束字符串加引号。最终完整 YAML 解析暴露旧文件同类语法错误，修复后通过；没有改变节点约束含义、镜像/业务参数或启动旧监控。新部署仍使用 local-development.md 指定组合。
