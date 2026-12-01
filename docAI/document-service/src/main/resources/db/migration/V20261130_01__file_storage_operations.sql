-- transaction-outbox DefaultPersistor fields; explicit migration before deploying file-service.
CREATE TABLE IF NOT EXISTS file_storage_operation (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    kind VARCHAR(16) NOT NULL,
    state VARCHAR(20) NOT NULL,
    file_id VARCHAR(64) NOT NULL,
    bucket_name VARCHAR(128) NOT NULL,
    object_key VARCHAR(512) NOT NULL,
    storage_type VARCHAR(32) NOT NULL,
    local_root VARCHAR(1024) NOT NULL,
    payload JSON NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    next_attempt_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    last_error VARCHAR(500) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    completed_at DATETIME(3) NULL,
    KEY ix_file_operation_pending(state,next_attempt_at,created_at),
    KEY ix_file_operation_file(file_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
