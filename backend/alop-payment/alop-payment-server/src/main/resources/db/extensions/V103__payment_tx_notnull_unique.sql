-- Ensure composite UNIQUE KEY columns on payment_transaction & refund_transaction are non-null
-- so MySQL 8.4 strictly rejects duplicate provider trade/refund callbacks across distinct orders.
UPDATE payment_transaction SET provider_merchant_id = '' WHERE provider_merchant_id IS NULL;
ALTER TABLE payment_transaction
  MODIFY COLUMN provider_merchant_id VARCHAR(128) NOT NULL DEFAULT '';

UPDATE refund_transaction SET channel = '' WHERE channel IS NULL;
UPDATE refund_transaction SET merchant_config_id = 0 WHERE merchant_config_id IS NULL;
ALTER TABLE refund_transaction
  MODIFY COLUMN channel VARCHAR(32) NOT NULL DEFAULT '',
  MODIFY COLUMN merchant_config_id BIGINT NOT NULL DEFAULT 0;
