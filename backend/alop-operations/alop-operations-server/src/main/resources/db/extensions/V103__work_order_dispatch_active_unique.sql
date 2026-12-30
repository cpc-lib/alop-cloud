-- Extension DDL: prevents concurrent duplicate active dispatches on the same work order
-- so completing two external dispatches can never generate duplicate AP payables (P0-13).

ALTER TABLE work_order_dispatch
  ADD COLUMN active_work_order_id BIGINT GENERATED ALWAYS AS (
    CASE WHEN status IN ('OFFERED', 'ACCEPTED', 'ARRIVED', 'COMPLETED') THEN work_order_id ELSE NULL END
  ) STORED,
  ADD UNIQUE KEY uk_wo_dispatch_active (tenant_id, active_work_order_id);
