package com.hmdp.order;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Adapted from yudao TradeOrderUpdateServiceImpl#createOrder transaction and stock handler. */
@Service
public class SeckillOrderPersistence {
    private final JdbcTemplate jdbc;

    public SeckillOrderPersistence(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void verifySchema() {
        jdbc.queryForList("SELECT idempotency_key FROM tb_voucher_order LIMIT 0");
        jdbc.queryForList("SELECT order_id FROM tb_seckill_failure LIMIT 0");
    }

    /** 同一券行锁串行化落单和失败裁决，扣减数据库库存与插入订单属于同一事务。 */
    @Transactional(rollbackFor = Exception.class)
    public void create(long orderId, long userId, long voucherId) {
        lockVoucher(voucherId);
        if (exists(orderId)) return;
        if (failed(orderId)) throw new IllegalStateException("Reservation was cancelled");
        Integer duplicate =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM tb_voucher_order WHERE user_id=? AND voucher_id=?",
                        Integer.class,
                        userId,
                        voucherId);
        if (duplicate != 0) throw new IllegalStateException("Duplicate user/voucher reservation");
        if (jdbc.update(
                        "UPDATE tb_seckill_voucher SET stock=stock-1 WHERE voucher_id=? AND"
                            + " stock>0",
                        voucherId)
                != 1) throw new IllegalStateException("Database stock exhausted");
        jdbc.update(
                "INSERT INTO tb_voucher_order(id,user_id,voucher_id,idempotency_key)"
                    + " VALUES(?,?,?,?)",
                orderId,
                userId,
                voucherId,
                "v2:" + userId + ":" + voucherId);
    }

    /** Durable failure wins against late/reclaimed consumers using the same voucher row lock. */
    @Transactional(rollbackFor = Exception.class)
    public boolean markFailed(long orderId, long userId, long voucherId, String reason) {
        lockVoucher(voucherId);
        if (exists(orderId)) return false;
        jdbc.update(
                "INSERT INTO tb_seckill_failure(order_id,user_id,voucher_id,reason) VALUES(?,?,?,?)"
                    + " ON DUPLICATE KEY UPDATE order_id=VALUES(order_id)",
                orderId,
                userId,
                voucherId,
                reason);
        return true;
    }

    /** 消费者和补偿方共同持有这把数据库锁，避免迟到消费者在裁决后再次落单。 */
    private void lockVoucher(long voucherId) {
        jdbc.queryForObject(
                "SELECT stock FROM tb_seckill_voucher WHERE voucher_id=? FOR UPDATE",
                Integer.class,
                voucherId);
    }

    public boolean exists(long orderId) {
        return jdbc.queryForObject(
                        "SELECT COUNT(*) FROM tb_voucher_order WHERE id=?", Integer.class, orderId)
                != 0;
    }

    private boolean failed(long orderId) {
        return jdbc.queryForObject(
                        "SELECT COUNT(*) FROM tb_seckill_failure WHERE order_id=?",
                        Integer.class,
                        orderId)
                != 0;
    }
}
