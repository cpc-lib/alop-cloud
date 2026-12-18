# alop-iam-server

ALOP Cloud V7.0 IAM server module providing internal mTLS verification endpoints for live tenant membership admission (**TASK-001**, ADR-002) and platform RBAC authorization (**TASK-003**), plus Tenant v2 provisioning consumption (**TASK-004**).

## Internal Security Endpoints

1. **`POST /internal/iam/v1/membership/verify`** (`MembershipVerificationController`, ADR-002):
   - Accepts only `Authorization: Bearer <token>` and `X-Selected-Tenant-Id: <positive int64>` headers (no JSON body).
   - `JwtMembershipAuthenticator` independently revalidates the RS256 access token (`alg`, `iss`, `aud`, `exp`/`nbf`/`iat`, positive `sub`, `tenantId`, `membershipId`) and enforces `tokenTenantId == X-Selected-Tenant-Id`.
   - `JdbcMembershipAuthority` queries IAM-owned `platform_user` and `tenant_user_membership` live (`status = 'ACTIVE'`) with zero positive caching and zero cross-database reads into `alop-tenant`.
   - Returns `200 { userId, tenantId, membershipId }`, `401 TENANT_CONTEXT_REQUIRED`, `403 TENANT_ACCESS_DENIED`, or `503 IAM_UNAVAILABLE` without echoing tokens or SQL details.
2. **`POST /internal/iam/v1/platform/authorize`** (`PlatformAuthorizationController`, TASK-003):
   - Independently revalidates tenant-free RS256 platform tokens and verifies live 5-table `ACTIVE` platform RBAC (`platform_user` -> `platform_user_role` -> `platform_role` -> `platform_role_permission` -> `platform_permission`).
3. **Shared `IamJwtConfiguration`**:
   - Enforces fail-fast HTTPS JWKS configuration (`alop.security.jwt.{jwk-set-uri,issuer,audience,jwk-timeout}`), `HttpClient.Redirect.NEVER`, a `256KB` JWKS response body cap, and non-synthetic `iat` claim conversion across both internal endpoints via a single shared `JwtDecoder` bean.

## Server mTLS Configuration & Deployment Boundary

`src/main/resources/application.yml` enforces:

```yaml
server:
  ssl:
    client-auth: need
    bundle: ${ALOP_IAM_SERVER_SSL_BUNDLE:iam-server}
```

Deployments must provide the `spring.ssl.bundle.*` keystore and truststore externally (zero certificates or secrets are committed).

> **Important Deployment Boundary (Per-Endpoint Client Identity):**
> Both `/internal/iam/v1/membership/verify` (`gatewayMtls`, expected caller `alop-gateway`) and `/internal/iam/v1/platform/authorize` (`platformServiceMtls`, e.g., `alop-tenant`) are currently served on port `48101` behind one `server.ssl.bundle`. Before sharing a single truststore across multiple internal callers in production, deployments must enforce per-path client certificate principal/SAN authorization (e.g., via Spring Security X.509 authorization rules or service-mesh SPIFFE/mTLS policy) so callers cannot cross-invoke the other internal endpoint.

## Remaining Boundaries (Not Complete)

- Login, refresh, logout, JWKS publishing, and key rotation;
- Organization tree, ManagementTeam, DataScope, ResourceACL, and public role-management APIs;
- Tenant lifecycle checks (`TASK-002`);
- Production certificate lifecycle, observability metrics/tracing, and full production deployment readiness.
