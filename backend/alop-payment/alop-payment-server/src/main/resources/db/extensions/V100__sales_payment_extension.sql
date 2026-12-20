-- Extension DDL outside frozen spec/alop-v7.0/ for presale escrow merchant binding.
ALTER TABLE tenant_payment_merchant
  ADD COLUMN account_purpose VARCHAR(32) NOT NULL DEFAULT 'OPERATING',
  ADD COLUMN escrow_account_id BIGINT NULL;
