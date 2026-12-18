# Workstream B: IAM Login, RS256 Issuance, DB Encrypted Keys, JWKS & Redis Session Revocation Implementation Plan

**Goal:** Deliver the M0 login milestone: DB-stored AES-256-GCM encrypted RSA signing keys (`iam/V4`, zero `FOR UPDATE` optimistic CAS rotation), `GET /.well-known/jwks.json`, Redis fail-closed session/revocation store integrated with `POST /api/admin/v1/auth/{login,logout}`, `GET /api/admin/v1/auth/me`, and `POST /internal/iam/v1/membership/verify`, plus `alop-tenant`'s `POST /internal/tenant/v1/directory/batch-query` mTLS endpoint for zero-cross-DB tenant metadata resolution.

**Spec:** `docs/superpowers/specs/2026-12-18-workstream-b-iam-auth-jwks-design.md`

## Global Constraints
- **Zero `SELECT ... FOR UPDATE` / `LOCK IN SHARE MODE`** in any newly added/modified production code or SQL.
- **Frozen V1 & Baseline Preservation**: Never modify `iam/V1__init.sql`, `tenant/V1__init.sql`, `integration/V1__init.sql`, `iam.yaml`, `tenant.yaml`, `permissions.yaml`, or pre-existing dirty/untracked baseline files.
- **Zero hardcoded secrets/keys/certs** in repository.

## Tasks

### Task 1: IAM V4 DDL & Tenant Internal Directory Batch-Query Contract
- Create `spec/alop-v7.0/03-database/flyway/iam/V4__iam_signing_key.sql` (`iam_signing_key` table with `kid`, `algorithm`, `public_key_pem`, `private_key_ciphertext`, `status`, `created_at`, `activated_at`, `retired_at`, `version`, `KEY idx_signing_key_status`).
- Extend `spec/alop-v7.0/04-openapi/tenant-internal.yaml` with `POST /internal/tenant/v1/directory/batch-query` (`batchQueryTenantDirectoryForIam`, `iamMtls`), and update `API-CATALOG.yaml` & `TRACEABILITY-MATRIX.csv` (`IAM-AUTH-JWKS-001`).
- Commit `docs: add iam V4 signing key DDL and tenant directory batch-query contract`.

### Task 2: Tenant Internal Directory Batch-Query Endpoint (`alop-tenant-api` + `alop-tenant-server`)
- Add `TenantDirectoryBatchQueryRequest`, `TenantDirectoryItem`, `TenantDirectoryBatchQueryResponse` in `alop-tenant-api`.
- Implement lock-free `TenantDirectoryRepository` / `JdbcTenantDirectoryRepository` (`SELECT id, tenant_code, tenant_name, status FROM tenant WHERE id IN (...)`) and `TenantDirectoryInternalController` (`POST /internal/tenant/v1/directory/batch-query`) with unit tests.
- Commit `feat: expose tenant internal mTLS directory batch-query endpoint`.

### Task 3: IAM DB-Encrypted RSA Signing Key Management & JWKS (`alop-iam-server`)
- Implement `AesGcmPrivateKeyCipher` (32-byte Base64 master key, 12B random IV, AES-256-GCM with `kid:alg` AAD), `IamSigningKeyRecord`, `IamSigningKeyRepository` / `JdbcIamSigningKeyRepository` (zero `FOR UPDATE`, optimistic CAS `WHERE kid = ? AND status = ? AND version = ?`), `IamSigningKeyService` (key generation, rotation, retirement, active RS256 signer, JWKS public-key export), and `JwksController` (`GET /.well-known/jwks.json`).
- Add unit tests covering encryption/tampering, optimistic CAS rotation, and JWKS public-only JSON output.
- Commit `feat: implement DB-encrypted RSA signing keys and JWKS endpoint`.

### Task 4: Redis Session Store, Tenant Directory mTLS Client & Frozen V1 Auth Endpoints (`alop-iam-server`)
- Add `spring-boot-starter-data-redis` to `backend/alop-iam/alop-iam-server/pom.xml`.
- Implement `AuthSession` & `AuthSessionStore` / `RedisAuthSessionStore` (fail-closed `503 IAM_UNAVAILABLE` on Redis failure, `alop:iam:session:{jti}` with TTL, idempotent delete on logout).
- Integrate optional/configurable `AuthSessionStore` check into `MembershipVerificationService` (when JWT has `jti`, verify active Redis session matching `(userId, tenantId, membershipId)`).
- Implement `TenantDirectoryClient` (HTTPS/mTLS, `Redirect.NEVER`, 500ms timeout, 16KB cap, fail-closed `503`).
- Implement `AuthRepository` / `JdbcAuthRepository`, `JwtTokenIssuer` (RS256 via `IamSigningKeyService`), `AuthService` (BCrypt constant-time password check with dummy hash anti-enumeration, tenant selection, Redis session write/delete, `/auth/me` real-time permissions & memberships), `AuthV1Controller` (`POST /api/admin/v1/auth/login`, `POST /api/admin/v1/auth/logout`, `GET /api/admin/v1/auth/me`), and `IamAuthConfiguration`.
- Add unit tests for all auth flows, session revocation, Redis failure, and Tenant directory client.
- Commit `feat: implement IAM login, logout, me, and Redis session revocation`.

### Task 5: Docker MySQL 8.4 + Redis 7 + RabbitMQ 3.13 Integration Test & Handoff
- Extend `scripts/verify_rabbit_mysql_docker.py` to launch disposable `redis:7-alpine`, migrate `iam/V4__iam_signing_key.sql`, pass `alop.redis.host`/`alop.redis.port`, and run `IntegrationIamAuthAndJwksIT`.
- Write `IntegrationIamAuthAndJwksIT` verifying end-to-end: DB encrypted key creation -> `/.well-known/jwks.json` -> `login` -> `/auth/me` -> `/internal/iam/v1/membership/verify` -> `logout` -> immediate `401` on `/auth/me` & `/membership/verify` -> key rotation (`ACTIVE -> VERIFY_ONLY -> RETIRED`) -> Redis outage fail-closed `503`.
- Update `backend/alop-iam/alop-iam-server/README.md`, create `docs/development/implementation/WORKSTREAM-B-IAM-AUTH-JWKS.md`, append `docs/project-management/PROGRESS.md`, and run all fresh final verification gates.
