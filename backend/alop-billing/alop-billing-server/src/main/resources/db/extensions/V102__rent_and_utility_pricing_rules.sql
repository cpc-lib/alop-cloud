-- Extension DDL outside frozen spec/alop-v7.0/ for reusable Rent Pricing Rules
-- and extended Utility Tariff Policy parameters (multiplier, loss factor, allocation, min charge).

CREATE TABLE IF NOT EXISTS rent_pricing_rule (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  rule_code VARCHAR(64) NOT NULL,
  rule_name VARCHAR(128) NOT NULL,
  charge_mode VARCHAR(32) NOT NULL,
  unit_price DECIMAL(20,6) NOT NULL,
  currency CHAR(3) NOT NULL DEFAULT 'CNY',
  payment_cycle VARCHAR(24) NOT NULL DEFAULT 'MONTHLY',
  free_rent_days INT NOT NULL DEFAULT 0,
  escalation_rate_pct DECIMAL(8,4) NOT NULL DEFAULT 0.0000,
  escalation_interval_months INT NOT NULL DEFAULT 12,
  late_fee_daily_rate_pct DECIMAL(8,4) NOT NULL DEFAULT 0.0000,
  grace_days INT NOT NULL DEFAULT 0,
  rounding_mode VARCHAR(16) NOT NULL DEFAULT 'HALF_UP',
  status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
  effective_from DATE NOT NULL,
  effective_to DATE NULL,
  remark VARCHAR(500) NULL,
  version INT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_rent_pricing_rule_code (tenant_id, rule_code),
  KEY idx_rent_pricing_rule_status (tenant_id, status, effective_from)
);

CREATE TABLE IF NOT EXISTS utility_tariff_policy_ext (
  tariff_plan_id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  meter_multiplier_default DECIMAL(12,4) NOT NULL DEFAULT 1.0000,
  loss_factor_pct DECIMAL(8,4) NOT NULL DEFAULT 0.0000,
  allocation_method VARCHAR(32) NOT NULL DEFAULT 'DIRECT',
  min_charge_amount DECIMAL(18,2) NOT NULL DEFAULT 0.00,
  peak_hours_desc VARCHAR(255) NULL,
  remark VARCHAR(500) NULL,
  version INT NOT NULL DEFAULT 0,
  updated_at DATETIME(3) NOT NULL,
  KEY idx_tariff_ext_tenant (tenant_id)
);
