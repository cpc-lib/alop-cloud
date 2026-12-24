-- Extension DDL outside frozen spec/alop-v7.0/ per docs/architecture/ASSET-CERTIFICATE-AND-OWNERSHIP-DESIGN.md
-- Supports multi-certificate ledger (real estate, land, fire safety, lease filing) and ownership units with ratios.
CREATE TABLE IF NOT EXISTS asset_certificate (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  asset_id BIGINT NOT NULL,
  resource_unit_id BIGINT NULL,
  cert_type VARCHAR(32) NOT NULL,
  cert_no VARCHAR(128) NOT NULL,
  owner_unit_name VARCHAR(256) NULL,
  issuing_authority VARCHAR(128) NULL,
  cert_area DECIMAL(12,2) NULL,
  usage_type VARCHAR(64) NULL,
  issued_date DATE NULL,
  expire_date DATE NULL,
  encumbrance_status VARCHAR(32) NOT NULL DEFAULT 'CLEAR',
  status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  file_id BIGINT NULL,
  remark VARCHAR(512) NULL,
  version INT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_asset_cert (tenant_id, cert_type, cert_no),
  KEY idx_asset_cert_target (tenant_id, asset_id, resource_unit_id, status),
  KEY idx_asset_cert_expire (tenant_id, status, expire_date)
);

CREATE TABLE IF NOT EXISTS asset_ownership_unit (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  asset_id BIGINT NOT NULL,
  resource_unit_id BIGINT NULL,
  owner_ref_type VARCHAR(32) NOT NULL,
  owner_ref_id BIGINT NULL,
  owner_unit_name VARCHAR(256) NOT NULL,
  owner_credit_code VARCHAR(64) NULL,
  ownership_ratio DECIMAL(5,2) NOT NULL DEFAULT 100.00,
  is_primary TINYINT NOT NULL DEFAULT 1,
  effective_from DATE NOT NULL,
  effective_to DATE NULL,
  status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  version INT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  KEY idx_asset_owner_target (tenant_id, asset_id, resource_unit_id, status)
);
