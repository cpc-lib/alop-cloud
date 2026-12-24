-- Extension tables for alop-integration domain aggregates (ExternalProvider, CredentialMetadata, WebhookEndpoint).
-- Credentials and webhook signing secrets store external references ONLY (never plaintext secrets).

CREATE TABLE integration_provider (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  provider_code VARCHAR(64) NOT NULL,
  display_name VARCHAR(128) NOT NULL,
  provider_type VARCHAR(32) NOT NULL,
  endpoint_url VARCHAR(512) NOT NULL,
  credential_metadata_id BIGINT NOT NULL,
  status VARCHAR(32) NOT NULL,
  version INT NOT NULL DEFAULT 0,
  updated_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_integration_provider_code(tenant_id, provider_code),
  KEY idx_integration_provider_tenant_status(tenant_id, status)
);

CREATE TABLE integration_credential_metadata (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  provider_code VARCHAR(64) NOT NULL,
  key_alias VARCHAR(128) NOT NULL,
  secret_reference VARCHAR(512) NOT NULL,
  key_version INT NOT NULL DEFAULT 1,
  status VARCHAR(32) NOT NULL,
  expires_at DATETIME(3) NULL,
  rotated_at DATETIME(3) NULL,
  revoke_reason VARCHAR(512) NULL,
  version INT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_integration_credential_alias(tenant_id, provider_code, key_alias),
  KEY idx_integration_credential_provider(tenant_id, provider_code, status)
);

CREATE TABLE integration_webhook_endpoint (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  provider_code VARCHAR(64) NOT NULL,
  callback_path VARCHAR(256) NOT NULL,
  signing_secret_reference VARCHAR(512) NOT NULL,
  enabled TINYINT NOT NULL DEFAULT 1,
  version INT NOT NULL DEFAULT 0,
  updated_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_integration_webhook_path(tenant_id, callback_path),
  KEY idx_integration_webhook_provider(tenant_id, provider_code)
);
