-- Additive migration. Resolve existing duplicate user/voucher rows BEFORE applying.
-- Reference: yudao mall transaction/idempotency, adapted to original hmdp table.
ALTER TABLE tb_voucher_order ADD COLUMN idempotency_key VARCHAR(100) NULL;
ALTER TABLE tb_voucher_order ADD UNIQUE KEY uk_user_voucher(user_id,voucher_id), ADD UNIQUE KEY uk_idempotency(idempotency_key);
CREATE TABLE tb_seckill_failure (
 order_id BIGINT PRIMARY KEY, user_id BIGINT NOT NULL, voucher_id BIGINT NOT NULL,
 reason VARCHAR(200) NOT NULL, create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
 KEY idx_seckill_failure_voucher(voucher_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
