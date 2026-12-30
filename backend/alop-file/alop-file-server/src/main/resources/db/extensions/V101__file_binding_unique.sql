-- Extension DDL: enforces unique file bindings per (tenant_id, file_id, business_type, business_id, tag)
-- so concurrent bindFile calls are strictly idempotent without duplicate rows (P2-12).

ALTER TABLE file_binding
  ADD UNIQUE KEY uk_file_binding_unique (tenant_id, file_id, business_type, business_id, tag);
