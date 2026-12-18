# OpenAPI 端点覆盖审计与缺口清单（V7.0）

> 对照 `spec/alop-v7.0/04-openapi/*.yaml` 与 `backend/*-server/src/main/java/**/interfaces/**/*Controller.java` 自动扫描核查（禁止估算或虚报）。

## 总览

- **OpenAPI 契约总文件数**：21 份
- **OpenAPI 契约定义总端点数**：156
- **按 METHOD + 规范化路径精确匹配已覆盖数**：40 / 156（25%）
- **当前控制器总端点数**：90（其中 50 个为扩展/简化路径/新增域端点，见下文列表）

## 分契约覆盖矩阵

| OpenAPI 契约 | 已匹配 | 契约总数 | 覆盖率 | 未匹配缺口 |
|---|---:|---:|---:|---:|
| `agreement-extensions.yaml` | 0 | 7 | 0% | 7 |
| `agreement.yaml` | 5 | 5 | 100% | 0 |
| `ap.yaml` | 0 | 5 | 0% | 5 |
| `app-portal.yaml` | 0 | 24 | 0% | 24 |
| `asset.yaml` | 4 | 5 | 80% | 1 |
| `billing.yaml` | 1 | 4 | 25% | 3 |
| `crm.yaml` | 2 | 6 | 33% | 4 |
| `finance-extensions.yaml` | 0 | 8 | 0% | 8 |
| `finance.yaml` | 1 | 10 | 10% | 9 |
| `iam-internal.yaml` | 2 | 2 | 100% | 0 |
| `iam.yaml` | 14 | 16 | 87% | 2 |
| `invoice.yaml` | 2 | 6 | 33% | 4 |
| `notification.yaml` | 0 | 13 | 0% | 13 |
| `owner-settlement.yaml` | 1 | 5 | 20% | 4 |
| `payment.yaml` | 0 | 13 | 0% | 13 |
| `reservation.yaml` | 2 | 8 | 25% | 6 |
| `tax.yaml` | 0 | 4 | 0% | 4 |
| `tenant-internal.yaml` | 2 | 2 | 100% | 0 |
| `tenant-v2.yaml` | 1 | 1 | 100% | 0 |
| `tenant.yaml` | 3 | 4 | 75% | 1 |
| `utility-parking.yaml` | 0 | 8 | 0% | 8 |

## 各域尚未对齐/缺失契约端点清单

