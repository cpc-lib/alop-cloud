-- Extension DDL for ALOP Cloud Work Order Billing (FREE/PAID) & External Dispatch
-- Does NOT modify frozen spec/alop-v7.0/

CREATE TABLE IF NOT EXISTS work_order_charge (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  work_order_id BIGINT NOT NULL,
  charge_mode VARCHAR(32) NOT NULL,
  payer_type VARCHAR(32) NOT NULL,
  responsibility_reason VARCHAR(256) NULL,
  material_fee DECIMAL(12,2) NOT NULL DEFAULT 0.00,
  labor_fee DECIMAL(12,2) NOT NULL DEFAULT 0.00,
  total_amount DECIMAL(12,2) NOT NULL DEFAULT 0.00,
  vendor_settle_amount DECIMAL(12,2) NOT NULL DEFAULT 0.00,
  currency CHAR(3) NOT NULL DEFAULT 'CNY',
  payment_status VARCHAR(32) NOT NULL DEFAULT 'NOT_REQUIRED',
  bill_id BIGINT NULL,
  ap_payable_id BIGINT NULL,
  user_confirmed_at DATETIME(3) NULL,
  version INT NOT NULL DEFAULT 0,
  updated_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_wo_charge (tenant_id, work_order_id)
);

CREATE TABLE IF NOT EXISTS work_order_dispatch (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  work_order_id BIGINT NOT NULL,
  dispatch_mode VARCHAR(32) NOT NULL,
  assignee_type VARCHAR(32) NOT NULL,
  assignee_id BIGINT NULL,
  supplier_id BIGINT NULL,
  status VARCHAR(32) NOT NULL,
  respond_deadline_at DATETIME(3) NULL,
  accepted_at DATETIME(3) NULL,
  arrived_at DATETIME(3) NULL,
  completed_at DATETIME(3) NULL,
  checkin_lat DECIMAL(10,7) NULL,
  checkin_lng DECIMAL(10,7) NULL,
  before_file_ids VARCHAR(512) NULL,
  after_file_ids VARCHAR(512) NULL,
  warranty_days INT NOT NULL DEFAULT 30,
  version INT NOT NULL DEFAULT 0,
  updated_at DATETIME(3) NOT NULL,
  KEY idx_wo_dispatch_order (tenant_id, work_order_id, status),
  KEY idx_wo_dispatch_assignee (tenant_id, assignee_id, status)
);
