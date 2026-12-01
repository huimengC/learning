package com.hmdp.order;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.annotation.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import javax.sql.DataSource;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** transaction-outbox persistence/processing tests adapted to the isolated order database. */
@EnabledIfEnvironmentVariable(named="HMDP_ORDER_INTEGRATION", matches="true")
class SeckillPublicationIntegrationTest {
    static AnnotationConfigApplicationContext context;
    static LettuceConnectionFactory factory;
    static StringRedisTemplate redis;
    static JdbcTemplate jdbc;
    static TransactionTemplate transactions;
    SeckillPublicationOutbox outbox;

    @Configuration @EnableTransactionManagement @Import(SeckillPublicationOutbox.class)
    static class ConfigurationForTest {
        @Bean DataSource dataSource() {
            return new DriverManagerDataSource("jdbc:mysql://127.0.0.1:23306/hmdp_orders_test?useSSL=false&allowPublicKeyRetrieval=true", "root", "order-test-only");
        }
        @Bean JdbcTemplate jdbcTemplate(DataSource source) { return new JdbcTemplate(source); }
        @Bean PlatformTransactionManager transactionManager(DataSource source) { return new DataSourceTransactionManager(source); }
    }
    @BeforeAll static void connect() {
        context = new AnnotationConfigApplicationContext(ConfigurationForTest.class);
        jdbc = context.getBean(JdbcTemplate.class);
        transactions = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V5__seckill_publication_outbox.sql")).execute(context.getBean(DataSource.class));
        factory = new LettuceConnectionFactory("127.0.0.1", 26380); factory.afterPropertiesSet();
        redis = new StringRedisTemplate(factory); redis.afterPropertiesSet();
    }
    @BeforeEach void reset() {
        jdbc.update("DELETE FROM tb_seckill_publication_outbox");
        redis.delete("seckill:stock:7001");
        outbox = context.getBean(SeckillPublicationOutbox.class);
    }
    @AfterAll static void close() { factory.destroy(); context.close(); }
    void record() { transactions.execute(status -> { outbox.record(7001, 10); return null; }); }
    @Test void eventRollsBackWithBusinessTransaction() {
        transactions.execute(status -> { outbox.record(7001, 10); status.setRollbackOnly(); return null; });
        assertEquals(0, outbox.pendingIds(10).size());
    }
    @Test void failedRedisDeliveryRemainsDurableAndCanBeRetried() {
        record();
        StringRedisTemplate unavailable = mock(StringRedisTemplate.class);
        when(unavailable.opsForValue()).thenThrow(new org.springframework.data.redis.RedisConnectionFailureException("test outage"));
        SeckillPublicationDispatcher failed = new SeckillPublicationDispatcher(outbox, unavailable, context.getBean(PlatformTransactionManager.class));
        failed.dispatchPending();
        assertEquals(1, jdbc.queryForObject("SELECT attempts FROM tb_seckill_publication_outbox", Integer.class));
        assertNull(jdbc.queryForObject("SELECT delivered_at FROM tb_seckill_publication_outbox", java.sql.Timestamp.class));
        SeckillPublicationDispatcher recovered = new SeckillPublicationDispatcher(outbox, redis, context.getBean(PlatformTransactionManager.class));
        assertTrue(recovered.dispatchEvent(jdbc.queryForObject("SELECT id FROM tb_seckill_publication_outbox", Long.class)));
        assertEquals("10", redis.opsForValue().get("seckill:stock:7001"));
    }
    @Test void redeliveryAfterLostDatabaseCommitDoesNotRestoreConsumedStock() {
        record();
        redis.opsForValue().set("seckill:stock:7001", "7");
        SeckillPublicationDispatcher dispatcher = new SeckillPublicationDispatcher(outbox, redis, context.getBean(PlatformTransactionManager.class));
        long id = outbox.pendingIds(10).get(0);
        assertTrue(dispatcher.dispatchEvent(id));
        assertFalse(dispatcher.dispatchEvent(id));
        assertEquals("7", redis.opsForValue().get("seckill:stock:7001"));
    }
    @Test void producerRequiresBusinessTransaction() { assertThrows(Exception.class, () -> outbox.record(7001, 10)); }
}
