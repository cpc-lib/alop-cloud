-- Add explicit Tenant create request identity without modifying frozen V1__init.sql
ALTER TABLE tenant ADD COLUMN tenant_create_request_id VARCHAR(128) NULL AFTER id;
UPDATE tenant SET tenant_create_request_id = CONCAT('legacy-tenant-', id) WHERE tenant_create_request_id IS NULL;
ALTER TABLE tenant MODIFY COLUMN tenant_create_request_id VARCHAR(128) NOT NULL;
ALTER TABLE tenant ADD UNIQUE KEY uk_tenant_create_request_id (tenant_create_request_id);