### `agreement-extensions.yaml` 缺失端点（7/7）
- `GET /api/admin/v1/agreements/{agreementId}/parties`
- `POST /api/admin/v1/agreements/{agreementId}/parties`
- `GET /api/admin/v1/agreements/{agreementId}/party-changes`
- `DELETE /api/admin/v1/agreements/{agreementId}/parties/{partyId}`
- `GET /api/admin/v1/resource-transfers`
- `POST /api/admin/v1/resource-transfers`
- `POST /api/admin/v1/resource-transfers/{transferId}/submit`
### `ap.yaml` 缺失端点（5/5）
- `GET /api/admin/v1/suppliers`
- `POST /api/admin/v1/suppliers`
- `GET /api/admin/v1/payables`
- `POST /api/admin/v1/payment-requests`
- `POST /api/admin/v1/ap/payment-requests/{id}/execute`
### `app-portal.yaml` 缺失端点（24/24）
- `POST /api/app/v1/auth/login`
- `GET /api/app/v1/me`
- `PUT /api/app/v1/me/profile`
- `GET /api/app/v1/resources`
- `GET /api/app/v1/resources/{resourceId}`
- `POST /api/app/v1/viewings`
- `GET /api/app/v1/viewings/me`
- `GET /api/app/v1/quotations/{quotationId}`
- `POST /api/app/v1/reservations`
- `GET /api/app/v1/reservations/me`
- `POST /api/app/v1/reservations/{reservationId}/cancel`
- `GET /api/app/v1/agreements/me`
- `GET /api/app/v1/agreements/{agreementId}`
- `POST /api/app/v1/agreements/{agreementId}/sign`
- `GET /api/app/v1/handovers/{handoverId}`
- `GET /api/app/v1/bills/me`
- `GET /api/app/v1/bills/{billId}`
- `POST /api/app/v1/invoices/applications`
- `GET /api/app/v1/invoices/me`
- `GET /api/app/v1/notifications/me`
- `POST /api/app/v1/notifications/{notificationId}/read`
- `POST /api/app/v1/work-orders`
- `GET /api/app/v1/work-orders/me`
- `GET /api/app/v1/work-orders/{workOrderId}`
### `asset.yaml` 缺失端点（1/5）
- `GET /api/admin/v1/parking-spaces/{resourceId}/availability`
### `billing.yaml` 缺失端点（3/4）
- `POST /internal/v1/agreements/{agreementId}/billing-rules/materialize`
- `POST /api/admin/v1/billing/utility/preview`
- `POST /api/admin/v1/billing/property-management-fee/preview`
### `crm.yaml` 缺失端点（4/6）
- `POST /api/admin/v1/opportunities`
- `POST /api/admin/v1/quotations`
- `POST /api/admin/v1/quotations/{quotationId}/versions/{versionNo}/send`
- `POST /api/admin/v1/quotations/{quotationId}/versions/{versionNo}/accept`
### `finance-extensions.yaml` 缺失端点（8/8）
- `GET /api/admin/v1/security-deposits/{agreementId}`
- `POST /api/admin/v1/security-deposits/{agreementId}/settle`
- `GET /api/admin/v1/finance/unidentified-collections`
- `POST /api/admin/v1/finance/unidentified-collections/{id}/claim`
- `POST /api/admin/v1/finance/unidentified-collections/{id}/refund`
- `POST /api/admin/v1/finance/unidentified-collections/{id}/reopen`
- `POST /api/admin/v1/finance/security-deposits/{id}/deduct`
- `POST /api/admin/v1/finance/security-deposits/{id}/refund`
### `finance.yaml` 缺失端点（9/10）
- `GET /api/admin/v1/receivables`
- `POST /api/admin/v1/allocations/{allocationId}/reverse`
- `POST /internal/v1/payment-targets/quote`
- `POST /internal/v1/refund-reservations/reserve`
- `POST /internal/v1/refund-reservations/{reservationNo}/confirm`
- `POST /internal/v1/refund-reservations/{reservationNo}/release`
- `GET /internal/v1/allocations/{allocationId}/invoice-eligibility`
- `POST /internal/v1/invoice-quota/reserve`
- `POST /api/admin/v1/reconciliation/batches`
### `iam.yaml` 缺失端点（2/16）
- `PUT /api/admin/v1/auth/me/profile`
- `POST /api/platform/v1/support-sessions`
### `invoice.yaml` 缺失端点（4/6）
- `POST /api/admin/v1/invoice-applications/{applicationId}/submit`
- `POST /api/admin/v1/invoices/{invoiceId}/email-deliveries`
- `GET /api/admin/v1/invoices/{invoiceId}/email-deliveries`
- `GET /internal/v1/invoice-delivery-instructions/{instructionId}`
### `notification.yaml` 缺失端点（13/13）
- `GET /api/admin/v1/notification-rules`
- `POST /api/admin/v1/notification-rules`
- `POST /api/admin/v1/notification-templates`
- `POST /api/admin/v1/notification-templates/{templateCode}/preview`
- `GET /api/admin/v1/notification-provider-configs`
- `POST /api/admin/v1/notification-provider-configs`
- `GET /api/admin/v1/notification-deliveries`
- `POST /api/admin/v1/notification-deliveries/{deliveryId}/retry`
- `GET /api/admin/v1/notification-preferences/{subjectType}/{subjectId}`
- `PUT /api/admin/v1/notification-preferences/{subjectType}/{subjectId}`
- `POST /internal/v1/notifications`
- `POST /callbacks/notification/sms/{providerCode}`
- `POST /callbacks/notification/email/{providerCode}`
### `owner-settlement.yaml` 缺失端点（4/5）
- `GET /api/admin/v1/property-owners`
- `POST /api/admin/v1/property-owners`
- `GET /api/admin/v1/owner-settlements`
- `POST /api/admin/v1/owner-settlements`
### `payment.yaml` 缺失端点（13/13）
- `POST /api/app/v1/payments`
- `GET /api/app/v1/payments/{paymentNo}`
- `POST /api/app/v1/payments/{paymentNo}/attempts`
- `POST /api/admin/v1/payments/{paymentNo}/provider-query`
- `POST /api/admin/v1/payments/{paymentNo}/close`
- `GET /api/admin/v1/payments/{paymentNo}/transactions`
- `POST /api/admin/v1/payments/{paymentNo}/refunds`
- `GET /api/admin/v1/refunds/{refundNo}`
- `POST /api/admin/v1/refunds/{refundNo}/provider-query`
- `POST /api/callback/v1/payments/{channel}`
- `POST /api/callback/v1/refunds/{channel}`
- `GET /api/admin/v1/payment-merchants`
- `POST /api/admin/v1/payment-merchants`
### `reservation.yaml` 缺失端点（6/8）
- `GET /api/admin/v1/reservations`
- `GET /api/admin/v1/reservations/{reservationId}`
- `POST /api/admin/v1/reservations/{reservationId}/confirm`
- `POST /api/admin/v1/reservations/{reservationId}/release`
- `POST /internal/v1/reservations/{reservationId}/commit`
- `POST /internal/v1/reservations/{reservationId}/expire`
### `tax.yaml` 缺失端点（4/4）
- `GET /api/admin/v1/tax/rules`
- `POST /api/admin/v1/tax/rules`
- `POST /api/admin/v1/tax/rules/{id}/publish`
- `POST /internal/v1/tax/calculate`
### `tenant.yaml` 缺失端点（1/4）
- `POST /api/platform/v1/tenants`
### `utility-parking.yaml` 缺失端点（8/8）
- `POST /api/admin/v1/utility-meters`
- `POST /api/admin/v1/utility-meters/{meterId}/bindings`
- `POST /api/admin/v1/utility-meters/{meterId}/readings`
- `POST /api/admin/v1/utility-readings/{readingId}/verify`
- `POST /api/admin/v1/utility-readings/{readingId}/correct`
- `POST /api/admin/v1/utility-tariffs`
- `PUT /api/admin/v1/resources/{resourceId}/parking-profile`
- `POST /api/admin/v1/agreements/{agreementId}/parking-vehicle-bindings`

