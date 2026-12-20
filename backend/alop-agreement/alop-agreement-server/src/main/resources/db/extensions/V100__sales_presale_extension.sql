-- Extension DDL outside frozen spec/alop-v7.0/ for Approach 1 presale domain (alop-agreement sale/ subpackage).
CREATE TABLE IF NOT EXISTS sale_project_permit (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  asset_id BIGINT NOT NULL,
  permit_no VARCHAR(64) NOT NULL,
  issuing_authority VARCHAR(128) NOT NULL,
  approved_area DECIMAL(14,2) NOT NULL,
  approved_units INT NOT NULL,
  valid_from DATETIME(3) NOT NULL,
  valid_to DATETIME(3) NULL,
  status VARCHAR(32) NOT NULL,
  version INT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_sale_permit (tenant_id, permit_no),
  KEY idx_sale_permit_asset (tenant_id, asset_id, status)
);

CREATE TABLE IF NOT EXISTS sale_escrow_account (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  asset_id BIGINT NOT NULL,
  permit_id BIGINT NOT NULL,
  bank_code VARCHAR(32) NOT NULL,
  bank_name VARCHAR(128) NOT NULL,
  account_no_ciphertext VARCHAR(512) NOT NULL,
  account_masked VARCHAR(64) NOT NULL,
  account_type VARCHAR(32) NOT NULL,
  supervision_cap_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
  status VARCHAR(32) NOT NULL,
  version INT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_sale_escrow (tenant_id, permit_id, bank_code, account_masked)
);

CREATE TABLE IF NOT EXISTS sale_inventory_guard (
  tenant_id BIGINT NOT NULL,
  resource_unit_id BIGINT NOT NULL,
  sale_status VARCHAR(32) NOT NULL,
  active_subscription_id BIGINT NULL,
  active_contract_id BIGINT NULL,
  version INT NOT NULL DEFAULT 0,
  updated_at DATETIME(3) NOT NULL,
  PRIMARY KEY (tenant_id, resource_unit_id)
);

CREATE TABLE IF NOT EXISTS sale_subscription (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  subscription_no VARCHAR(64) NOT NULL,
  permit_id BIGINT NOT NULL,
  asset_id BIGINT NOT NULL,
  customer_id BIGINT NOT NULL,
  delivery_mode VARCHAR(32) NOT NULL,
  agreed_total_price DECIMAL(18,2) NOT NULL,
  deposit_amount DECIMAL(18,2) NOT NULL,
  deposit_paid_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
  deposit_rule VARCHAR(32) NOT NULL,
  cooling_off_until DATETIME(3) NULL,
  expire_at DATETIME(3) NOT NULL,
  converted_contract_id BIGINT NULL,
  org_id BIGINT NULL,
  team_id BIGINT NULL,
  owner_user_id BIGINT NULL,
  status VARCHAR(32) NOT NULL,
  version INT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_sale_sub (tenant_id, subscription_no),
  KEY idx_sale_sub_expire (tenant_id, status, expire_at)
);

CREATE TABLE IF NOT EXISTS sale_subscription_item (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  subscription_id BIGINT NOT NULL,
  resource_unit_id BIGINT NOT NULL,
  estimated_area DECIMAL(12,2) NOT NULL,
  list_unit_price DECIMAL(20,8) NOT NULL,
  agreed_amount DECIMAL(18,2) NOT NULL,
  KEY idx_sale_sub_item (tenant_id, subscription_id),
  KEY idx_sale_sub_unit (tenant_id, resource_unit_id)
);

