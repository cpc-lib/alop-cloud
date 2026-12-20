-- Extension DDL outside frozen spec/alop-v7.0/ for differentiated presale tax rules (zero hardcoded rates).
CREATE TABLE IF NOT EXISTS tax_tier_bracket (
  id BIGINT NOT NULL,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  jurisdiction_code VARCHAR(64) NOT NULL,
  tax_type VARCHAR(32) NOT NULL,
  property_type VARCHAR(32) NOT NULL,
  buyer_home_ordinal VARCHAR(32) NOT NULL,
  area_min_exclusive DECIMAL(12,2) NOT NULL DEFAULT 0,
  area_max_inclusive DECIMAL(12,2) NULL,
  tax_rate DECIMAL(20,8) NOT NULL,
  effective_from DATETIME(3) NOT NULL,
  effective_to DATETIME(3) NULL,
  version_no INT NOT NULL DEFAULT 1,
  status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  PRIMARY KEY (id),
  KEY idx_tax_tier_lookup (tenant_id, jurisdiction_code, tax_type, property_type, buyer_home_ordinal, status)
);

CREATE TABLE IF NOT EXISTS tax_deduction_rule (
  id BIGINT NOT NULL,
  tenant_id BIGINT NOT NULL DEFAULT 0,
  jurisdiction_code VARCHAR(64) NOT NULL,
  vat_mode VARCHAR(32) NOT NULL,
  deduction_type VARCHAR(32) NOT NULL,
  allowed_ratio DECIMAL(10,6) NOT NULL DEFAULT 1.000000,
  effective_from DATETIME(3) NOT NULL,
  effective_to DATETIME(3) NULL,
  version_no INT NOT NULL DEFAULT 1,
  status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  PRIMARY KEY (id),
  KEY idx_tax_ded_lookup (tenant_id, jurisdiction_code, vat_mode, deduction_type, status)
);
