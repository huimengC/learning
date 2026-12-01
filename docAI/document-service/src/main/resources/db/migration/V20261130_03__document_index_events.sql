CREATE TABLE IF NOT EXISTS document_index_event (
 id VARCHAR(36) PRIMARY KEY,
 payload JSON NOT NULL,
 delivered BOOLEAN NOT NULL DEFAULT FALSE,
 attempts INT NOT NULL DEFAULT 0,
 last_error VARCHAR(500),
 next_attempt_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 delivered_at DATETIME(3),
 INDEX idx_document_index_event_pending(delivered,next_attempt_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
