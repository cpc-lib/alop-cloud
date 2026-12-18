# alop-iam

## Authoritative Business Source

- `spec/alop-v7.0/00-master/MASTER-SPEC-V7.0.md`
- `spec/alop-v7.0/02-domain/iam-organization`
- `spec/alop-v7.0/07-security`
- `spec/alop-v7.0/11-codegen/IDEMPOTENCY-MATRIX.yaml`
- `spec/alop-v7.0/11-codegen/TRANSACTION-LOCK-MATRIX.yaml`
- `spec/alop-v7.0/11-codegen/state-machines.yaml`
- corresponding `tasks/TASK-xxx.md`
- corresponding `14-task-bundles/TASK-xxx/CONTEXT.md`

## Implementation Rule

`MODULE-SPEC.md` is only an index. Business rules live in the central V7.0 SPEC.
Do not copy the full SPEC into the service.

Cross-service collaboration must use explicit API/event contracts; never write another service's database directly.

IAM is the sole writer of `platform_role`, `platform_permission`, `platform_role_permission`, and `platform_user_role`. Callers verifying platform permissions must invoke the internal mTLS endpoint `POST /internal/iam/v1/platform/authorize` rather than querying IAM tables directly.