CREATE TABLE IF NOT EXISTS sale_contract (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  contract_no VARCHAR(64) NOT NULL,
  subscription_id BIGINT NULL,
  permit_id BIGINT NOT NULL,
  asset_id BIGINT NOT NULL,
  customer_id BIGINT NOT NULL,
  delivery_mode VARCHAR(32) NOT NULL,
  payment_method VARCHAR(32) NOT NULL,
  estimated_area DECIMAL(12,2) NOT NULL,
  measured_area DECIMAL(12,2) NULL,
  unit_price DECIMAL(20,8) NOT NULL,
  contract_total_amount DECIMAL(18,2) NOT NULL,
  land_cost_deduction DECIMAL(18,2) NOT NULL DEFAULT 0,
  escrow_account_id BIGINT NOT NULL,
  currency CHAR(3) NOT NULL DEFAULT 'CNY',
  planned_delivery_date DATE NOT NULL,
  org_id BIGINT NULL,
  team_id BIGINT NULL,
  owner_user_id BIGINT NULL,
  status VARCHAR(32) NOT NULL,
  version INT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_sale_contract_no (tenant_id, contract_no),
  UNIQUE KEY uk_sale_contract_sub (tenant_id, subscription_id),
  KEY idx_sale_contract_status (tenant_id, status)
);

CREATE TABLE IF NOT EXISTS sale_contract_item (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  contract_id BIGINT NOT NULL,
  resource_unit_id BIGINT NOT NULL,
  estimated_area DECIMAL(12,2) NOT NULL,
  measured_area DECIMAL(12,2) NULL,
  unit_price DECIMAL(20,8) NOT NULL,
  amount DECIMAL(18,2) NOT NULL,
  KEY idx_sale_contract_item (tenant_id, contract_id),
  KEY idx_sale_contract_unit (tenant_id, resource_unit_id)
);

CREATE TABLE IF NOT EXISTS sale_contract_snapshot (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  contract_id BIGINT NOT NULL,
  snapshot_version INT NOT NULL,
  snapshot_type VARCHAR(32) NOT NULL,
  payload JSON NOT NULL,
  file_id BIGINT NULL,
  file_sha256 VARCHAR(128) NULL,
  created_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_sale_snapshot (tenant_id, contract_id, snapshot_version, snapshot_type)
);

CREATE TABLE IF NOT EXISTS sale_online_filing (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  contract_id BIGINT NOT NULL,
  filing_request_no VARCHAR(64) NOT NULL,
  gov_filing_no VARCHAR(128) NULL,
  provider VARCHAR(32) NOT NULL,
  submitted_at DATETIME(3) NULL,
  filed_at DATETIME(3) NULL,
  status VARCHAR(32) NOT NULL,
  last_error VARCHAR(512) NULL,
  version INT NOT NULL DEFAULT 0,
  updated_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_sale_filing_req (tenant_id, filing_request_no),
  UNIQUE KEY uk_sale_filing_gov (tenant_id, gov_filing_no)
);

CREATE TABLE IF NOT EXISTS sale_payment_milestone (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  contract_id BIGINT NOT NULL,
  milestone_seq INT NOT NULL,
  milestone_type VARCHAR(32) NOT NULL,
  due_date DATE NOT NULL,
  planned_amount DECIMAL(18,2) NOT NULL,
  paid_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
  escrow_required TINYINT NOT NULL DEFAULT 1,
  escrow_account_id BIGINT NOT NULL,
  billing_bill_id BIGINT NULL,
  status VARCHAR(32) NOT NULL,
  version INT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_sale_ms (tenant_id, contract_id, milestone_seq),
  KEY idx_sale_ms_due (tenant_id, status, due_date)
);

CREATE TABLE IF NOT EXISTS sale_area_settlement (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  settlement_no VARCHAR(64) NOT NULL,
  contract_id BIGINT NOT NULL,
  estimated_area DECIMAL(12,2) NOT NULL,
  measured_area DECIMAL(12,2) NOT NULL,
  diff_area DECIMAL(12,2) NOT NULL,
  diff_ratio DECIMAL(12,6) NOT NULL,
  unit_price DECIMAL(20,8) NOT NULL,
  settlement_rule VARCHAR(32) NOT NULL,
  buyer_payable_diff DECIMAL(18,2) NOT NULL,
  developer_absorbed_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
  buyer_can_cancel TINYINT NOT NULL DEFAULT 0,
  status VARCHAR(32) NOT NULL,
  version INT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_sale_area_no (tenant_id, settlement_no),
  KEY idx_sale_area_contract (tenant_id, contract_id, status)
);

