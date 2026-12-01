package com.hmdp.order;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.List;
import java.util.Map;

/** transaction-outbox TransactionOutboxImpl#processNowInternal: lock, deliver, commit receipt. */
@Slf4j
@Component
public class SeckillPublicationDispatcher {
    private final SeckillPublicationOutbox outbox;
    private final StringRedisTemplate redis;
    private final TransactionTemplate transactions;
    public SeckillPublicationDispatcher(SeckillPublicationOutbox outbox, StringRedisTemplate redis,
                                        PlatformTransactionManager manager) {
        this.outbox = outbox; this.redis = redis; this.transactions = new TransactionTemplate(manager);
    }
    public boolean dispatchEvent(long id) {
        return Boolean.TRUE.equals(transactions.execute(status -> {
            List<Map<String, Object>> events = outbox.lock(id);
            if (events.isEmpty()) return false;
            Map<String, Object> event = events.get(0);
            // Replayed initial publication must never overwrite already reserved stock.
            redis.opsForValue().setIfAbsent("seckill:stock:" + event.get("voucher_id"), event.get("stock").toString());
            outbox.delivered(id);
            return true;
        }));
    }
    @Scheduled(fixedDelayString = "${hmdp.seckill.publication-poll-ms:250}")
    public void dispatchPending() {
        for (long id : outbox.pendingIds(100)) {
            try { dispatchEvent(id); }
            catch (RuntimeException e) {
                outbox.failed(id, e.toString());
                log.error("Seckill publication retained for retry, eventId={}", id, e);
            }
        }
    }
}
