CREATE TABLE IF NOT EXISTS operation_work_order (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  work_order_no VARCHAR(64) NOT NULL,
  work_order_type VARCHAR(32) NOT NULL,
  resource_unit_id BIGINT NULL,
  customer_id BIGINT NULL,
  agreement_id BIGINT NULL,
  external_ticket_id VARCHAR(128) NULL,
  priority VARCHAR(16) NOT NULL,
  status VARCHAR(32) NOT NULL,
  assignee_id BIGINT NULL,
  sla_due_at DATETIME(3) NULL,
  description TEXT NULL,
  version INT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_workorder(tenant_id, work_order_no),
  UNIQUE KEY uk_workorder_ticket(tenant_id, external_ticket_id),
  KEY idx_workorder_status(tenant_id, status, sla_due_at)
);

CREATE TABLE IF NOT EXISTS operation_work_order_log (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  work_order_id BIGINT NOT NULL,
  action VARCHAR(32) NOT NULL,
  from_status VARCHAR(32) NULL,
  to_status VARCHAR(32) NULL,
  operator_id BIGINT NULL,
  remark VARCHAR(512) NULL,
  occurred_at DATETIME(3) NOT NULL,
  KEY idx_wo_log(tenant_id, work_order_id)
);

CREATE TABLE IF NOT EXISTS renovation_order (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  renovation_no VARCHAR(64) NOT NULL,
  resource_unit_id BIGINT NOT NULL,
  start_time DATETIME(3) NOT NULL,
  end_time DATETIME(3) NOT NULL,
  status VARCHAR(32) NOT NULL,
  reason VARCHAR(512) NULL,
  version INT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_reno(tenant_id, renovation_no),
  KEY idx_reno_res(tenant_id, resource_unit_id, status)
);

CREATE TABLE IF NOT EXISTS maintenance_order (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  maintenance_no VARCHAR(64) NOT NULL,
  resource_unit_id BIGINT NOT NULL,
  emergency TINYINT NOT NULL DEFAULT 0,
  planned_start DATETIME(3) NULL,
  planned_end DATETIME(3) NULL,
  status VARCHAR(32) NOT NULL,
  problem TEXT NULL,
  version INT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_maint(tenant_id, maintenance_no)
);

CREATE TABLE IF NOT EXISTS complaint (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  complaint_no VARCHAR(64) NOT NULL,
  customer_id BIGINT NOT NULL,
  work_order_id BIGINT NULL,
  category VARCHAR(64) NOT NULL,
  description TEXT NOT NULL,
  status VARCHAR(32) NOT NULL,
  resolution TEXT NULL,
  version INT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_complaint(tenant_id, complaint_no),
  KEY idx_complaint_customer(tenant_id, customer_id, status)
);

CREATE TABLE IF NOT EXISTS handover_operation (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  handover_no VARCHAR(64) NOT NULL,
  agreement_id BIGINT NOT NULL,
  resource_unit_id BIGINT NOT NULL,
  handover_type VARCHAR(16) NOT NULL,
  status VARCHAR(32) NOT NULL,
  water_reading DECIMAL(18,2) NULL,
  electricity_reading DECIMAL(18,2) NULL,
  utility_settled TINYINT NOT NULL DEFAULT 0,
  fixed_utility_mode TINYINT NOT NULL DEFAULT 0,
  parking_space_no VARCHAR(64) NULL,
  vehicle_plate_no VARCHAR(32) NULL,
  access_device_status VARCHAR(128) NULL,
  version INT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_handover_op(tenant_id, handover_no),
  KEY idx_handover_agreement(tenant_id, agreement_id, status)
);

CREATE TABLE IF NOT EXISTS handover_evidence (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  handover_id BIGINT NOT NULL,
  evidence_type VARCHAR(32) NOT NULL,
  evidence_value VARCHAR(512) NOT NULL,
  file_id BIGINT NULL,
  KEY idx_handover_evidence(tenant_id, handover_id)
);

CREATE TABLE IF NOT EXISTS conflict_task (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  task_no VARCHAR(64) NOT NULL,
  resource_unit_id BIGINT NOT NULL,
  source_type VARCHAR(32) NOT NULL,
  source_id BIGINT NOT NULL,
  conflict_start DATETIME(3) NOT NULL,
  conflict_end DATETIME(3) NOT NULL,
  status VARCHAR(32) NOT NULL,
  resolution VARCHAR(512) NULL,
  version INT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_conflict_task(tenant_id, task_no),
  KEY idx_conflict_task_res(tenant_id, resource_unit_id, status)
);
