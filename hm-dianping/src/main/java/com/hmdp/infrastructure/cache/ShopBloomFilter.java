package com.hmdp.infrastructure.cache;

import lombok.extern.slf4j.Slf4j;

import org.redisson.api.RBloomFilter;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/** RedissonBloomFilterTest#testInit/test and RedissonBloomFilter#tryInit/add/contains. */
@Slf4j
@Component
public class ShopBloomFilter {
    public static final String FILTER_KEY = "hmdp:shop:bloom:v1";
    // 数据库全量扫描完成标志；未完成扫描时不能用 Bloom 的否定结果拦截查询。
    public static final String READY_KEY = FILTER_KEY + ":ready";
    private final RBloomFilter<Long> filter;
    private final StringRedisTemplate redis;
    private final JdbcTemplate jdbc;
    private final ShopCacheProperties properties;

    public ShopBloomFilter(
            RedissonClient redisson,
            StringRedisTemplate redis,
            JdbcTemplate jdbc,
            ShopCacheProperties properties) {
        this.filter = redisson.getBloomFilter(FILTER_KEY);
        this.redis = redis;
        this.jdbc = jdbc;
        this.properties = properties;
    }

    public boolean isReady() {
        return Boolean.TRUE.equals(redis.hasKey(READY_KEY))
                && Boolean.TRUE.equals(redis.hasKey(FILTER_KEY));
    }

    /** false 才能判定商户不存在；true 仍需继续查询缓存或数据库。 */
    public boolean mightContain(long id) {
        // An incomplete warmup or a missing bitset must never claim a shop is absent.
        if (!isReady() || !Boolean.TRUE.equals(redis.hasKey(FILTER_KEY))) {
            return true;
        }
        return filter.contains(id);
    }

    public void addBeforeCommit(long id) {
        // Redis eviction may remove the bitset while leaving its config/ready marker.
        // Never re-enable negative answers until the database has been scanned again.
        if (!Boolean.TRUE.equals(redis.hasKey(FILTER_KEY))) {
            redis.delete(READY_KEY);
        }
        filter.add(id);
    }

    /** 按主键游标分批扫描；只增不清空位图，保留并发新增商户的标记。 */
    public void initialize() {
        redis.delete(READY_KEY);
        filter.tryInit(
                properties.getBloomExpectedInsertions(), properties.getBloomFalseProbability());
        long lastId = 0;
        while (true) {
            List<Long> ids =
                    jdbc.queryForList(
                            "SELECT id FROM tb_shop WHERE id > ? ORDER BY id LIMIT 1000",
                            Long.class,
                            lastId);
            if (ids.isEmpty()) {
                break;
            }
            ids.forEach(filter::add);
            lastId = ids.get(ids.size() - 1);
        }
        // Additive rebuilds never clear a bitset: concurrent committed inserts already add their
        // IDs.
        redis.opsForValue().set(READY_KEY, "1");
        log.info(
                "Shop Bloom filter ready; expectedInsertions={}",
                properties.getBloomExpectedInsertions());
    }
}
