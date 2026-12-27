-- Nullable org_id extension for cross-service DataScope filtering (alop-organization integration).
ALTER TABLE customer ADD COLUMN org_id BIGINT NULL;
CREATE INDEX idx_customer_tenant_org ON customer (tenant_id, org_id);
