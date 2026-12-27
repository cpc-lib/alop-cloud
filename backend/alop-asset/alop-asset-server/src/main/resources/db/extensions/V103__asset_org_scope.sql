-- Nullable org_id extension for cross-service DataScope filtering (alop-organization integration).
ALTER TABLE asset ADD COLUMN org_id BIGINT NULL;
CREATE INDEX idx_asset_tenant_org ON asset (tenant_id, org_id);
