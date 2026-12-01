package com.hmdp.infrastructure.cache;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

/** transaction-outbox DefaultPersistor: durable insert in the originating transaction. */
@Repository
public class ShopCacheOutbox {
    private final JdbcTemplate jdbc;
    public ShopCacheOutbox(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordChange(long shopId) {
        jdbc.update("INSERT INTO tb_shop_cache_outbox (shop_id) VALUES (?)", shopId);
    }

    public List<Long> pendingIds(int limit) {
        return jdbc.queryForList("SELECT id FROM tb_shop_cache_outbox WHERE delivered_at IS NULL " +
                "AND next_attempt_at <= CURRENT_TIMESTAMP(3) ORDER BY id LIMIT ?", Long.class, limit);
    }

    public List<Long> lockShop(long eventId) {
        return jdbc.queryForList("SELECT shop_id FROM tb_shop_cache_outbox WHERE id=? " +
                "AND delivered_at IS NULL FOR UPDATE", Long.class, eventId);
    }

    public void markDelivered(long eventId) {
        jdbc.update("UPDATE tb_shop_cache_outbox SET delivered_at=CURRENT_TIMESTAMP(3), last_error=NULL WHERE id=?",
                eventId);
    }

    public void recordFailure(long eventId, int retrySeconds, String message) {
        jdbc.update("UPDATE tb_shop_cache_outbox SET attempts=attempts+1, " +
                        "next_attempt_at=DATE_ADD(CURRENT_TIMESTAMP(3), INTERVAL ? SECOND), last_error=? " +
                        "WHERE id=? AND delivered_at IS NULL", retrySeconds,
                message == null ? "delivery failed" : message.substring(0, Math.min(500, message.length())), eventId);
    }

    public long pendingCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM tb_shop_cache_outbox WHERE delivered_at IS NULL", Long.class);
    }
}
