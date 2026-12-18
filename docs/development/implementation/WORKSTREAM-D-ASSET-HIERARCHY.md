# Workstream D: P1 Asset & Resource Hierarchy (`alop-asset-server`) Report

> **Scope Statement:** This report covers the **Workstream D core slice** in the A → B → C → D roadmap: `alop-asset-server` Asset → Space → ResourceUnit hierarchy, optimistic-CAS asset submission (`DRAFT -> ACTIVE`), whole-vs-room `resource_conflict_group` expansion, `renovation_order` overlap guard, and tenant-scoped `checkAvailability`. It does **not** claim full `alop-asset` (valuation/offering/listing/maintenance/work-order) or ALOP Cloud V7.0 production readiness.

## Summary of Delivered Changes

- **`JdbcAssetRepository`** (`backend/alop-asset/alop-asset-server`): Lock-free, tenant-scoped JDBC persistence over frozen `asset/V1__init.sql` (`asset`, `asset_space`, `resource_unit`, `resource_conflict_group`, `resource_conflict_group_member`, `renovation_order`), with optimistic CAS on `asset` submission (`WHERE tenant_id = ? AND id = ? AND status = 'DRAFT' AND version = ? AND deleted = 0`) and zero `SELECT ... FOR UPDATE`.
- **`AssetHierarchyService`** & **`AssetHierarchyServiceTest`**: End-to-end hierarchy creation, optimistic CAS submission, conflict group expansion (`WHOLE_VS_ROOM`), renovation overlap blocking across conflict-group peers, and cross-tenant denial.
