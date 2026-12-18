# TASK-003: IAM Platform Authorization Implementation Report

## Summary

Implemented IAM's independent platform RBAC authorization model and fail-closed internal authorization API per `docs/superpowers/specs/2026-10-26-task-003-iam-platform-authorization-design.md` and `docs/superpowers/plans/2026-10-26-task-003-iam-platform-authorization.md`, connecting live with Tenant v2's `IamPlatformAuthorizationClient` (`f283dc0`, `7e5a6d9`):

- **Task 1 — Frozen V2 migration & internal API contracts (`abc4ff5`)**:
  - Created `spec/alop-v7.0/03-database/flyway/iam/V2__platform_authorization.sql` defining `platform_role`, `platform_permission`, `platform_role_permission`, and `platform_user_role` with zero `tenant_id`, zero foreign keys, deterministic catalog seed (`PLATFORM_TENANT_OPERATOR` -> `platform:tenant:create`), and zero default user assignments.
  - Updated `spec/alop-v7.0/02-domain/iam-organization/DOMAIN-SPEC.md` and `backend/alop-iam/MODULE-SPEC.md` with platform authorization ownership and invariants.
  - Created `spec/alop-v7.0/04-openapi/iam-internal.yaml` (`POST /internal/iam/v1/platform/authorize` under `platformServiceMtls`, preserving `/internal/iam/v1/membership/verify`) and registered operations in `API-CATALOG.yaml` and `TRACEABILITY-MATRIX.csv` (`IAM-PLATFORM-AUTH-001`).
- **Task 2 — IAM platform JWT & RBAC authorizer (`29e56fb`)**:
  - Added API DTOs (`PlatformAuthorizationRequest`, `PlatformAuthorizationResponse`, `PlatformAuthorizationError`) in `alop-iam-api`.
  - Implemented `PlatformAuthorizationDecision`, `PlatformAuthorizationService`, `PlatformAuthorizationAuthority`, `JwtPlatformAuthorizer` (strict RS256, exact `iss`, `aud`, `exp`/`nbf`/`iat` window, positive numeric `sub`, no tenant claims required), and `JdbcPlatformAuthorizationAuthority` (live 5-table parameterized query requiring `status='ACTIVE'` on every link and never reading `tenant_user_membership`, `role`, or `user_role`).
- **Task 3 — Internal mTLS endpoint & fail-fast configuration (`bd52f48`)**:
  - Implemented `PlatformAuthorizationController` (`POST /internal/iam/v1/platform/authorize`) with visible-ASCII bounded Bearer token extraction, request validation before service dispatch, and fail-closed 400/401/403/503 mapping with zero token or SQL disclosure.
  - Wired `IamJwtProperties` + `IamPlatformAuthorizationConfiguration` (`alop.security.jwt.{jwk-set-uri,issuer,audience,jwk-timeout}`) and `server.ssl.client-auth: need` in `backend/alop-iam/alop-iam-server/src/main/resources/application.yml`.
- **Task 6 — Real MySQL 8.4 + RS256 RSA JWT integration & review hardening (`a074b62`, `073af71`)**:
  - Added `IntegrationIamPlatformAuthorizationIT` and wired `iam/V2__platform_authorization.sql` into `scripts/verify_rabbit_mysql_docker.py`.
  - Hardened `IamJwtProperties` to require `https://` for `jwk-set-uri` (rejecting plaintext `http://`, userInfo, fragments, placeholders) and bounded `jwk-timeout` (`100ms..10s`); configured `NimbusJwtDecoder` with bounded `RestTemplate` timeouts and custom `claimSetConverter()` preventing synthetic future `iat` on RFC 7519 JWTs without `iat`; hardened `JwtPlatformAuthorizer` to validate raw claims directly without `ClaimAccessor` coercion or unchecked `IllegalArgumentException`.

## Migration, Endpoint, and Allow/Deny Contract

