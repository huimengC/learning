package com.hmdp.order;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import javax.sql.DataSource;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/** References: yudao transaction/Stream tests; original hmdp schema. Uses ONLY isolated test containers. */
@EnabledIfEnvironmentVariable(named="HMDP_ORDER_INTEGRATION",matches="true")
class SeckillOrderIntegrationTest {
 static AnnotationConfigApplicationContext context;
 static JdbcTemplate jdbc; static StringRedisTemplate redis; static LettuceConnectionFactory factory;
 SeckillOrderPersistence persistence; SeckillOrderWorker worker;
 @Configuration @EnableTransactionManagement @Import(SeckillOrderPersistence.class)
 static class TestConfiguration {
  @Bean DataSource dataSource() { return new DriverManagerDataSource("jdbc:mysql://127.0.0.1:23306/hmdp_orders_test?useSSL=false&allowPublicKeyRetrieval=true", "root", "order-test-only"); }
  @Bean JdbcTemplate jdbcTemplate(DataSource ds) { return new JdbcTemplate(ds); }
  @Bean PlatformTransactionManager transactionManager(DataSource ds) { return new DataSourceTransactionManager(ds); }
 }
 @BeforeAll static void connect() {
  context=new AnnotationConfigApplicationContext(TestConfiguration.class); jdbc=context.getBean(JdbcTemplate.class);
  factory=new LettuceConnectionFactory("127.0.0.1",26380);factory.afterPropertiesSet(); redis=new StringRedisTemplate(factory);redis.afterPropertiesSet();
  jdbc.execute("CREATE TABLE IF NOT EXISTS tb_customer_policy(id BIGINT PRIMARY KEY AUTO_INCREMENT,title VARCHAR(200),content TEXT,status TINYINT)");
  jdbc.execute("CREATE TABLE IF NOT EXISTS tb_customer_feedback(id BIGINT PRIMARY KEY AUTO_INCREMENT,user_id BIGINT NOT NULL,content VARCHAR(2000),idempotency_key VARCHAR(100),status VARCHAR(20) DEFAULT 'submitted',create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,UNIQUE KEY uk_feedback_request(user_id,idempotency_key))");
  jdbc.execute("CREATE TABLE IF NOT EXISTS tb_seckill_voucher(voucher_id BIGINT PRIMARY KEY,stock INT NOT NULL)");
  jdbc.execute("CREATE TABLE IF NOT EXISTS tb_voucher_order(id BIGINT PRIMARY KEY,user_id BIGINT NOT NULL,voucher_id BIGINT NOT NULL,idempotency_key VARCHAR(100),UNIQUE KEY uk_user_voucher(user_id,voucher_id),UNIQUE KEY uk_idempotency(idempotency_key))");
  jdbc.execute("CREATE TABLE IF NOT EXISTS tb_seckill_failure(order_id BIGINT PRIMARY KEY,user_id BIGINT NOT NULL,voucher_id BIGINT NOT NULL,reason VARCHAR(200))");
 }
 @BeforeEach void reset() {
  jdbc.update("DELETE FROM tb_customer_policy");jdbc.update("DELETE FROM tb_customer_feedback");
  jdbc.update("DELETE FROM tb_voucher_order");jdbc.update("DELETE FROM tb_seckill_failure");jdbc.update("DELETE FROM tb_seckill_voucher");
  // The hardcoded test port/database belongs solely to these tests; never use application configuration.
  redis.getConnectionFactory().getConnection().serverCommands().flushDb();
  persistence=context.getBean(SeckillOrderPersistence.class);worker=new SeckillOrderWorker(redis,persistence);
  ReflectionTestUtils.setField(worker,"idleMillis",0L);ReflectionTestUtils.setField(worker,"maxAttempts",1);
  redis.execute(SeckillOrderWorker.script("group-v2.lua",Long.class),Collections.singletonList(SeckillOrderWorker.STREAM),SeckillOrderWorker.GROUP);
 }
 @AfterEach void closeWorker(){worker.close();}
 @AfterAll static void close(){factory.destroy();context.close();}
 void stock(int database,int cache){jdbc.update("INSERT INTO tb_seckill_voucher VALUES(1,?)",database);redis.opsForValue().set("seckill:stock:1",String.valueOf(cache));}
 String reserve(long user,long order){return redis.execute(SeckillOrderWorker.script("reserve-v2.lua",String.class),Arrays.asList("seckill:stock:1",SeckillOrderWorker.buyers(1),SeckillOrderWorker.reservation(order),SeckillOrderWorker.STREAM,"seckill:order:1"),""+user,""+order,"1","0","4102444800000");}
 int orders(){return jdbc.queryForObject("SELECT COUNT(*) FROM tb_voucher_order",Integer.class);}
 @Test
 void thousandRequestsWithBoundedConcurrencyDoNotOversell() throws Exception {
  stock(100, 100);
  int requestCount = 1000;
  int concurrency = 32;
  ExecutorService pool = Executors.newFixedThreadPool(concurrency);
  List<Future<String>> futures = new ArrayList<>();
  // Java 17 使用平台线程；只等待实际工作线程就绪，排队请求不能加入起跑屏障。
  CountDownLatch ready = new CountDownLatch(concurrency);
  CountDownLatch start = new CountDownLatch(1);
  try {
   for (int i = 1; i <= requestCount; i++) {
    final int id = i;
    futures.add(pool.submit(() -> {
     ready.countDown();
     start.await();
     return reserve(id, id);
    }));
   }
   assertTrue(ready.await(5, TimeUnit.SECONDS), "All worker threads must reach the start barrier");
   start.countDown();
   int accepted = 0;
   for (Future<String> future : futures) {
    if (future.get(30, TimeUnit.SECONDS).startsWith("ok:")) accepted++;
   }
   assertEquals(100, accepted);
   for (int i = 0; i < 20 && orders() < 100; i++) worker.poll();
   assertEquals(100, orders());
   assertEquals(0, jdbc.queryForObject("SELECT stock FROM tb_seckill_voucher WHERE voucher_id=1", Integer.class));
   assertEquals("0", redis.opsForValue().get("seckill:stock:1"));
  } finally {
   pool.shutdownNow();
  }
 }
 @Test void repeatedRequestsReturnSameReservationAndOneOrder(){stock(3,3);String first=reserve(7,1);for(int i=2;i<102;i++)assertEquals(first,reserve(7,i));worker.poll();assertEquals(1,orders());assertEquals("2",redis.opsForValue().get("seckill:stock:1"));}
 @Test void duplicateDeliveryAfterCommitDoesNotDeductAgain(){stock(2,2);reserve(7,1);worker.poll();worker.process("0-0",1,7,1);assertEquals(1,orders());assertEquals(1,jdbc.queryForObject("SELECT stock FROM tb_seckill_voucher",Integer.class));}
 @Test void pendingFromCrashedConsumerIsClaimed(){stock(1,1);reserve(7,1);redis.opsForStream().read(org.springframework.data.redis.connection.stream.Consumer.from(SeckillOrderWorker.GROUP,"crashed"),org.springframework.data.redis.connection.stream.StreamReadOptions.empty().count(1),org.springframework.data.redis.connection.stream.StreamOffset.create(SeckillOrderWorker.STREAM,org.springframework.data.redis.connection.stream.ReadOffset.lastConsumed()));worker.poll();assertEquals(1,orders());assertEquals(0,redis.opsForStream().pending(SeckillOrderWorker.STREAM,SeckillOrderWorker.GROUP).getTotalPendingMessages());}
 @Test void insertionFailureRollsBackStock(){stock(2,2);jdbc.update("INSERT INTO tb_voucher_order VALUES(99,88,99,'v2:7:1')");assertThrows(Exception.class,()->persistence.create(1,7,1));assertEquals(2,jdbc.queryForObject("SELECT stock FROM tb_seckill_voucher",Integer.class));assertFalse(persistence.exists(1));}
 @Test void compensationIsIdempotentAndLateConsumerCannotCreate(){stock(0,1);reserve(7,1);worker.poll();assertEquals("1",redis.opsForValue().get("seckill:stock:1"));assertEquals("compensated",redis.opsForHash().get(SeckillOrderWorker.reservation(1),"state"));worker.process("0-0",1,7,1);assertEquals("1",redis.opsForValue().get("seckill:stock:1"));assertEquals(1L,redis.opsForStream().size(SeckillOrderWorker.STREAM+":dlq"));assertEquals(0,orders());}
 @Test void committedOrderSurvivesLostAckAndConsumerExit(){stock(2,2);reserve(7,1);redis.opsForStream().read(org.springframework.data.redis.connection.stream.Consumer.from(SeckillOrderWorker.GROUP,"crashed"),org.springframework.data.redis.connection.stream.StreamReadOptions.empty().count(1),org.springframework.data.redis.connection.stream.StreamOffset.create(SeckillOrderWorker.STREAM,org.springframework.data.redis.connection.stream.ReadOffset.lastConsumed()));persistence.create(1,7,1);worker.poll();assertEquals(1,orders());assertEquals(1,jdbc.queryForObject("SELECT stock FROM tb_seckill_voucher",Integer.class));assertEquals(0,redis.opsForStream().pending(SeckillOrderWorker.STREAM,SeckillOrderWorker.GROUP).getTotalPendingMessages());}
 @Test void outsideActivityCannotReserve(){stock(1,1);String result=redis.execute(SeckillOrderWorker.script("reserve-v2.lua",String.class),Arrays.asList("seckill:stock:1",SeckillOrderWorker.buyers(1),SeckillOrderWorker.reservation(1),SeckillOrderWorker.STREAM,"seckill:order:1"),"7","1","1","0","1");assertEquals("time",result);assertEquals("1",redis.opsForValue().get("seckill:stock:1"));}
 @Test void reconciliationReportsDriftWithoutChangingStock(){stock(2,2);reserve(7,1);SeckillReconciliation report=new SeckillReconciliation(jdbc,redis,persistence);assertEquals(true,report.snapshot(1).get("matches"));redis.opsForValue().set("seckill:stock:1","9");assertEquals(false,report.snapshot(1).get("matches"));assertEquals("9",redis.opsForValue().get("seckill:stock:1"));}
 @Test void legacyCutoverPreservesPredecrementedStock(){stock(1,0);redis.opsForSet().add("seckill:order:1","7");Map<String,String> order=new HashMap<>();order.put("id","1");order.put("userId","7");order.put("voucherId","1");redis.opsForStream().add("stream.orders",order);assertEquals(1L,redis.execute(SeckillOrderWorker.script("migrate-legacy-v2.lua",Long.class),Arrays.asList("stream.orders",SeckillOrderWorker.STREAM),"migration"));worker.poll();assertEquals(1,orders());assertEquals("0",redis.opsForValue().get("seckill:stock:1"));}
 @Test void realFeedbackIsIdempotentAndPoliciesAreNotFabricated(){
  com.hmdp.agent.AgentBusinessController tools=new com.hmdp.agent.AgentBusinessController(null,null,null,null,redis,jdbc);
  org.springframework.mock.web.MockHttpServletRequest request=new org.springframework.mock.web.MockHttpServletRequest();request.setAttribute(com.hmdp.agent.AgentInternalInterceptor.USER_ID,7L);
  Map<String,String> body=new HashMap<>();body.put("content","请协助处理订单");body.put("idempotencyKey","run-tool-1");
  tools.feedback(request,body);tools.feedback(request,body);assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM tb_customer_feedback WHERE user_id=7",Integer.class));
  assertTrue(((List)tools.policy("退款").getData()).isEmpty());jdbc.update("INSERT INTO tb_customer_policy(title,content,status)VALUES('商户退款说明','以平台发布内容为准',1)");assertEquals(1,((List)tools.policy("退款").getData()).size());
  body.put("content","另一个请求");assertThrows(org.springframework.web.server.ResponseStatusException.class,()->tools.feedback(request,body));
 }
 @Test void emptyPollIsValid(){worker.poll();assertEquals(0,orders());}
}

