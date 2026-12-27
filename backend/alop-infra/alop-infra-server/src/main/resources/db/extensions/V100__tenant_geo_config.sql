-- Extension DDL: per-tenant geocoding provider configuration (alop_infra).
-- Never stores plaintext API keys; credential_ref points to env:// or vault:// secret storage.
-- Compatible with MySQL 8 and H2 (MODE=MySQL;DATABASE_TO_LOWER=TRUE).

CREATE TABLE IF NOT EXISTS tenant_geo_config (
  id              BIGINT       NOT NULL PRIMARY KEY,
  tenant_id       BIGINT       NOT NULL,
  mode            VARCHAR(32)  NOT NULL DEFAULT 'PLATFORM_MANAGED',
  provider        VARCHAR(32)  NOT NULL DEFAULT 'AMAP',
  credential_ref  VARCHAR(255) NULL,
  monthly_quota   INT          NOT NULL DEFAULT 5000,
  status          VARCHAR(32)  NOT NULL DEFAULT 'ACTIVE',
  version         INT          NOT NULL DEFAULT 0,
  updated_at      DATETIME(3)  NOT NULL,
  UNIQUE KEY uk_tenant_geo_config_tenant (tenant_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
