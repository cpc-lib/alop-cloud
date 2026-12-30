-- Extension DDL: lock-free concurrency guards for membership_department_rel and organization_unit.
-- 1. Enforces at most one ACTIVE primary department per (tenant_id, membership_id) via generated column UNIQUE index.
-- 2. Adds per-membership version guard table to serialize replaceDepartments without empty-gap DELETE deadlocks.
-- 3. Adds per-tenant organization_tree_version guard table to serialize structural tree creates/moves.

ALTER TABLE membership_department_rel
  ADD COLUMN primary_slot TINYINT GENERATED ALWAYS AS (
    CASE WHEN is_primary = 1 AND status = 'ACTIVE' THEN 1 ELSE NULL END
  ) STORED,
  ADD UNIQUE KEY uk_mem_primary_dept (tenant_id, membership_id, primary_slot);

CREATE TABLE IF NOT EXISTS membership_dept_guard (
  tenant_id      BIGINT      NOT NULL,
  membership_id  BIGINT      NOT NULL,
  version        BIGINT      NOT NULL DEFAULT 0,
  updated_at     DATETIME(3) NOT NULL,
  PRIMARY KEY (tenant_id, membership_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS organization_tree_version (
  tenant_id      BIGINT      NOT NULL PRIMARY KEY,
  version        BIGINT      NOT NULL DEFAULT 0,
  updated_at     DATETIME(3) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