- **Migration**: `spec/alop-v7.0/03-database/flyway/iam/V2__platform_authorization.sql` (applied after `iam/V1__init.sql`).
- **Endpoint**: `POST /internal/iam/v1/platform/authorize` (`server.ssl.client-auth: need`).
- **Verified Allow/Deny Cases**:
  - Active `platform_user` + active `platform_user_role` + active `platform_role` + `platform_role_permission` + active `platform_permission` + valid tenant-free RS256 JWT (with or without `iat`) -> `200 OK { userId, permissionCode }`.
  - Missing/malformed/non-ASCII Bearer header, invalid signature, non-RS256 `alg`, wrong `iss`/`aud`, expired `exp`, future `nbf`/`iat`, or invalid/non-string `sub`/`aud`/`nbf` -> `401 TENANT_CONTEXT_REQUIRED` (mapped by Tenant client to `403 TENANT_ACCESS_DENIED`).
  - Disabled `platform_user`, disabled/revoked `platform_user_role`, disabled `platform_role`, disabled `platform_permission`, unknown permission, or user holding only `tenant_user_membership` + `TENANT_ADMIN` `user_role` -> `403 TENANT_ACCESS_DENIED` (takes effect immediately with zero positive caching).
  - Null/blank/oversized `permissionCode` or unreadable JSON -> `400 TENANT_INVALID_REQUEST`.
  - JDBC/SQL or unexpected runtime outage -> `503 IAM_UNAVAILABLE` (mapped by Tenant client to `503 TENANT_CREATE_NOT_READY`).

## Verification Evidence

All commands executed fresh against commit `073af71` (zero failures, zero errors, zero skipped):

| Suite / Gate | Command | Result |
| --- | --- | --- |
| Framework (`common`, `inbox`, `mq`, `outbox`) | `mvn -f backend/pom.xml -pl alop-iam/alop-iam-server,alop-tenant/alop-tenant-server -am test -B` | **65 / 65 PASS** (`4 + 13 + 41 + 7`) |
| IAM `alop-iam-server` | (same reactor) | **112 / 112 PASS** (`JwtPlatformAuthorizerTest` 18, `IamPlatformAuthorizationConfigurationTest` 17, `JdbcPlatformAuthorizationAuthorityTest` 2, `PlatformAuthorizationControllerTest` 14, provisioning tests 61) |
| Tenant `alop-tenant-server` | (same reactor) | **105 / 105 PASS** |
| Real MySQL 8.4 + RabbitMQ 3.13 + RS256 JWT Docker IT | `python scripts/verify_rabbit_mysql_docker.py` | **32 / 32 PASS** (`IntegrationIamPlatformAuthorizationIT` 5, `IntegrationIamTenantProvisioningIT` 7, `IntegrationTenantCreateIT` 14, `IntegrationTenantProvisioningIT` 6); zero leftover containers |
| Event contracts & static checks | `python scripts/validate_project.py`, `python -m unittest scripts/test_tenant_provisioning_events.py`, `python -m py_compile scripts/verify_rabbit_mysql_docker.py`, YAML/CSV parse, `git diff --check` | **PASS** |

## Frozen Files Verified Unchanged

- `spec/alop-v7.0/03-database/flyway/iam/V1__init.sql`
- `spec/alop-v7.0/03-database/flyway/tenant/V1__init.sql`
- `spec/alop-v7.0/03-database/flyway/integration/V1__init.sql`
- `spec/alop-v7.0/04-openapi/iam.yaml`
- `spec/alop-v7.0/04-openapi/tenant.yaml`

## Remaining Boundaries

- This slice closes IAM's independent platform RBAC authorization boundary (`POST /internal/iam/v1/platform/authorize`) and verifies it live with Tenant v2's `202 CREATING` provisioning flow (`TASK-004`).
- Still outside this slice: Gateway/IAM tenant membership verification endpoint (`/internal/iam/v1/membership/verify`), tenant Organization/ManagementTeam/DataScope/Resource ACL (`TASK-003` remainder), platform role management UI, and overall production readiness.
