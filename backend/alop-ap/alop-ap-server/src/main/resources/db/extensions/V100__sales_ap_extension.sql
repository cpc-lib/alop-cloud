-- Extension DDL outside frozen spec/alop-v7.0/ adding idempotent business source uniqueness on AP payables.
ALTER TABLE payable
  ADD UNIQUE KEY uk_payable_source (tenant_id, source_type, source_id);
