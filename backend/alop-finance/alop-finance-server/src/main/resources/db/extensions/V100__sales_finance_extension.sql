-- Extension DDL outside frozen spec/alop-v7.0/ for presale receivables and offline escrow bank wires.
ALTER TABLE receivable
  ADD COLUMN source_type VARCHAR(16) NOT NULL DEFAULT 'LEASE',
  ADD COLUMN milestone_id BIGINT NULL,
  ADD COLUMN escrow_account_id BIGINT NULL;

CREATE TABLE IF NOT EXISTS escrow_bank_instruction (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  instruction_no VARCHAR(64) NOT NULL,
  escrow_account_id BIGINT NOT NULL,
  direction VARCHAR(16) NOT NULL,
  source_type VARCHAR(32) NOT NULL,
  source_id BIGINT NOT NULL,
  amount DECIMAL(18,2) NOT NULL,
  currency CHAR(3) NOT NULL DEFAULT 'CNY',
  bank_ref VARCHAR(128) NULL,
  status VARCHAR(32) NOT NULL,
  version INT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_escrow_inst_no (tenant_id, instruction_no),
  KEY idx_escrow_inst_acct (tenant_id, escrow_account_id, status)
);
