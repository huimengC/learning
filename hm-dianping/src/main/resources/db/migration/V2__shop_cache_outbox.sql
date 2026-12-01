-- Adapted from transaction-outbox DefaultPersistor/Dialect durable delivery fields.
-- Apply once to the same MySQL schema as tb_shop before starting this version.
CREATE TABLE IF NOT EXISTS tb_shop_cache_outbox (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    shop_id BIGINT UNSIGNED NOT NULL,
    schema_version INT NOT NULL DEFAULT 1,
    attempts INT NOT NULL DEFAULT 0,
    next_attempt_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    delivered_at DATETIME(3) NULL,
    last_error VARCHAR(500) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY ix_shop_cache_pending (delivered_at, next_attempt_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
