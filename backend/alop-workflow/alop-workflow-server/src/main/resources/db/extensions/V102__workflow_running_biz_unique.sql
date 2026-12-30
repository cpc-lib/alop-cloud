-- Extension DDL: enforces at most one active RUNNING workflow instance per
-- (tenant_id, business_type, business_id) so concurrent submissions can never create
-- duplicate competing approval instances (P1-22).

ALTER TABLE workflow_instance
  ADD COLUMN active_running_slot TINYINT GENERATED ALWAYS AS (
    CASE WHEN status = 'RUNNING' THEN 1 ELSE NULL END
  ) STORED,
  ADD UNIQUE KEY uk_wf_running_biz (tenant_id, business_type, business_id, active_running_slot);
