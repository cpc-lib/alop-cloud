# ADR-PROPOSAL-002: Internal JWT / IAM / Gateway Live Membership Verification Bridge

- **Status:** ACCEPTED for the internal bridge contract; public login/token lifecycle remains out of scope.
- **Endpoint:** `POST /internal/iam/v1/membership/verify`
- **Transport:** mTLS; client identity is `alop-gateway`; raw user token remains in `Authorization` header.
- **Request:** `Authorization` + `X-Selected-Tenant-Id`; no JSON body.
- **Response:** `userId`, `tenantId`, `membershipId`.
- **Admission:** IAM independently verifies RS256 JWT and live `ACTIVE` user/membership state against `platform_user` and `tenant_user_membership`.
- **Failure:** `401 TENANT_CONTEXT_REQUIRED`, `403 TENANT_ACCESS_DENIED`, transport/DB failure -> `5xx` (Gateway maps to `503` fail-closed with zero retries and no positive cache).

## Scope Boundaries

- Public `spec/alop-v7.0/04-openapi/iam.yaml` and frozen V1 DDL (`iam/V1__init.sql`, `tenant/V1__init.sql`) remain unchanged.
- Gateway sanitizes forged client headers (`X-User-Id`, `X-Membership-Id`, `X-Alop-*`), keeps verified `TenantContext` strictly in `ServerWebExchange` attributes, and enforces bounded concurrency (`128`) and response timeout (`500ms`) with no retries.
- **Explicit limitation:** Tenant lifecycle status (`CREATING`/`ACTIVE`/`SUSPENDED`/`TERMINATED`) belongs to `TASK-002` (`alop-tenant`); IAM does not cross-read Tenant tables in this bridge, and completing this bridge slice does not complete all of `TASK-001`.
