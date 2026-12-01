CREATE TABLE IF NOT EXISTS document_storage_operation (
 id VARCHAR(36) PRIMARY KEY,
 kind VARCHAR(16) NOT NULL,
 state VARCHAR(24) NOT NULL,
 document_id VARCHAR(64) NOT NULL,
 bucket_name VARCHAR(128) NOT NULL,
 object_key VARCHAR(512) NOT NULL,
 previous_key VARCHAR(512),
 attempts INT NOT NULL DEFAULT 0,
 last_error VARCHAR(500),
 next_attempt_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 completed_at DATETIME(3),
 INDEX idx_document_storage_pending(state,next_attempt_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
