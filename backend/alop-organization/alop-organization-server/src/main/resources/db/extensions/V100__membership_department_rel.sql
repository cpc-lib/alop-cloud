-- Extension DDL: many-to-many relation between tenant_user_membership and organization_unit.
-- Supports 1 primary department (is_primary=1) + multiple secondary/concurrent departments (is_primary=0).
-- Complements frozen spec/alop-v7.0/ tenant_user_membership.primary_org_id without modifying it.
-- Compatible with MySQL 8 and H2 (MODE=MySQL;DATABASE_TO_LOWER=TRUE).

CREATE TABLE IF NOT EXISTS membership_department_rel (
  id             BIGINT       NOT NULL PRIMARY KEY,
  tenant_id      BIGINT       NOT NULL,
  membership_id  BIGINT       NOT NULL,
  org_id         BIGINT       NOT NULL,
  is_primary     TINYINT(1)   NOT NULL DEFAULT 0,
  title          VARCHAR(64)  NULL,
  status         VARCHAR(32)  NOT NULL DEFAULT 'ACTIVE',
  created_at     DATETIME(3)  NOT NULL,
  updated_at     DATETIME(3)  NOT NULL,
  UNIQUE KEY uk_mem_dept (tenant_id, membership_id, org_id),
  KEY idx_mem_dept_org (tenant_id, org_id, status),
  KEY idx_mem_dept_mem (tenant_id, membership_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