CREATE TABLE IF NOT EXISTS sale_mortgage_application (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  mortgage_no VARCHAR(64) NOT NULL,
  contract_id BIGINT NOT NULL,
  bank_code VARCHAR(32) NOT NULL,
  bank_name VARCHAR(128) NOT NULL,
  loan_amount DECIMAL(18,2) NOT NULL,
  loan_term_months INT NOT NULL,
  escrow_account_id BIGINT NOT NULL,
  provider_ref VARCHAR(128) NULL,
  disbursed_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
  status VARCHAR(32) NOT NULL,
  version INT NOT NULL DEFAULT 0,
  updated_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_sale_mortgage_no (tenant_id, mortgage_no),
  KEY idx_sale_mortgage_contract (tenant_id, contract_id, status)
);

CREATE TABLE IF NOT EXISTS sale_title_transfer (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  transfer_no VARCHAR(64) NOT NULL,
  contract_id BIGINT NOT NULL,
  handover_date DATE NULL,
  deed_tax_cleared TINYINT NOT NULL DEFAULT 0,
  maintenance_fund_cleared TINYINT NOT NULL DEFAULT 0,
  area_diff_cleared TINYINT NOT NULL DEFAULT 0,
  mortgage_registered TINYINT NOT NULL DEFAULT 0,
  cert_no VARCHAR(128) NULL,
  completed_at DATETIME(3) NULL,
  status VARCHAR(32) NOT NULL,
  version INT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_sale_transfer_no (tenant_id, transfer_no),
  UNIQUE KEY uk_sale_transfer_contract (tenant_id, contract_id)
);

CREATE TABLE IF NOT EXISTS sale_cancellation (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  cancel_no VARCHAR(64) NOT NULL,
  source_type VARCHAR(32) NOT NULL,
  source_id BIGINT NOT NULL,
  reason_code VARCHAR(64) NOT NULL,
  applicant_id BIGINT NOT NULL,
  approver_id BIGINT NULL,
  refundable_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
  forfeited_deposit_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
  penalty_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
  filing_revoked TINYINT NOT NULL DEFAULT 0,
  status VARCHAR(32) NOT NULL,
  version INT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_sale_cancel_no (tenant_id, cancel_no),
  KEY idx_sale_cancel_source (tenant_id, source_type, source_id)
);

CREATE TABLE IF NOT EXISTS sale_commission_record (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  commission_no VARCHAR(64) NOT NULL,
  contract_id BIGINT NOT NULL,
  channel_type VARCHAR(32) NOT NULL,
  beneficiary_supplier_id BIGINT NOT NULL,
  commission_base_amount DECIMAL(18,2) NOT NULL,
  commission_rate DECIMAL(10,6) NOT NULL,
  gross_commission DECIMAL(18,2) NOT NULL,
  clawback_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
  trigger_stage VARCHAR(32) NOT NULL,
  ap_payable_id BIGINT NULL,
  status VARCHAR(32) NOT NULL,
  version INT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_sale_comm_no (tenant_id, commission_no),
  UNIQUE KEY uk_sale_comm_stage (tenant_id, contract_id, beneficiary_supplier_id, trigger_stage)
);

CREATE TABLE IF NOT EXISTS sale_tax_snapshot (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  business_type VARCHAR(32) NOT NULL,
  business_id BIGINT NOT NULL,
  jurisdiction_code VARCHAR(64) NOT NULL,
  tax_profile_code VARCHAR(64) NOT NULL,
  rule_version_summary JSON NOT NULL,
  vat_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
  deed_tax_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
  stamp_duty_amount DECIMAL(18,2) NOT NULL DEFAULT 0,
  lat_prepay_estimate DECIMAL(18,2) NOT NULL DEFAULT 0,
  currency CHAR(3) NOT NULL DEFAULT 'CNY',
  calculated_at DATETIME(3) NOT NULL,
  KEY idx_sale_tax_snap (tenant_id, business_type, business_id)
);
