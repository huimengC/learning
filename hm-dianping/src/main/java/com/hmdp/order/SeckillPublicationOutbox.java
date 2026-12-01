package com.hmdp.order;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Map;

/** transaction-outbox DefaultPersistor#save/lock adapted to initial stock publication. */
@Repository
public class SeckillPublicationOutbox {
    private final JdbcTemplate jdbc;
    public SeckillPublicationOutbox(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(long voucherId, int stock) {
        jdbc.update("INSERT INTO tb_seckill_publication_outbox(voucher_id,stock) VALUES(?,?)", voucherId, stock);
    }
    public List<Long> pendingIds(int limit) {
        return jdbc.queryForList("SELECT id FROM tb_seckill_publication_outbox WHERE delivered_at IS NULL " +
                "AND next_attempt_at<=CURRENT_TIMESTAMP(3) ORDER BY id LIMIT ?", Long.class, limit);
    }
    public List<Map<String, Object>> lock(long id) {
        return jdbc.queryForList("SELECT voucher_id,stock FROM tb_seckill_publication_outbox " +
                "WHERE id=? AND delivered_at IS NULL FOR UPDATE", id);
    }
    public void delivered(long id) {
        jdbc.update("UPDATE tb_seckill_publication_outbox SET delivered_at=CURRENT_TIMESTAMP(3),last_error=NULL WHERE id=?", id);
    }
    public void failed(long id, String message) {
        jdbc.update("UPDATE tb_seckill_publication_outbox SET attempts=attempts+1," +
                "next_attempt_at=DATE_ADD(CURRENT_TIMESTAMP(3), INTERVAL 5 SECOND),last_error=? " +
                "WHERE id=? AND delivered_at IS NULL", message.substring(0, Math.min(500, message.length())), id);
    }
}
