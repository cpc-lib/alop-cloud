-- Extension DDL outside frozen spec/alop-v7.0/ distinguishing LEASE vs SALE bills.
ALTER TABLE bill
  ADD COLUMN source_type VARCHAR(16) NOT NULL DEFAULT 'LEASE',
  ADD COLUMN milestone_id BIGINT NULL,
  ADD COLUMN escrow_account_id BIGINT NULL;
