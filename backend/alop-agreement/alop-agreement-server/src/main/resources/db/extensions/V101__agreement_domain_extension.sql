-- Extension DDL outside frozen spec/alop-v7.0/ for agreement domain item snapshots and persisted transfer saga.
ALTER TABLE agreement_item ADD COLUMN chargeable_area_snapshot DECIMAL(12,2) NULL;
ALTER TABLE agreement_item ADD COLUMN property_fee_rate VARCHAR(64) NULL;
ALTER TABLE agreement_item ADD COLUMN property_fee_period VARCHAR(32) NULL;
ALTER TABLE agreement_item ADD COLUMN utility_meter_refs VARCHAR(1024) NULL;
ALTER TABLE agreement_item ADD COLUMN utility_tariff_policy_id VARCHAR(128) NULL;
ALTER TABLE agreement_item ADD COLUMN parking_profile_snapshot VARCHAR(2048) NULL;

CREATE TABLE IF NOT EXISTS agreement_resource_transfer_saga (
  id BIGINT NOT NULL,
  tenant_id BIGINT NOT NULL,
  transfer_id BIGINT NOT NULL,
  agreement_id BIGINT NOT NULL,
  from_resource_unit_id BIGINT NOT NULL,
  to_resource_unit_id BIGINT NOT NULL,
  status VARCHAR(32) NOT NULL,
  source_released TINYINT NOT NULL DEFAULT 0,
  last_error VARCHAR(512) NULL,
  updated_at DATETIME(3) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_transfer_saga (tenant_id, transfer_id)
);
