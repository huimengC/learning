# hm Agent Java 接入：逐文件参考映射

日期2026-11-30。Java保存业务权威状态；Python只调用受控HTTP工具，不能访问业务MySQL或直接预扣库存。

已读取参考：

- RuoYi-Vue @c61d958abbe5b7fc125fbfd60dfdd6b85c36cb94 `ruoyi-framework/.../web/service/TokenService.java` 外部配置与已登录身份签发；`ruoyi-system/.../service/impl/SysNoticeServiceImpl.java` 与 `resources/mapper/system/SysNoticeMapper.xml` 已发布内容查询、参数化插入。
- yudao-cloud @ac93202099e5fb2ddcd95413f4146506dedf34d7 `yudao-module-mall/yudao-module-trade-server/.../service/order/TradeOrderQueryServiceImpl.java#getOrder(userId,id)` 资源归属检查；`yudao-framework/yudao-spring-boot-starter-security/.../core/util/SecurityFrameworkUtils.java` 认证上下文身份；已有 `GlobalExceptionContentTypeResolverTest`/安全拦截测试的真实MVC配置方式。
- JJWT @2c6bdb1d82780b950b9a1736844f222013658b02 (0.11.5) `impl/src/test/groovy/io/jsonwebtoken/JwtsTest.groovy#testRsa` 与 README：RSA私钥签发、公钥校验、issuer/audience/custom claim；Spring Security `core/.../converter/RsaKeyConverters.java` 及测试：直接调用现成PEM转换器，不另造密码学。
- 原hm `MvcConfig`、`RefreshTokenInterceptor`、`UserHolder`、`ShopController`、`VoucherController`、`VoucherOrderServiceImpl`：保持Redis登录态、业务返回结构与商户/券查询行为。

| 新增/修改文件 | 具体参考点 | 本项目必要适配；未采用部分 |
| --- | --- | --- |
| `agent/AgentDelegationSecurity.java` | RuoYi外部密钥配置；JJWT testRsa；Spring RSA转换器 | 基于真实UserHolder签5分钟RS256JWT，固定iss/aud/token_use/scope/jti；单独服务凭据常量时间比较；不采用RuoYi的HS签名、自动生产密钥或用户名请求头。 |
| `agent/AgentInternalInterceptor.java` | 原hm拦截器与yudao验证后身份上下文 | 双凭据+scope校验后仅在request属性写actor；不接受X-User-Id，不使用LLM参数身份。 |
| `agent/AgentBridgeConfiguration.java` | 原MvcConfig拦截器注册 | internal路径由新拦截器全覆盖，独立开关；无多余框架。 |
| `agent/AgentTokenController.java` | RuoYi登录后token签发、原UserHolder | `/api/v1/agent/token`保留旧登录拦截，无客户端userId字段。 |
| `agent/AgentBusinessController.java` | 原Shop/Voucher查询；yudao订单owner；RuoYi公告CRUD | 只读工具委托现有Java业务；订单资源再次归属检查；政策只返回真实已发布行；反馈真实表写入且每用户请求key幂等。未移入商城支付/组织模型，未假造FAQ或订单内容。 |
| `config/MvcConfig.java` | 原拦截顺序 | 只对internal排除旧Redis登录拦截，交由启用时的新双身份拦截器；相关Controller也在同开关下注册。 |
| `db/migration/V4__customer_agent_support.sql` | RuoYi公告发布字段/插入；已有用户归属、订单幂等约束 | 独立customer政策/反馈表，默认无政策，反馈owner由认证身份写入。参考仓没有直接面向本项目的客服反馈模型；此处按公告持久化/用户归属/请求幂等模式做最小领域适配，不谎称复制现成客服系统。 |
| `agent/AgentBusinessSecurityTest.java` | JJWT testRsa + yudao真实拦截MVC测试 | 真实RSA、双凭据、scope、跨用户订单；只mock业务服务隔离外部基础设施。 |
| `agent/AgentTokenExchangeTest.java` | 原RefreshTokenInterceptor与yudaoMVC上下文测试 | 真实旧登录拦截器读取Redis测试桩，验证伪造身份头不能换token。 |
| `order/SeckillOrderIntegrationTest.java` | 已有真实订单集成测试+RuoYi参数化CRUD | 补真实MySQL反馈幂等/相同key不同内容拒绝/空政策不造数据。 |

依赖由缓存负责人统一pom加入JJWT0.11.5与Spring Security Core（非Web Starter，不改变原登录实现）。Dify/插件参考用于Python运行时，本批Java接口不承载Agent编排。