## 控制器已实现但与 OpenAPI 路径名存在差异或属扩展域的端点

- `GET /.well-known/jwks.json` (`JwksController.java`)
- `GET /api/admin/v1/customers/{customerId}` (`CrmV1Controller.java`)
- `GET /api/admin/v1/files/bindings` (`FileV1Controller.java`)
- `GET /api/admin/v1/infra/configs` (`InfraV1Controller.java`)
- `GET /api/admin/v1/infra/dicts/{dictType}` (`InfraV1Controller.java`)
- `GET /api/admin/v1/infra/health` (`InfraV1Controller.java`)
- `GET /api/admin/v1/infra/metadata` (`InfraV1Controller.java`)
- `GET /api/admin/v1/integration/audits` (`IntegrationV1Controller.java`)
- `GET /api/admin/v1/integration/tasks` (`IntegrationV1Controller.java`)
- `GET /api/admin/v1/organizations` (`OrganizationV1Controller.java`)
- `GET /api/admin/v1/payments/{paymentNo}` (`PaymentV1Controller.java`)
- `GET /api/admin/v1/search` (`SearchV1Controller.java`)
- `GET /api/admin/v1/tax/rules/effective-rate` (`TaxV1Controller.java`)
- `GET /api/admin/v1/workflow/instances` (`WorkflowV1Controller.java`)
- `GET /api/admin/v1/workflow/tasks/pending` (`WorkflowV1Controller.java`)
- `POST /api/admin/v1/ap/payables/{payableId}/payout` (`ApV1Controller.java`)
- `POST /api/admin/v1/assets/{assetId}/spaces` (`AssetV1Controller.java`)
- `POST /api/admin/v1/auth/switch-tenant` (`AuthV1Controller.java`)
- `POST /api/admin/v1/bills/{billId}/issue` (`BillingV1Controller.java`)
- `POST /api/admin/v1/bills` (`BillingV1Controller.java`)
- `POST /api/admin/v1/conflict-groups` (`AssetV1Controller.java`)
- `POST /api/admin/v1/customers/{customerId}/transfer-owner` (`CrmV1Controller.java`)
- `POST /api/admin/v1/customers` (`CrmV1Controller.java`)
- `POST /api/admin/v1/data-scope/evaluate` (`OrganizationV1Controller.java`)
- `POST /api/admin/v1/files/initiate` (`FileV1Controller.java`)
- `POST /api/admin/v1/files/{fileId}/bind` (`FileV1Controller.java`)
- `POST /api/admin/v1/files/{fileId}/complete` (`FileV1Controller.java`)
- `POST /api/admin/v1/finance/allocations` (`FinanceV1Controller.java`)
- `POST /api/admin/v1/infra/dicts` (`InfraV1Controller.java`)
- `POST /api/admin/v1/infra/secrets/{secretKey}/rotate` (`InfraV1Controller.java`)
- `POST /api/admin/v1/infra/secrets` (`InfraV1Controller.java`)
- `POST /api/admin/v1/integration/exports` (`IntegrationV1Controller.java`)
- `POST /api/admin/v1/integration/imports` (`IntegrationV1Controller.java`)
- `POST /api/admin/v1/integration/tasks/{taskId}/cancel` (`IntegrationV1Controller.java`)
- `POST /api/admin/v1/integration/tasks/{taskId}/manual-required` (`IntegrationV1Controller.java`)
- `POST /api/admin/v1/integration/tasks/{taskId}/resolve` (`IntegrationV1Controller.java`)
- `POST /api/admin/v1/integration/tasks/{taskId}/retry` (`IntegrationV1Controller.java`)
- `POST /api/admin/v1/invoices/applications` (`InvoiceV1Controller.java`)
- `POST /api/admin/v1/management-teams` (`OrganizationV1Controller.java`)
- `POST /api/admin/v1/notifications/enqueue` (`NotificationV1Controller.java`)
- `POST /api/admin/v1/organizations` (`OrganizationV1Controller.java`)
- `POST /api/admin/v1/payments/callback` (`PaymentV1Controller.java`)
- `POST /api/admin/v1/payments` (`PaymentV1Controller.java`)
- `POST /api/admin/v1/renovations` (`AssetV1Controller.java`)
- `POST /api/admin/v1/resource-acls` (`OrganizationV1Controller.java`)
- `POST /api/admin/v1/work-orders/{workOrderId}/complete` (`OperationsV1Controller.java`)
- `POST /api/admin/v1/work-orders` (`OperationsV1Controller.java`)
- `POST /api/admin/v1/workflow/instances` (`WorkflowV1Controller.java`)
- `POST /api/admin/v1/workflow/tasks/{taskId}/complete` (`WorkflowV1Controller.java`)
- `PUT /api/admin/v1/infra/configs/{configKey}` (`InfraV1Controller.java`)
