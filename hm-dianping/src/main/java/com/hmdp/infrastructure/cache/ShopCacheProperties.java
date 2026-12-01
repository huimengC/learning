package com.hmdp.infrastructure.cache;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import java.time.Duration;

/** Cache settings: Caffeine 2.9.3 builder + yudao CacheProperties conventions. */
@Data
@ConfigurationProperties(prefix = "hmdp.shop-cache")
public class ShopCacheProperties {
    private long maximumSize = 10000;
    private Duration localTtl = Duration.ofSeconds(2);
    private Duration redisTtl = Duration.ofMinutes(30);
    private Duration staleRetention = Duration.ofMinutes(5);
    private long bloomExpectedInsertions = 1000000;
    private double bloomFalseProbability = 0.001;
    private int warmupSize = 100;
    private int outboxBatchSize = 100;
    private int outboxRetrySeconds = 5;
}
