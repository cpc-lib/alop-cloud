-- Durable Saga persistence tables (alop-spring-boot-starter-saga).
-- Extension DDL outside frozen spec/alop-v7.0/.

CREATE TABLE IF NOT EXISTS saga_instance (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  saga_type VARCHAR(64) NOT NULL,
  saga_key VARCHAR(128) NOT NULL,
  status VARCHAR(32) NOT NULL,
  payload TEXT NULL,
  attempt_count INT NOT NULL DEFAULT 0,
  last_error VARCHAR(512) NULL,
  next_retry_at DATETIME(3) NULL,
  claim_token VARCHAR(128) NULL,
  lease_until DATETIME(3) NULL,
  version INT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_saga_instance (tenant_id, saga_type, saga_key),
  KEY idx_saga_instance_due (status, next_retry_at, lease_until, id)
);

CREATE TABLE IF NOT EXISTS saga_step (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  saga_id BIGINT NOT NULL,
  step_name VARCHAR(128) NOT NULL,
  step_seq INT NOT NULL,
  status VARCHAR(32) NOT NULL,
  attempt_count INT NOT NULL DEFAULT 0,
  last_error VARCHAR(512) NULL,
  executed_at DATETIME(3) NULL,
  UNIQUE KEY uk_saga_step (tenant_id, saga_id, step_name),
  KEY idx_saga_step_saga (tenant_id, saga_id, step_seq)
);
