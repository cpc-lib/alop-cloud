-- Extension DDL outside frozen spec/alop-v7.0/ adding alop-infra domain persistence tables.
CREATE TABLE IF NOT EXISTS audit_log (
  id BIGINT NOT NULL,
  tenant_id BIGINT NOT NULL,
  actor_id BIGINT NOT NULL,
  category VARCHAR(32) NOT NULL,
  action VARCHAR(128) NOT NULL,
  resource_type VARCHAR(64) NOT NULL,
  resource_id VARCHAR(128) NOT NULL,
  before_digest VARCHAR(255) NULL,
  after_digest VARCHAR(255) NULL,
  trace_id VARCHAR(128) NULL,
  immutable TINYINT(1) NOT NULL DEFAULT 1,
  occurred_at DATETIME(3) NOT NULL,
  PRIMARY KEY (id),
  KEY idx_audit_log_tenant_category_occurred (tenant_id, category, occurred_at, id)
);

CREATE TABLE IF NOT EXISTS integration_task (
  id BIGINT NOT NULL,
  tenant_id BIGINT NOT NULL,
  task_type VARCHAR(64) NOT NULL,
  business_ref VARCHAR(128) NOT NULL,
  status VARCHAR(32) NOT NULL,
  retry_count INT NOT NULL DEFAULT 0,
  max_retries INT NOT NULL,
  next_retry_at DATETIME(3) NULL,
  last_error_code VARCHAR(64) NULL,
  last_error_message VARCHAR(1024) NULL,
  owner_id BIGINT NULL,
  resolution_note VARCHAR(1024) NULL,
  version INT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  PRIMARY KEY (id),
  KEY idx_integration_task_tenant_status (tenant_id, status, id)
);

CREATE TABLE IF NOT EXISTS job_meta (
  id BIGINT NOT NULL,
  tenant_id BIGINT NOT NULL,
  job_name VARCHAR(128) NOT NULL,
  cron_expression VARCHAR(64) NOT NULL,
  owner_service VARCHAR(64) NOT NULL,
  status VARCHAR(32) NOT NULL,
  last_run_at DATETIME(3) NULL,
  last_run_status VARCHAR(32) NULL,
  next_run_at DATETIME(3) NULL,
  version INT NOT NULL DEFAULT 0,
  updated_at DATETIME(3) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_job_meta_tenant_name (tenant_id, job_name)
);
