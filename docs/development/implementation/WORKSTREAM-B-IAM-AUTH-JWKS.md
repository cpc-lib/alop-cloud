# Workstream B: IAM Login, DB-Encrypted RS256 Keys, JWKS & Redis Session Revocation Report

> **Scope Statement:** This report covers **Workstream B (M0 Login Milestone)** in the A → B → C → D roadmap: DB-stored AES-256-GCM encrypted RSA signing keys (`iam/V4`), `GET /.well-known/jwks.json`, Redis fail-closed session/revocation store, frozen V1 `/api/admin/v1/auth/{login,logout,me}` endpoints, and `alop-tenant`'s internal mTLS directory batch-query endpoint. It does **not** claim full IAM/RBAC/Organization completion (Workstream C) or ALOP Cloud V7.0 production readiness.

## Summary of Delivered Commits

1. **Design & Plan (`c41ac6a`)**: Approved `docs/superpowers/specs/2026-12-18-workstream-b-iam-auth-jwks-design.md` and `docs/superpowers/plans/2026-12-18-workstream-b-iam-auth-jwks.md`.
2. **Task 1 — IAM V4 DDL & Tenant Directory Contract (`69463ff`)**: Added `spec/alop-v7.0/03-database/flyway/iam/V4__iam_signing_key.sql`, extended `spec/alop-v7.0/04-openapi/tenant-internal.yaml` with `POST /internal/tenant/v1/directory/batch-query`, and registered `batchQueryTenantDirectoryForIam` / `IAM-AUTH-JWKS-001`.
3. **Task 2 — Tenant Internal Directory Batch-Query (`63fc420`)**: Added `alop-tenant-api` DTOs, lock-free `JdbcTenantDirectoryRepository`, and `TenantDirectoryInternalController` (`alop-tenant-server` 138/138 PASS).
4. **Task 3 — DB-Encrypted RSA Signing Keys & JWKS (`c8f5f82`)**: Implemented `AesGcmPrivateKeyCipher` (256-bit external master key, 12B random IV, `kid:alg` AAD), lock-free optimistic-CAS `JdbcIamSigningKeyRepository`, `IamSigningKeyService` (`ACTIVE -> VERIFY_ONLY -> RETIRED`), and `JwksController` (`GET /.well-known/jwks.json`, public-only RFC 7517).
5. **Task 4 — Redis Sessions, Tenant Directory Client & V1 Auth Endpoints (`22d0017`)**: Added `spring-boot-starter-data-redis`, `RedisAuthSessionStore` (fail-closed `AuthSessionUnavailableException`), `HttpTenantDirectoryClient`, `JdbcAuthRepository`, `JwtTokenIssuer`, `AuthService` (BCrypt constant-time check + anti-enumeration), `AuthV1Controller` (`/login`, `/logout`, `/me`), and Redis session verification inside `JwtMembershipAuthenticator` (`alop-iam-server` 143/143 PASS).
6. **Task 5 — Real MySQL 8.4 + Redis 7 + RabbitMQ 3.13 Docker IT**: Extended `scripts/verify_rabbit_mysql_docker.py` with disposable `redis:7-alpine` and `iam/V4`, and verified `IntegrationIamAuthAndJwksIT` end-to-end (**42/42 PASS**, zero leftover containers).

## Frozen Files Verified Unchanged

- `spec/alop-v7.0/03-database/flyway/iam/V1__init.sql`
- `spec/alop-v7.0/03-database/flyway/tenant/V1__init.sql`
- `spec/alop-v7.0/03-database/flyway/integration/V1__init.sql`
- `spec/alop-v7.0/04-openapi/iam.yaml`
- `spec/alop-v7.0/04-openapi/tenant.yaml`
- `spec/alop-v7.0/10-registries/permissions.yaml`
