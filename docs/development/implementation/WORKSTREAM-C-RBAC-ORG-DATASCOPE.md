# Workstream C: IAM Tenant RBAC + Organization / ManagementTeam / DataScope / ResourceACL Report

> **Scope Statement:** This report covers **Workstream C (C1 + C2)** in the A → B → C → D roadmap: tenant-scoped IAM RBAC (`TenantRbacRepository`, `JdbcTenantRbacRepository`, `TenantRbacService`) and `alop-organization-server` (`JdbcOrganizationRepository`, `OrganizationDataScopeService`, `DataScopeType`). It does **not** claim full ALOP Cloud V7.0 production readiness.

## Summary of Delivered Commits

1. **C1 — IAM Tenant RBAC (`8299899`)**:
   - Implemented lock-free, tenant-scoped `TenantRbacRepository` / `JdbcTenantRbacRepository` and `TenantRbacService` covering user listing/creation/detail/update/disable (with optimistic CAS on `tenant_user_membership.version`), role listing/creation/update, permission tree grouping, and tenant membership add/remove, all guarded by real-time effective permission checks.
   - Verified `alop-iam-server` **144 / 144 PASS**.
2. **C2 — Organization Tree, ManagementTeam & DataScope/ResourceACL Engine**:
   - Implemented lock-free, tenant-scoped `JdbcOrganizationRepository` and `OrganizationDataScopeService` over frozen `organization/V1__init.sql` (`organization_unit` materialized `path`/`level_no`, `management_team`, `management_team_member`, `team_resource_relation`, `resource_acl`, `ownership_history`) and row-level `canAccessResource` evaluation (`ALL`, `ORG_AND_SUB`, `ORG_ONLY`, `TEAM`, `SELF` + `ResourceACL` fallback).
   - Verified `alop-organization-server` unit tests PASS.
