-- Extension DDL for real deposit refund, overpayment refund, and commission/settlement withdraw orders.
-- Does NOT modify frozen spec/alop-v7.0/.

CREATE TABLE IF NOT EXISTS withdraw_order (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  withdraw_no VARCHAR(64) NOT NULL,
  applicant_user_id BIGINT NOT NULL,
  source_type VARCHAR(32) NOT NULL,           -- DEPOSIT_REFUND | OVERPAYMENT_REFUND | TECHNICIAN_COMMISSION | OWNER_SETTLEMENT
  source_id BIGINT NOT NULL,                  -- agreement_id / collection_id / dispatch_id / settlement_id
  channel VARCHAR(32) NOT NULL,               -- WECHAT_REFUND | ALIPAY_REFUND | WECHAT_TRANSFER | ALIPAY_TRANSFER | BANK_FALLBACK
  merchant_mode VARCHAR(32) NOT NULL,         -- TENANT_DIRECT | PLATFORM_MANAGED
  credential_ref VARCHAR(256) NULL,           -- SecretManager ref ONLY (never plaintext keys)
  amount DECIMAL(18,2) NOT NULL,
  currency CHAR(3) NOT NULL DEFAULT 'CNY',
  payee_name VARCHAR(64) NULL,
  payee_account_masked VARCHAR(128) NULL,     -- Masked bank card / wallet account
  payee_bank_name VARCHAR(128) NULL,
  original_payment_no VARCHAR(64) NULL,       -- Required for original-route refund
  status VARCHAR(32) NOT NULL,                -- FROZEN | PENDING_REVIEW | SUBMITTED | WAIT_USER_CONFIRM | UNKNOWN | SUCCEEDED | FAILED
  provider_bill_no VARCHAR(128) NULL,
  fail_reason VARCHAR(512) NULL,
  reviewed_by BIGINT NULL,
  reviewed_at DATETIME(3) NULL,
  finished_at DATETIME(3) NULL,
  version INT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_withdraw_no (tenant_id, withdraw_no),
  KEY idx_withdraw_applicant (tenant_id, applicant_user_id, status),
  KEY idx_withdraw_status (tenant_id, status, updated_at)
);
