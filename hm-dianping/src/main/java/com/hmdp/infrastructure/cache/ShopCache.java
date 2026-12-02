package com.hmdp.infrastructure.cache;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.hmdp.entity.Shop;
import com.hmdp.mapper.ShopMapper;
import com.hmdp.utils.RedisData;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.cache.CaffeineCacheMetrics;

import lombok.extern.slf4j.Slf4j;

import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/** Caffeine Cache#get, yudao owner lock/MQ, existing RedisData logical expiry. */
@Slf4j
@Component
public class ShopCache {
    public static final String CACHE_PREFIX = "cache:shop:v2:";
    public static final String VERSION_PREFIX = "cache:shop:version:v1:";
    public static final String INVALIDATION_CHANNEL = "hmdp:shop:invalidate:v1";
    // 只有数据库读取期间版本未变才允许回填，避免失效消息后旧值复活。
    private static final DefaultRedisScript<Long> FILL =
            new DefaultRedisScript<>(
                    "if (redis.call('get', KEYS[2]) or '0') ~= ARGV[1] then return 0 end "
                            + "redis.call('psetex', KEYS[1], ARGV[3], ARGV[2]); return 1",
                    Long.class);
    private static final DefaultRedisScript<Long> INVALIDATE =
            new DefaultRedisScript<>(
                    "redis.call('incr', KEYS[2]); redis.call('del', KEYS[1]); "
                            + "redis.call('publish', ARGV[1], ARGV[2]); return 1",
                    Long.class);
    private final Cache<Long, LoadedValue> local;
    private final StringRedisTemplate redis;
    private final RedissonClient redisson;
    private final ShopMapper mapper;
    private final ShopBloomFilter bloom;
    private final ShopCacheProperties properties;
    private final ThreadPoolTaskExecutor executor;
    private final MeterRegistry metrics;

    public ShopCache(
            StringRedisTemplate redis,
            RedissonClient redisson,
            ShopMapper mapper,
            ShopBloomFilter bloom,
            ShopCacheProperties properties,
            @Qualifier("shopCacheExecutor") ThreadPoolTaskExecutor executor,
            MeterRegistry metrics) {
        this.redis = redis;
        this.redisson = redisson;
        this.mapper = mapper;
        this.bloom = bloom;
        this.properties = properties;
        this.executor = executor;
        this.metrics = metrics;
        this.local =
                Caffeine.newBuilder()
                        .maximumSize(properties.getMaximumSize())
                        .expireAfterWrite(properties.getLocalTtl())
                        .recordStats()
                        .build();
        CaffeineCacheMetrics.monitor(metrics, local, "shop_l1");
    }

    /** 按 L1、本地合并加载、Bloom、L2、数据库的顺序读取商户。 */
    public Shop get(long id) {
        if (id < 1) {
            return null;
        }
        LoadedValue value = local.getIfPresent(id);
        if (value != null) {
            count("l1_hit");
            return decode(value.payload);
        }
        try {
            LoadedValue loaded = local.get(id, this::load);
            if (!loaded.cacheable) {
                local.invalidate(id);
            }
            return decode(loaded.payload);
        } catch (RedisConnectionFailureException | RedisException e) {
            // The ordinary shop query remains available when Redis is disconnected.
            count("redis_unavailable");
            log.warn("Redis unavailable for shop query, shopId={}", id, e);
            return database(id);
        }
    }

    private LoadedValue load(long id) {
        if (!bloom.mightContain(id)) {
            count("bloom_reject");
            return new LoadedValue("", true);
        }
        String value = redis.opsForValue().get(CACHE_PREFIX + id);
        if (value != null) {
            count("l2_hit");
            if (!value.isEmpty() && expired(value)) {
                executor.execute(
                        () -> {
                            try {
                                rebuild(id);
                                local.invalidate(id);
                            } catch (RuntimeException e) {
                                count("rebuild_failed");
                                log.error("Shop cache rebuild failed, shopId={}", id, e);
                                throw e;
                            }
                        });
            }
            return new LoadedValue(value, true);
        }
        return rebuild(id);
    }

    /** 持有商户锁后再次检查缓存；逻辑过期值可被读取，后台重建更新它。 */
    private LoadedValue rebuild(long id) {
        RLock lock = redisson.getLock("lock:shop:v2:" + id);
        boolean acquired;
        try {
            acquired = lock.tryLock(1, 10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Shop cache wait interrupted", e);
        }
        if (!acquired) {
            String cached = redis.opsForValue().get(CACHE_PREFIX + id);
            if (cached != null) {
                return new LoadedValue(cached, true);
            }
            throw new IllegalStateException("Shop cache rebuild is busy");
        }
        try {
            String cached = redis.opsForValue().get(CACHE_PREFIX + id);
            if (cached != null && (cached.isEmpty() || !expired(cached))) {
                return new LoadedValue(cached, true);
            }
            String version = redis.opsForValue().get(VERSION_PREFIX + id);
            Shop shop = database(id);
            String payload = "";
            long ttlMillis = TimeUnit.MINUTES.toMillis(2);
            if (shop != null) {
                long jitter =
                        ThreadLocalRandom.current()
                                .nextLong(Math.max(1, properties.getRedisTtl().toMillis() / 10));
                RedisData entry = new RedisData();
                entry.setData(shop);
                entry.setExpireTime(
                        LocalDateTime.now()
                                .plusNanos(
                                        TimeUnit.MILLISECONDS.toNanos(
                                                properties.getRedisTtl().toMillis() + jitter)));
                payload = JSONUtil.toJsonStr(entry);
                ttlMillis =
                        properties.getRedisTtl().plus(properties.getStaleRetention()).toMillis()
                                + jitter;
            }
            Long filled =
                    redis.execute(
                            FILL,
                            Arrays.asList(CACHE_PREFIX + id, VERSION_PREFIX + id),
                            version == null ? "0" : version,
                            payload,
                            Long.toString(ttlMillis));
            return new LoadedValue(payload, Long.valueOf(1L).equals(filled));
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    public void invalidate(long id) {
        // Version bump, L2 deletion and pub/sub publish form one Redis atomic operation.
        redis.execute(
                INVALIDATE,
                Arrays.asList(CACHE_PREFIX + id, VERSION_PREFIX + id),
                INVALIDATION_CHANNEL,
                Long.toString(id));
        local.invalidate(id);
        count("invalidated");
    }

    public void invalidateLocal(long id) {
        local.invalidate(id);
    }

    private Shop database(long id) {
        count("database_load");
        return mapper.selectById(id);
    }

    private boolean expired(String payload) {
        return JSONUtil.toBean(payload, RedisData.class)
                .getExpireTime()
                .isBefore(LocalDateTime.now());
    }

    private Shop decode(String payload) {
        if (payload.isEmpty()) {
            return null;
        }
        RedisData entry = JSONUtil.toBean(payload, RedisData.class);
        return JSONUtil.toBean((JSONObject) entry.getData(), Shop.class);
    }

    private void count(String result) {
        metrics.counter("hmdp.shop.cache", "result", result).increment();
    }

    private static final class LoadedValue {
        private final String payload;
        // 回填遇到版本变化时为 false：这次结果不留在 L1，下一次必须重新读取。
        private final boolean cacheable;

        private LoadedValue(String payload, boolean cacheable) {
            this.payload = payload;
            this.cacheable = cacheable;
        }
    }
}
