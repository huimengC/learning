# hm Agent Java API

所有响应沿现有 `Result{success,errorMsg,data,total}`；身份失败401，scope不足403，订单不存在或不归本人统一404。

## 身份交换

启用 `hmdp.agent.enabled=true`。Java环境：`HMDP_AGENT_PUBLIC_KEY=file:/path/public.pem`、`HMDP_AGENT_PRIVATE_KEY=file:/path/private.pem`、`HMDP_AGENT_SERVICE_TOKEN`（至少32字符的独立服务秘密）。PKCS8私钥/X509公钥由部署者保管；公钥可交给Python，私钥不可交给Python或LLM。

`POST /api/v1/agent/token` 的 `Authorization` 使用原登录返回的Redis token（原接口不带Bearer前缀）。先经原RefreshTokenInterceptor+LoginInterceptor验证，返回 `data.accessToken`、`expiresIn:300`。

Python向8091 Agent API提交此委托JWT；JWT合同 `iss=hm-dianping,aud=hm-agent-api,sub=UserHolder.id,token_use=access,scope`。Java调用internal时必须同时带 `Authorization: Bearer <委托JWT>` 以及 `X-Service-Token: <服务秘密>`。不接受请求体或请求头中的userId作为可信身份。

## 工具接口

| 方法与路径（统一前缀/internal/agent） | 请求 | 返回data |
| --- | --- | --- |
| GET /shop/search | name可选、typeId可选、page默认1 | 原商户列表，20条一页 |
| GET /shop/{id} | id | 原商户详情，沿多级缓存业务 |
| GET /vouchers | shopId | 商户优惠券列表 |
| GET /vouchers/{id} | id | 原优惠券详情/rules；秒杀时间与库存另查seckill |
| GET /orders | page默认1 | 当前委托用户订单列表，无userId参数 |
| GET /orders/{id} | id | 本人订单详情，否则404 |
| GET /seckill/{voucherId}/status 或 /stock | voucherId | 时间、active、Redisstock、alreadyReserved、alreadyPurchased、eligible；只读瞬时观察，不保证最终抢购成功 |
| GET /policy/search 或 /policy | query默认空 | 已发布真实政策行{ id,title,content }，未配置时空列表 |
| POST /feedback | JSON {content,idempotencyKey} | 真实反馈记录{id,userId,content,status,createTime} |

反馈content限1..2000，idempotencyKey限1..100，同一用户/同key重试不重复创建；同key改变内容409。Python可采用runId+toolCallId生成稳定请求key，且写工具先执行工作流确认。internal不提供下单工具；Agent不可绕过秒杀Lua/Java库存事务。

先执行 `V4__customer_agent_support.sql` 再启用政策/反馈工具。政策由运营通过受控数据库管理路径发布status=1，本次没有开放无鉴权政策管理写接口，也没有预填虚构客服规则。

## 验证

`mvn -B '-Dtest=AgentBusinessSecurityTest,AgentTokenExchangeTest,VoucherAuthenticationTest' test`。

独立真实Redis/MySQL回归：`$env:HMDP_ORDER_INTEGRATION='true'; mvn -B '-Dtest=SeckillOrderIntegrationTest' test`（专属23306/26380测试容器，不使用业务库）。

Java Agent开关关闭时原业务仍可运行；Python异常不会改变Java的订单/券/商户核心路径。尚未宣称模型在线质量、生产压测或全栈部署通过。
