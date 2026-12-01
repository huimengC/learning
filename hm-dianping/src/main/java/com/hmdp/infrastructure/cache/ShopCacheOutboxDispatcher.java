package com.hmdp.infrastructure.cache;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.List;

/** transaction-outbox TransactionOutboxImpl#processNowInternal/updateAttemptCount. */
@Slf4j
@Component
public class ShopCacheOutboxDispatcher {
    private final ShopCacheOutbox outbox;
    private final ShopCache cache;
    private final ShopCacheProperties properties;
    private final TransactionTemplate transactions;
    private final MeterRegistry metrics;

    public ShopCacheOutboxDispatcher(ShopCacheOutbox outbox, ShopCache cache, ShopCacheProperties properties,
                                    PlatformTransactionManager manager, MeterRegistry metrics) {
        this.outbox = outbox; this.cache = cache; this.properties = properties;
        this.transactions = new TransactionTemplate(manager); this.metrics = metrics;
        Gauge.builder("hmdp.shop.outbox.pending", outbox, ShopCacheOutbox::pendingCount).register(metrics);
    }

    public boolean dispatchEvent(long eventId) {
        return Boolean.TRUE.equals(transactions.execute(status -> {
            List<Long> shops = outbox.lockShop(eventId);
            if (shops.isEmpty()) {
                return false;
            }
            cache.invalidate(shops.get(0));
            outbox.markDelivered(eventId);
            return true;
        }));
    }

    @Scheduled(fixedDelayString = "${hmdp.shop-cache.outbox-poll-ms:250}")
    public void dispatchPending() {
        for (long eventId : outbox.pendingIds(properties.getOutboxBatchSize())) {
            try {
                if (dispatchEvent(eventId)) {
                    metrics.counter("hmdp.shop.outbox", "result", "delivered").increment();
                }
            } catch (RuntimeException e) {
                outbox.recordFailure(eventId, properties.getOutboxRetrySeconds(), e.getMessage());
                metrics.counter("hmdp.shop.outbox", "result", "failed").increment();
                log.error("Shop cache event delivery failed, eventId={}", eventId, e);
            }
        }
    }
}
