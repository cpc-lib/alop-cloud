# OpenAPI 端点覆盖审计与缺口清单（V7.0）

> 对照 `spec/alop-v7.0/04-openapi/*.yaml` 与 `backend/*-server/src/main/java/**/interfaces/**/*Controller.java` 自动扫描核查（禁止估算或虚报）。

## 总览

- **OpenAPI 契约总文件数**：21 份（**21/21 份全部达 100% 端点对齐**）
- **OpenAPI 契约定义总端点数**：156
- **按 METHOD + 规范化路径精确匹配已覆盖数**：156 / 156（**100%**）
- **当前控制器总端点数**：206（156 项契约端点 + 50 项扩展/简化路径/基础设施扩展端点，见下文列表）

## 分契约覆盖矩阵

| OpenAPI 契约 | 已匹配 | 契约总数 | 覆盖率 | 未匹配缺口 |
|---|---:|---:|---:|---:|
| `agreement-extensions.yaml` | 7 | 7 | 100% | 0 |
| `agreement.yaml` | 5 | 5 | 100% | 0 |
| `ap.yaml` | 5 | 5 | 100% | 0 |
| `app-portal.yaml` | 24 | 24 | 100% | 0 |
| `asset.yaml` | 5 | 5 | 100% | 0 |
| `billing.yaml` | 4 | 4 | 100% | 0 |
| `crm.yaml` | 6 | 6 | 100% | 0 |
| `finance-extensions.yaml` | 8 | 8 | 100% | 0 |
| `finance.yaml` | 10 | 10 | 100% | 0 |
| `iam-internal.yaml` | 2 | 2 | 100% | 0 |
| `iam.yaml` | 16 | 16 | 100% | 0 |
| `invoice.yaml` | 6 | 6 | 100% | 0 |
| `notification.yaml` | 13 | 13 | 100% | 0 |
| `owner-settlement.yaml` | 5 | 5 | 100% | 0 |
| `payment.yaml` | 13 | 13 | 100% | 0 |
| `reservation.yaml` | 8 | 8 | 100% | 0 |
| `tax.yaml` | 4 | 4 | 100% | 0 |
| `tenant-internal.yaml` | 2 | 2 | 100% | 0 |
| `tenant-v2.yaml` | 1 | 1 | 100% | 0 |
| `tenant.yaml` | 4 | 4 | 100% | 0 |
| `utility-parking.yaml` | 8 | 8 | 100% | 0 |

## 各域尚未对齐/缺失契约端点清单

- 无（21 份 OpenAPI 契约共 156 个端点已 100% 对齐，剩余缺口为 0）。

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
