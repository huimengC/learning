package com.hmdp.utils;

import com.baomidou.mybatisplus.spring.MybatisSqlSessionFactoryBean;
import com.hmdp.entity.Shop;
import com.hmdp.infrastructure.cache.*;
import com.hmdp.mapper.ShopMapper;
import com.hmdp.service.impl.ShopServiceImpl;
import com.hmdp.service.IShopService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mybatis.spring.annotation.MapperScan;
import org.redisson.api.RedissonClient;
import org.springframework.context.annotation.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import javax.sql.DataSource;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Actual disposable MySQL+Redis checks. Sources: RedissonBloomFilterTest,
 * yudao RedisPendingMessageResendJobTest and transaction-outbox processing tests.
 * Never enable against an existing application database.
 */
@EnabledIfSystemProperty(named = "cache.integration", matches = "true")
class ShopCacheIntegrationTest {
    private AnnotationConfigApplicationContext context;
    private JdbcTemplate jdbc;
    private StringRedisTemplate redis;
    private ShopCache cache;
    private ShopBloomFilter bloom;
    private ShopCacheOutbox outbox;
    private ShopCacheOutboxDispatcher dispatcher;
    private IShopService shops;
    private TransactionTemplate transactions;
    private SimpleMeterRegistry metrics;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource source = source();
        jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE IF NOT EXISTS tb_shop (id BIGINT PRIMARY KEY AUTO_INCREMENT, " +
                "name VARCHAR(100), type_id BIGINT, images VARCHAR(100), area VARCHAR(100), " +
                "address VARCHAR(100), x DOUBLE, y DOUBLE, avg_price BIGINT, sold INT, comments INT, " +
                "score INT, open_hours VARCHAR(100), create_time DATETIME, update_time DATETIME)");
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V2__shop_cache_outbox.sql"))
                .execute(source);
        jdbc.update("DELETE FROM tb_shop_cache_outbox");
        jdbc.update("DELETE FROM tb_shop");
        jdbc.update("INSERT INTO tb_shop (id,name,sold) VALUES (1,'original',10),(2,'second',5)");
        context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getSystemProperties().put("hmdp.shop-cache.outbox-poll-ms", "600000");
        context.getEnvironment().getSystemProperties().put("hmdp.shop-cache.bloom-check-ms", "600000");
        context.register(TestConfiguration.class);
        context.refresh();
        redis = context.getBean(StringRedisTemplate.class);
        redis.getRequiredConnectionFactory().getConnection().flushDb();
        cache = context.getBean(ShopCache.class);
        bloom = context.getBean(ShopBloomFilter.class);
        outbox = context.getBean(ShopCacheOutbox.class);
        dispatcher = context.getBean(ShopCacheOutboxDispatcher.class);
        shops = context.getBean(IShopService.class);
        metrics = context.getBean(SimpleMeterRegistry.class);
        transactions = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        bloom.initialize();
    }

    @AfterEach
    void tearDown() {
        if (context != null) context.close();
    }

    @Test
    void l1ThenRedisAndDatabaseHaveDistinctHits() {
        assertEquals("original", cache.get(1).getName());
        assertEquals("original", cache.get(1).getName());
        assertEquals(1, count("database_load"));
        assertEquals(1, count("l1_hit"));
        cache.invalidateLocal(1);
        assertEquals("original", cache.get(1).getName());
        assertEquals(1, count("database_load"));
        assertEquals(1, count("l2_hit"));
    }

    @Test
    void bloomRejectsMissingIdsButNeverRejectsBeforeWarmup() {
        assertNull(cache.get(987654321));
        assertEquals(0, count("database_load"));
        assertEquals(1, count("bloom_reject"));
        redis.delete(ShopBloomFilter.READY_KEY);
        cache.invalidateLocal(987654321);
        assertNull(cache.get(987654321));
        assertEquals(1, count("database_load"));
    }

    @Test
    void insertsAddBloomBeforeCommitAndRollbackLeavesNoDatabaseOrEvent() {
        Shop added = new Shop().setName("created").setSold(0);
        assertTrue(shops.save(added));
        assertTrue(bloom.mightContain(added.getId()));
        assertEquals("created", cache.get(added.getId()).getName());
        assertEquals(1, outbox.pendingCount());
        Shop rolledBack = new Shop().setName("rolled-back").setSold(0);
        transactions.execute(status -> {
            assertTrue(shops.save(rolledBack));
            status.setRollbackOnly();
            return null;
        });
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM tb_shop WHERE id=?", Integer.class,
                rolledBack.getId()));
        assertEquals(1, outbox.pendingCount());
    }

    @Test
    void aMissingOutboxTableRollsBackTheShopUpdate() {
        jdbc.execute("RENAME TABLE tb_shop_cache_outbox TO tb_shop_cache_outbox_hold");
        try {
            assertThrows(RuntimeException.class, () -> shops.update(new Shop().setId(1L).setName("changed")));
            assertEquals("original", jdbc.queryForObject("SELECT name FROM tb_shop WHERE id=1", String.class));
        } finally {
            jdbc.execute("RENAME TABLE tb_shop_cache_outbox_hold TO tb_shop_cache_outbox");
        }
    }

    @Test
    void committedEventsInvalidateRedisAndOtherInstanceLocalCache() throws Exception {
        ShopCache other = anotherCache(redis);
        RedisMessageListenerContainer listener = new RedisMessageListenerContainer();
        listener.setConnectionFactory(redis.getRequiredConnectionFactory());
        listener.addMessageListener((message, pattern) -> other.invalidateLocal(
                Long.parseLong(new String(message.getBody(), java.nio.charset.StandardCharsets.UTF_8))),
                new ChannelTopic(ShopCache.INVALIDATION_CHANNEL));
        listener.afterPropertiesSet();
        listener.start();
        try {
            assertEquals("original", cache.get(1).getName());
            assertEquals("original", other.get(1).getName());
            assertTrue(shops.update(new Shop().setId(1L).setName("changed")).getSuccess());
            assertEquals(1, outbox.pendingCount());
            long event = outbox.pendingIds(1).get(0);
            assertTrue(dispatcher.dispatchEvent(event));
            assertFalse(dispatcher.dispatchEvent(event));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (!"changed".equals(other.get(1).getName()) && System.nanoTime() < deadline) {
                Thread.sleep(20);
            }
            assertEquals("changed", other.get(1).getName());
            assertEquals(0, outbox.pendingCount());
        } finally {
            listener.destroy();
        }
    }

    @Test
    void failedDeliveryRemainsDurableAndCanBeRetried() {
        shops.update(new Shop().setId(1L).setName("changed"));
        long event = outbox.pendingIds(1).get(0);
        ShopCache failedCache = mock(ShopCache.class);
        doThrow(new RedisConnectionFailureException("test outage")).when(failedCache).invalidate(1);
        ShopCacheOutboxDispatcher failed = new ShopCacheOutboxDispatcher(outbox, failedCache,
                context.getBean(ShopCacheProperties.class), context.getBean(PlatformTransactionManager.class), metrics);
        failed.dispatchPending();
        assertEquals(1, outbox.pendingCount());
        assertEquals(1, jdbc.queryForObject("SELECT attempts FROM tb_shop_cache_outbox WHERE id=?", Integer.class, event));
        assertNull(jdbc.queryForObject("SELECT delivered_at FROM tb_shop_cache_outbox WHERE id=?", java.sql.Timestamp.class, event));
        assertTrue(dispatcher.dispatchEvent(event));
        assertEquals(0, outbox.pendingCount());
    }

    @Test
    void oneThousandConcurrentLocalMissesHaveOneDatabaseLoad() throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(20);
        try {
            List<Future<Shop>> requests = new ArrayList<>();
            for (int i = 0; i < 1000; i++) requests.add(workers.submit(() -> cache.get(1)));
            for (Future<Shop> request : requests) assertEquals("original", request.get(5, TimeUnit.SECONDS).getName());
            assertEquals(1, count("database_load"));
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void redisDisconnectionFallsBackToRealDatabase() {
        StringRedisTemplate unavailable = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(unavailable.opsForValue()).thenReturn(values);
        when(values.get(anyString())).thenThrow(new RedisConnectionFailureException("test outage"));
        assertEquals("original", anotherCache(unavailable).get(1).getName());
        assertEquals(1, count("redis_unavailable"));
    }

    @Test
    void lostBitsetNeverCreatesFalseNegativesForOldShopsAfterANewInsert() {
        redis.delete(ShopBloomFilter.FILTER_KEY);
        assertTrue(bloom.mightContain(1));
        assertTrue(shops.save(new Shop().setName("after-eviction").setSold(0)));
        assertFalse(bloom.isReady());
        assertTrue(bloom.mightContain(1));
        bloom.initialize();
        assertTrue(bloom.mightContain(1));
        assertEquals("original", cache.get(1).getName());
    }

    @Test
    void invalidationDuringLoadNeverRepopulatesEitherCacheWithTheOldVersion() {
        ShopMapper real = context.getBean(ShopMapper.class);
        ShopMapper delayed = mock(ShopMapper.class);
        AtomicBoolean first = new AtomicBoolean(true);
        when(delayed.selectById(1L)).thenAnswer(call -> {
            Shop snapshot = real.selectById(1L);
            if (first.getAndSet(false)) {
                jdbc.update("UPDATE tb_shop SET name='new-version' WHERE id=1");
                redis.opsForValue().increment(ShopCache.VERSION_PREFIX + 1);
                redis.delete(ShopCache.CACHE_PREFIX + 1);
            }
            return snapshot;
        });
        ShopCache loading = new ShopCache(redis, context.getBean(RedissonClient.class), delayed, bloom,
                context.getBean(ShopCacheProperties.class), context.getBean(ThreadPoolTaskExecutor.class), metrics);
        assertEquals("original", loading.get(1).getName());
        assertNull(redis.opsForValue().get(ShopCache.CACHE_PREFIX + 1));
        assertEquals("new-version", loading.get(1).getName());
    }

    @Test
    void logicalExpiryReturnsStaleThenRebuildsFromTheDatabase() throws Exception {
        assertEquals("original", cache.get(1).getName());
        jdbc.update("UPDATE tb_shop SET name='fresh' WHERE id=1");
        RedisData stale = cn.hutool.json.JSONUtil.toBean(redis.opsForValue().get(ShopCache.CACHE_PREFIX + 1), RedisData.class);
        stale.setExpireTime(java.time.LocalDateTime.now().minusSeconds(1));
        redis.opsForValue().set(ShopCache.CACHE_PREFIX + 1, cn.hutool.json.JSONUtil.toJsonStr(stale), 5, TimeUnit.SECONDS);
        cache.invalidateLocal(1);
        assertEquals("original", cache.get(1).getName());
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (!redis.opsForValue().get(ShopCache.CACHE_PREFIX + 1).contains("fresh") && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        cache.invalidateLocal(1);
        assertEquals("fresh", cache.get(1).getName());
    }

    @Test
    void warmupPopulatesBloomAndHotKeysAndExportsMetrics() {
        new ShopCacheWarmup(bloom, cache, jdbc, context.getBean(ShopCacheProperties.class)).run(null);
        assertTrue(bloom.isReady());
        assertTrue(redis.hasKey(ShopCache.CACHE_PREFIX + 1));
        assertTrue(redis.hasKey(ShopCache.CACHE_PREFIX + 2));
        assertNotNull(metrics.find("cache.size").tag("cache", "shop_l1").gauge());
        assertEquals(0, metrics.find("hmdp.shop.outbox.pending").gauge().value());
        long ttl = redis.getExpire(ShopCache.CACHE_PREFIX + 1, TimeUnit.SECONDS);
        assertTrue(ttl >= 2100 && ttl <= 2280, "physical expiry includes stale retention and TTL jitter");
    }

    private double count(String result) {
        io.micrometer.core.instrument.Counter counter = metrics.find("hmdp.shop.cache").tag("result", result).counter();
        return counter == null ? 0 : counter.count();
    }

    private ShopCache anotherCache(StringRedisTemplate template) {
        return new ShopCache(template, context.getBean(RedissonClient.class), context.getBean(ShopMapper.class), bloom,
                context.getBean(ShopCacheProperties.class), context.getBean(ThreadPoolTaskExecutor.class), metrics);
    }

    private static DriverManagerDataSource source() {
        return new DriverManagerDataSource("jdbc:mysql://127.0.0.1:16606/hmdp_cachetest?useSSL=false&serverTimezone=UTC",
                "cachetest", "stage2-only");
    }

    @Configuration
    @EnableTransactionManagement
    @MapperScan(basePackageClasses = ShopMapper.class)
    @Import({ShopCacheConfiguration.class, ShopCache.class, ShopBloomFilter.class, ShopCacheOutbox.class,
            ShopCacheOutboxDispatcher.class, ShopServiceImpl.class})
    static class TestConfiguration {
        @Bean DataSource dataSource() { return source(); }
        @Bean JdbcTemplate jdbcTemplate(DataSource source) { return new JdbcTemplate(source); }
        @Bean PlatformTransactionManager transactionManager(DataSource source) { return new DataSourceTransactionManager(source); }
        @Bean SqlSessionFactory sqlSessionFactory(DataSource source) throws Exception {
            MybatisSqlSessionFactoryBean bean = new MybatisSqlSessionFactoryBean();
            bean.setDataSource(source); return bean.getObject();
        }
        @Bean LettuceConnectionFactory redisConnectionFactory() { return new LettuceConnectionFactory("127.0.0.1", 16680); }
        @Bean StringRedisTemplate redisTemplate(LettuceConnectionFactory factory) { return new StringRedisTemplate(factory); }
        @Bean(destroyMethod = "shutdown") RedissonClient redisson() {
            org.springframework.boot.data.redis.autoconfigure.DataRedisProperties properties =
                    new org.springframework.boot.data.redis.autoconfigure.DataRedisProperties();
            properties.setHost("127.0.0.1"); properties.setPort(16680);
            return new com.hmdp.config.RedissonConfig().redissonClient(properties);
        }
        @Bean SimpleMeterRegistry meterRegistry() { return new SimpleMeterRegistry(); }
        @Bean @Primary ShopCacheProperties shopCacheProperties() {
            ShopCacheProperties properties = new ShopCacheProperties();
            properties.setLocalTtl(Duration.ofSeconds(60)); return properties;
        }
    }
}
