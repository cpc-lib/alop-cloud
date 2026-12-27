-- Nullable org_id extension for cross-service DataScope filtering (alop-organization integration).
ALTER TABLE bill ADD COLUMN org_id BIGINT NULL;
CREATE INDEX idx_bill_tenant_org ON bill (tenant_id, org_id);
