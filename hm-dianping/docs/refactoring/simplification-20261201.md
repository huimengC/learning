# 代码精简与启动复核（2026-12-01）

按用户要求清理重复和难读代码，只做构建与启动冒烟。本轮基线7424caf；实际使用的ShopCache多级缓存、Bloom、Outbox、Redis Lua v2预占/消费/补偿/对账保留。

## 逐文件参考与处理

| 文件 | 实际参考与适配 | 未采用及原因 |
| --- | --- | --- |
| `src/main/java/com/hmdp/utils/{CacheClient,SimpleRedisLock,ILock,PasswordEncoder}.java` | 对基线实际源码、Java import与调用核对：CacheClient仅旧测试调用，商户入口已经使用ShopCache；其余锁/MD5工具没有业务调用，删除旧实现 | 不保留第二套缓存或手写锁；不删除ShopCache所用RedisData及现有Redisson配置 |
| `src/main/resources/{unlock,seckill}.lua` | 原脚本已由Redisson锁和reserve/complete/compensate等v2脚本替代，Java中没有剩余加载路径，删除旧资源 | 不修改任何v2脚本，也不删除显式迁移旧Stream的migrate-legacy-v2.lua |
| `src/test/java/com/hmdp/utils/CacheClientLockTest.java` | 随退休CacheClient删除其专属测试；实际ShopCacheIntegrationTest/DeliveryTest等继续保留 | 不把退休实现的测试留下形成编译依赖，不删除有效缓存/订单回归 |
| `src/test/java/com/hmdp/HmDianPingApplicationTests.java` | 移除旧CacheClient注入和只写旧key的testSaveShop演示；其他已有测试保留 | 不新增替代演示或运行全套用例 |
| `src/main/java/com/hmdp/order/SeckillOrderWorker.java` | yudao-cloud `yudao-framework/yudao-spring-boot-starter-mq/src/main/java/cn/iocoder/yudao/framework/mq/redis/core/stream/AbstractRedisStreamMessageListener.java#onMessage`：处理成功才ACK。保留原语句，只展开构造、轮询、异常、补偿与关闭流程的排版 | 不替换已有消费恢复/补偿协议、不加重试或吞异常 |
| `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java` | 原业务入口与yudao交易service `yudao-module-mall/yudao-module-trade-server/src/main/java/cn/iocoder/yudao/module/trade/service/order/TradeOrderUpdateServiceImpl.java` 的明确业务分支；展开Lua参数及时间/库存/重复下单返回分支 | 不修改错误文案、库存写入、用户身份或Lua返回合同 |
| `src/main/java/com/hmdp/agent/AgentBusinessController.java` | 已有 [Java桥接映射](agent-java-reference-map.md) 的RuoYi认证上下文/yudao用户资源过滤；展开接口，page校验方法更名validatePage，active使用明确布尔变量代替从输出Map读回 | 不扩权、不变更URL/JSON或订单本人过滤，不新增Controller分层 |
| `agent-service/app/main.py`、`app/tools/catalog.py` | Dify `api/core/tools/entities/tool_entities.py`、`api/.ruff.toml` 的120列可读工具定义，Ruff展开一行多语句、整理import；逻辑AST与基线一致（忽略import排列） | 保持原13项工具合同与反馈幂等，不增加运行依赖 |
| 本记录、`docs/refactoring/{progress.md,verification.json}`、`docs/testing/test-report.md` | 据构建和实际启动结果更新，并区分历史全面测试 | 不把旧55项结果当本轮重新执行 |

已重新读取本地Git参考检出的实际文件：Dify `3358a6858e1220c50809f8bfbf4b85fbd01cb500`，yudao-cloud `ac93202099e5fb2ddcd95413f4146506dedf34d7`。既有RuoYi `d6708994364bfbb472c96380d6129e24303b3228` 的PermissionService也重新核对；未引入其Shiro机制。[yudao Stream实际文件](https://github.com/YunaiV/yudao-cloud/blob/ac93202099e5fb2ddcd95413f4146506dedf34d7/yudao-framework/yudao-spring-boot-starter-mq/src/main/java/cn/iocoder/yudao/framework/mq/redis/core/stream/AbstractRedisStreamMessageListener.java)。Dify plugins来源沿用原工具映射，本轮不增加新业务工具。删除内容可从基线Git历史追溯。

## 验证

Java21运行 `mvn -o -B '-DskipTests' clean package` 成功，包含现有测试源编译，但不执行测试。日志 `E:/refactor-evidence/simplification-hm-build.log`。新JAR实际连接隔离MySQL hmdp_boot4_smoke与Redis8.4启动，秒杀消费者和多级缓存正常初始化；商户查询200/success，启用受鉴权Agent桥接后内部商户查询200/success。Python API与worker启动，health200，工具查询13项。汇总 `E:/refactor-evidence/simplification-startup.json`。

首次测试JDBC URL缺少本地MySQL8所需公钥检索选项；仅调整隔离启动配置后成功，没有改变应用默认配置或削弱业务认证。未运行全面测试或在线模型调用，不配置用户密钥。Core wheel及测试副本按独立部署要求保留。原业务容器不变，检查后仅停止本轮测试进程和专用容器。Docker部署需根据新JAR/源码重新构建镜像。

收尾统一Java排版时，运行中的测试JAR被Windows占用，重打包首次未能重命名文件；停止本轮实例后重新clean package成功。最终JAR再次实际启动并查询商户200/success，见 `E:/refactor-evidence/simplification-final-hm.json`；构建日志为 `E:/refactor-evidence/simplification-hm-final-rebuild.log`。不保留不完整JAR作为交付。
