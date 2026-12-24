-- Extension DDL outside frozen spec/alop-v7.0/ for multi-tenant e-invoice provider configs (Nuonuo ISV OAuth2 / TENANT_DIRECT).
-- Never stores plaintext appSecret, private keys, or access_token in DB; only SecretManager/Vault references (*_ref).
CREATE TABLE IF NOT EXISTS tenant_invoice_provider_config (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  provider_code VARCHAR(32) NOT NULL,
  auth_mode VARCHAR(32) NOT NULL,
  saler_tax_num VARCHAR(32) NOT NULL,
  saler_name VARCHAR(128) NOT NULL,
  app_key VARCHAR(64) NULL,
  credential_ref VARCHAR(128) NOT NULL,
  token_ref VARCHAR(128) NULL,
  callback_secret_ref VARCHAR(128) NULL,
  default_clerk VARCHAR(64) NULL,
  status VARCHAR(32) NOT NULL,
  effective_from DATETIME(3) NOT NULL,
  effective_to DATETIME(3) NULL,
  version INT NOT NULL DEFAULT 0,
  updated_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_tenant_inv_tax (tenant_id, provider_code, saler_tax_num),
  KEY idx_inv_tax_lookup (provider_code, saler_tax_num, status)
);
