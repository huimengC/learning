package com.hmdp.infrastructure.cache;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Redisson Bloom init/add; existing shop sold ordering; Caffeine cache loading. */
@Component
public class ShopCacheWarmup implements ApplicationRunner {
    private final ShopBloomFilter bloom;
    private final ShopCache cache;
    private final JdbcTemplate jdbc;
    private final ShopCacheProperties properties;
    public ShopCacheWarmup(ShopBloomFilter bloom, ShopCache cache, JdbcTemplate jdbc, ShopCacheProperties properties) {
        this.bloom = bloom; this.cache = cache; this.jdbc = jdbc; this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        bloom.initialize();
        jdbc.queryForList("SELECT id FROM tb_shop ORDER BY sold DESC, id LIMIT ?", Long.class,
                properties.getWarmupSize()).forEach(cache::get);
    }

    @Scheduled(fixedDelayString = "${hmdp.shop-cache.bloom-check-ms:60000}")
    public void restoreMissingFilter() {
        if (!bloom.isReady()) {
            bloom.initialize();
        }
    }
}
