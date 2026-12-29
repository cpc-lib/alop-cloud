# ALOP Cloud 真实进度台账（PROGRESS）

> 更新时间：2026-12-29  
> 当前主干：`main`（冻结基线 `spec/alop-v7.0/` 零改动，`git diff --exit-code -- spec/alop-v7.0/` 退出码 `0`）

---

## 0.0 Saga 持久化与对账改造（✅ 已全部完成：内核 + 批次 1–5 全部 21 服务 + 对账报表与告警指标，2026-12-29）

> **目标**：把 21 个模块中的 24 个内存态 Saga 编排器改为「每步落库、崩溃可续传」的持久化执行，并补齐到期自动重驱动对账与业务级对账报表。
>
> **依据**：
> - [architecture-baseline.md](../../spec/alop-v7.0/01-architecture/architecture-baseline.md) 一致性分类：`Agreement Sign`、`Tenant Provisioning`、`Tenant Migration`、`Invoice Quota` 四项被规范明确归为 **Saga Business Consistency**。
> - [ADR-013-refund-finance-reservation.md](../../spec/alop-v7.0/01-architecture/adr/ADR-013-refund-finance-reservation.md)：退款预留 `SUCCESS→Confirm`、`FAILED/CANCELLED→Release`、`UNKNOWN→保持占用`，且 Reserve/Confirm/Release 均需幂等。
> - 冻结基线 `spec/alop-v7.0/` 全程零改动（无通用 Saga 表定义，故新增表属框架扩展，与既有 `mq_outbox` / `mq_inbox` 同性质）。

### 0.0.1 已完成：通用 Saga 内核

新增模块 **`backend/alop-framework/alop-spring-boot-starter-saga`**（已注册进 `alop-framework/pom.xml`）：

| 组件 | 职责 |
| --- | --- |
| [`SagaStore`](../../backend/alop-framework/alop-spring-boot-starter-saga/src/main/java/cc/ivera/alop/framework/saga/SagaStore.java) / [`JdbcSagaStore`](../../backend/alop-framework/alop-spring-boot-starter-saga/src/main/java/cc/ivera/alop/framework/saga/JdbcSagaStore.java) / [`SagaMapper.xml`](../../backend/alop-framework/alop-spring-boot-starter-saga/src/main/resources/mapper/SagaMapper.xml) | `saga_instance` / `saga_step` 持久化；强类型 RowEntity + 显式 `<resultMap>`；状态 CAS + 租约抢占，零 `SELECT ... FOR UPDATE` |
| [`DurableSagaExecutor`](../../backend/alop-framework/alop-spring-boot-starter-saga/src/main/java/cc/ivera/alop/framework/saga/DurableSagaExecutor.java) | 逐步持久化、崩溃续传、逆序补偿、`UNKNOWN` 不盲重试 |
| [`SagaRecoveryJob`](../../backend/alop-framework/alop-spring-boot-starter-saga/src/main/java/cc/ivera/alop/framework/saga/SagaRecoveryJob.java) | 对账：抢占 `RETRY_WAIT` 到期或租约过期的 `RUNNING` Saga 自动重驱动；未注册定义 / 转人工时经 `SagaAlertSink` 告警 |
| [`SagaRetryPolicy`](../../backend/alop-framework/alop-spring-boot-starter-saga/src/main/java/cc/ivera/alop/framework/saga/SagaRetryPolicy.java) | Java 侧指数退避，SQL 不使用库函数，MySQL / H2 行为一致 |

关键语义（与仓内红线对齐）：
- 每步先落库再执行下一步，已 `SUCCEEDED` 的步骤永不重跑 → 崩溃从断点续传；
- 步骤返回 `UNKNOWN` 一律转 `SagaStatus.MANUAL_INTERVENTION`，恢复任务绝不再驱动（对应「资金 UNKNOWN 禁止盲重试」），仅告警；
- 重试次数耗尽同样转人工，不会无限循环；
- 补偿按 `step_seq` 逆序执行且幂等，补偿失败亦转人工；
- 租约 + 状态 CAS 保证同一 Saga 仅一个 worker 驱动，worker 崩溃后租约到期由对账任务接管；
- 所有 SQL 显式带 `tenant_id` 谓词，Mapper 层无无类型 `Map`。

验证：[`DurableSagaExecutorTest`](../../backend/alop-framework/alop-spring-boot-starter-saga/src/test/java/cc/ivera/alop/framework/saga/DurableSagaExecutorTest.java) `14/14 PASS`（覆盖步骤 payload 跨崩溃透传 `completedWithPayload`/`updatePayload`、声明式逆序补偿 `SagaStepResult.compensate`、`COMPENSATING` 租约过期自愈及 `last_error` 超长 512 字符自动截断保护）；全仓 `mvn -f backend/pom.xml clean package "-Dmaven.compiler.useIncrementalCompilation=false" -B` **BUILD SUCCESS（86/86 模块、`1059/1059 PASS, 0 FAIL, 0 ERROR, 0 SKIP`、`22/22` 可执行 Fat JAR 完整生成）**；`git diff --exit-code -- spec/alop-v7.0/` 退出码 `0`。

### 0.0.1a 已完成批次（批次 1–5 全部 21/21 下游服务 + 收尾对账报表与告警指标）

- **批次 1（`alop-payment` + `alop-finance` 退款预留，ADR-013）**：
  - 扩展 DDL：[V102__durable_saga_tables.sql](../../backend/alop-payment/alop-payment-server/src/main/resources/db/extensions/V102__durable_saga_tables.sql)、[V101__durable_saga_tables.sql](../../backend/alop-finance/alop-finance-server/src/main/resources/db/extensions/V101__durable_saga_tables.sql)（已同步至 [start_local_stack.py](../../scripts/start_local_stack.py) 与 [generate_full_init_sql.py](../../scripts/generate_full_init_sql.py)）。
  - 持久化编排器与调度器：[RefundReservationSaga.java](../../backend/alop-payment/alop-payment-server/src/main/java/cc/ivera/alop/payment/application/saga/RefundReservationSaga.java) + [PaymentSagaConfiguration.java](../../backend/alop-payment/alop-payment-server/src/main/java/cc/ivera/alop/payment/infrastructure/config/PaymentSagaConfiguration.java)；[RefundReservationSagaCoordinator.java](../../backend/alop-finance/alop-finance-server/src/main/java/cc/ivera/alop/finance/application/saga/RefundReservationSagaCoordinator.java) + [FinanceSagaConfiguration.java](../../backend/alop-finance/alop-finance-server/src/main/java/cc/ivera/alop/finance/infrastructure/config/FinanceSagaConfiguration.java)。
  - 严守 ADR-013：`SUCCESS` 确认、`FAILED`/`CANCELLED` 幂等释放、`UNKNOWN` 立即转 `MANUAL_INTERVENTION` + `SagaAlertSink` 告警并保持 Finance 预留占用（恢复任务永不盲重试）；崩溃后由 `SagaRecoveryJob` 跳过已 `SUCCEEDED` 步骤续传或释放孤儿预留。
  - 单测验证：[RefundReservationSagaTest.java](../../backend/alop-payment/alop-payment-server/src/test/java/cc/ivera/alop/payment/application/saga/RefundReservationSagaTest.java)（7/7 PASS）、[RefundReservationSagaCoordinatorTest.java](../../backend/alop-finance/alop-finance-server/src/test/java/cc/ivera/alop/finance/application/saga/RefundReservationSagaCoordinatorTest.java)（4/4 PASS）及 [FinanceApplicationTest.java](../../backend/alop-finance/alop-finance-server/src/test/java/cc/ivera/alop/finance/application/FinanceApplicationTest.java)。
- **批次 2（`alop-tenant` 开通/迁移/保留 + `alop-iam` 租户开通）**：
  - 扩展 DDL：[V100__durable_saga_tables.sql](../../backend/alop-tenant/alop-tenant-server/src/main/resources/db/extensions/V100__durable_saga_tables.sql)、[V102__durable_saga_tables.sql](../../backend/alop-iam/alop-iam-server/src/main/resources/db/extensions/V102__durable_saga_tables.sql)（同步至 [start_local_stack.py](../../scripts/start_local_stack.py)）。
  - 持久化编排器与调度器：[TenantProvisioningSaga.java](../../backend/alop-tenant/alop-tenant-server/src/main/java/cc/ivera/alop/tenant/application/saga/TenantProvisioningSaga.java)、[TenantMigrationSaga.java](../../backend/alop-tenant/alop-tenant-server/src/main/java/cc/ivera/alop/tenant/application/saga/TenantMigrationSaga.java)、[TenantRetentionSaga.java](../../backend/alop-tenant/alop-tenant-server/src/main/java/cc/ivera/alop/tenant/application/saga/TenantRetentionSaga.java) + [TenantSagaConfiguration.java](../../backend/alop-tenant/alop-tenant-server/src/main/java/cc/ivera/alop/tenant/infrastructure/config/TenantSagaConfiguration.java)；新增 [IamTenantProvisioningSaga.java](../../backend/alop-iam/alop-iam-server/src/main/java/cc/ivera/alop/iam/application/saga/IamTenantProvisioningSaga.java) + [IamSagaConfiguration.java](../../backend/alop-iam/alop-iam-server/src/main/java/cc/ivera/alop/iam/infrastructure/config/IamSagaConfiguration.java)。
  - 单测验证：`alop-tenant-server` **159/159 PASS**、[TenantProvisioningAndRetentionSagaTest.java](../../backend/alop-tenant/alop-tenant-server/src/test/java/cc/ivera/alop/tenant/application/saga/TenantProvisioningAndRetentionSagaTest.java) & [TenantRouteAndMigrationTest.java](../../backend/alop-tenant/alop-tenant-server/src/test/java/cc/ivera/alop/tenant/domain/TenantRouteAndMigrationTest.java)；`alop-iam-server` **184/184 PASS**（含新增 [IamTenantProvisioningSagaTest.java](../../backend/alop-iam/alop-iam-server/src/test/java/cc/ivera/alop/iam/application/saga/IamTenantProvisioningSagaTest.java)）。
- **批次 3（`alop-agreement` 签约/资源转移 + `alop-reservation` 预订提交 + `alop-billing` 账单流转，ADR-006）**：
  - 扩展 DDL：[V103__durable_saga_tables.sql](../../backend/alop-agreement/alop-agreement-server/src/main/resources/db/extensions/V103__durable_saga_tables.sql)、[V100__durable_saga_tables.sql](../../backend/alop-reservation/alop-reservation-server/src/main/resources/db/extensions/V100__durable_saga_tables.sql)、[V103__durable_saga_tables.sql](../../backend/alop-billing/alop-billing-server/src/main/resources/db/extensions/V103__durable_saga_tables.sql)（同步至 [start_local_stack.py](../../scripts/start_local_stack.py)）。
  - 持久化编排器与调度器：[AgreementSignSagaCoordinator.java](../../backend/alop-agreement/alop-agreement-server/src/main/java/cc/ivera/alop/agreement/application/saga/AgreementSignSagaCoordinator.java) & [ResourceTransferSagaCoordinator.java](../../backend/alop-agreement/alop-agreement-server/src/main/java/cc/ivera/alop/agreement/application/saga/ResourceTransferSagaCoordinator.java)（并入内核 `saga_instance`/`saga_step`）+ [AgreementSagaConfiguration.java](../../backend/alop-agreement/alop-agreement-server/src/main/java/cc/ivera/alop/agreement/infrastructure/config/AgreementSagaConfiguration.java)；[CommitReservationSaga.java](../../backend/alop-reservation/alop-reservation-server/src/main/java/cc/ivera/alop/reservation/application/saga/CommitReservationSaga.java) + [ReservationSagaConfiguration.java](../../backend/alop-reservation/alop-reservation-server/src/main/java/cc/ivera/alop/reservation/infrastructure/config/ReservationSagaConfiguration.java)；[BillingSagaCoordinator.java](../../backend/alop-billing/alop-billing-server/src/main/java/cc/ivera/alop/billing/application/saga/BillingSagaCoordinator.java) + [BillingSagaConfiguration.java](../../backend/alop-billing/alop-billing-server/src/main/java/cc/ivera/alop/billing/infrastructure/config/BillingSagaConfiguration.java)。
  - 单测验证：[AgreementSagaCoordinatorTest.java](../../backend/alop-agreement/alop-agreement-server/src/test/java/cc/ivera/alop/agreement/application/saga/AgreementSagaCoordinatorTest.java)、[ReservationSagaAndAssemblerTest.java](../../backend/alop-reservation/alop-reservation-server/src/test/java/cc/ivera/alop/reservation/application/ReservationSagaAndAssemblerTest.java)（`25/25 PASS`）、[BillingSagaCoordinatorTest.java](../../backend/alop-billing/alop-billing-server/src/test/java/cc/ivera/alop/billing/application/saga/BillingSagaCoordinatorTest.java)（`36/36 PASS`）。
- **批次 4（`alop-ap`、`alop-owner-settlement`、`alop-invoice` 含补齐 `InvoiceQuotaSaga`、`alop-tax`、`alop-organization`、`alop-asset`）**：
  - 扩展 DDL（6 套，已同步至 [start_local_stack.py](../../scripts/start_local_stack.py) 与 [generate_full_init_sql.py](../../scripts/generate_full_init_sql.py)）：[alop-ap V102](../../backend/alop-ap/alop-ap-server/src/main/resources/db/extensions/V102__durable_saga_tables.sql)、[alop-owner-settlement V100](../../backend/alop-owner-settlement/alop-owner-settlement-server/src/main/resources/db/extensions/V100__durable_saga_tables.sql)、[alop-invoice V102](../../backend/alop-invoice/alop-invoice-server/src/main/resources/db/extensions/V102__durable_saga_tables.sql)、[alop-tax V101](../../backend/alop-tax/alop-tax-server/src/main/resources/db/extensions/V101__durable_saga_tables.sql)、[alop-organization V101](../../backend/alop-organization/alop-organization-server/src/main/resources/db/extensions/V101__durable_saga_tables.sql)、[alop-asset V106](../../backend/alop-asset/alop-asset-server/src/main/resources/db/extensions/V106__durable_saga_tables.sql)。
  - 持久化编排器与调度器：
    - `alop-ap`：[PayoutExecutionSagaCoordinator.java](../../backend/alop-ap/alop-ap-server/src/main/java/cc/ivera/alop/ap/application/saga/PayoutExecutionSagaCoordinator.java)、[OwnerSettlementPayableSagaCoordinator.java](../../backend/alop-ap/alop-ap-server/src/main/java/cc/ivera/alop/ap/application/saga/OwnerSettlementPayableSagaCoordinator.java) + [ApSagaConfiguration.java](../../backend/alop-ap/alop-ap-server/src/main/java/cc/ivera/alop/ap/infrastructure/config/ApSagaConfiguration.java)（出款 `UNKNOWN` 立即停车 `MANUAL_INTERVENTION` 禁盲重试）。
    - `alop-owner-settlement`：[StatementPayableSagaCoordinator.java](../../backend/alop-owner-settlement/alop-owner-settlement-server/src/main/java/cc/ivera/alop/ownersettlement/application/saga/StatementPayableSagaCoordinator.java) + [OwnerSettlementSagaConfiguration.java](../../backend/alop-owner-settlement/alop-owner-settlement-server/src/main/java/cc/ivera/alop/ownersettlement/infrastructure/config/OwnerSettlementSagaConfiguration.java)。
    - `alop-invoice`：按 §0.0.4 新增 **[InvoiceQuotaSaga.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/application/saga/InvoiceQuotaSaga.java)**（`reserve_invoice_quota → issue_invoice → confirm_invoice_quota`，失败逆序释放额度，`UNKNOWN` 停车不误释放）+ 改造 [InvoiceEmailDeliverySaga.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/application/saga/InvoiceEmailDeliverySaga.java) + [InvoiceSagaConfiguration.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/infrastructure/config/InvoiceSagaConfiguration.java)。
    - `alop-tax`：[TaxRulePublicationSaga.java](../../backend/alop-tax/alop-tax-server/src/main/java/cc/ivera/alop/tax/application/saga/TaxRulePublicationSaga.java) + [TaxSagaConfiguration.java](../../backend/alop-tax/alop-tax-server/src/main/java/cc/ivera/alop/tax/infrastructure/config/TaxSagaConfiguration.java)。
    - `alop-organization`：[MembershipOffboardingTransferSaga.java](../../backend/alop-organization/alop-organization-server/src/main/java/cc/ivera/alop/organization/application/saga/MembershipOffboardingTransferSaga.java) + [OrganizationSagaConfiguration.java](../../backend/alop-organization/alop-organization-server/src/main/java/cc/ivera/alop/organization/infrastructure/config/OrganizationSagaConfiguration.java)。
    - `alop-asset`：[ResourceSaleCoordinator.java](../../backend/alop-asset/alop-asset-server/src/main/java/cc/ivera/alop/asset/application/saga/ResourceSaleCoordinator.java) + [AssetSagaConfiguration.java](../../backend/alop-asset/alop-asset-server/src/main/java/cc/ivera/alop/asset/infrastructure/config/AssetSagaConfiguration.java)。
  - 单测验证：[ApApplicationAndSagaTest.java](../../backend/alop-ap/alop-ap-server/src/test/java/cc/ivera/alop/ap/application/ApApplicationAndSagaTest.java)、[OwnerSettlementApplicationTest.java](../../backend/alop-owner-settlement/alop-owner-settlement-server/src/test/java/cc/ivera/alop/ownersettlement/application/OwnerSettlementApplicationTest.java)、新增 [InvoiceQuotaSagaTest.java](../../backend/alop-invoice/alop-invoice-server/src/test/java/cc/ivera/alop/invoice/application/saga/InvoiceQuotaSagaTest.java) & [InvoiceEmailDeliverySagaTest.java](../../backend/alop-invoice/alop-invoice-server/src/test/java/cc/ivera/alop/invoice/application/saga/InvoiceEmailDeliverySagaTest.java)、[TaxApplicationHandlersTest.java](../../backend/alop-tax/alop-tax-server/src/test/java/cc/ivera/alop/tax/application/TaxApplicationHandlersTest.java)、[OrganizationCommandQuerySagaTest.java](../../backend/alop-organization/alop-organization-server/src/test/java/cc/ivera/alop/organization/application/command/OrganizationCommandQuerySagaTest.java)、新增 [ResourceSaleCoordinatorTest.java](../../backend/alop-asset/alop-asset-server/src/test/java/cc/ivera/alop/asset/application/saga/ResourceSaleCoordinatorTest.java)。
- **批次 5（8 个观测/恢复类模块：`operations` / `crm` / `file` / `search` / `workflow` / `notification` / `infra` / `integration`）**：
  - 扩展 DDL（8 套，全部同步至 [start_local_stack.py](../../scripts/start_local_stack.py) 与 [generate_full_init_sql.py](../../scripts/generate_full_init_sql.py)，`init-full.sql` 覆盖全部 21/21 服务库）：`operations V102`、`crm V101`、`file V100`、`search V100`、`workflow V101`、`notification V100`、`infra V102`、`integration V101`。
  - 持久化编排器与 `*SagaConfiguration`：
    - `alop-operations`：[RenovationConflictSagaCoordinator.java](../../backend/alop-operations/alop-operations-server/src/main/java/cc/ivera/alop/operations/application/saga/RenovationConflictSagaCoordinator.java) + [OperationsSagaConfiguration.java](../../backend/alop-operations/alop-operations-server/src/main/java/cc/ivera/alop/operations/infrastructure/config/OperationsSagaConfiguration.java)
    - `alop-crm`：[LeadConversionSagaCoordinator.java](../../backend/alop-crm/alop-crm-server/src/main/java/cc/ivera/alop/crm/application/saga/LeadConversionSagaCoordinator.java) + [CrmSagaConfiguration.java](../../backend/alop-crm/alop-crm-server/src/main/java/cc/ivera/alop/crm/infrastructure/config/CrmSagaConfiguration.java)
    - `alop-file`：[FileUploadSagaCoordinator.java](../../backend/alop-file/alop-file-server/src/main/java/cc/ivera/alop/file/application/saga/FileUploadSagaCoordinator.java) + [FileSagaConfiguration.java](../../backend/alop-file/alop-file-server/src/main/java/cc/ivera/alop/file/infrastructure/config/FileSagaConfiguration.java)
    - `alop-search`：[TenantReindexSaga.java](../../backend/alop-search/alop-search-server/src/main/java/cc/ivera/alop/search/application/saga/TenantReindexSaga.java) + [SearchSagaConfiguration.java](../../backend/alop-search/alop-search-server/src/main/java/cc/ivera/alop/search/infrastructure/config/SearchSagaConfiguration.java)
    - `alop-workflow`：[WorkflowApprovalSaga.java](../../backend/alop-workflow/alop-workflow-server/src/main/java/cc/ivera/alop/workflow/application/saga/WorkflowApprovalSaga.java) + [WorkflowSagaConfiguration.java](../../backend/alop-workflow/alop-workflow-server/src/main/java/cc/ivera/alop/workflow/infrastructure/config/WorkflowSagaConfiguration.java)
    - `alop-notification`：[NotificationFallbackCoordinator.java](../../backend/alop-notification/alop-notification-server/src/main/java/cc/ivera/alop/notification/application/saga/NotificationFallbackCoordinator.java) + [NotificationSagaConfiguration.java](../../backend/alop-notification/alop-notification-server/src/main/java/cc/ivera/alop/notification/infrastructure/config/NotificationSagaConfiguration.java)
    - `alop-infra`：[IntegrationRecoverySaga.java](../../backend/alop-infra/alop-infra-server/src/main/java/cc/ivera/alop/infra/application/saga/IntegrationRecoverySaga.java) + [InfraSagaConfiguration.java](../../backend/alop-infra/alop-infra-server/src/main/java/cc/ivera/alop/infra/infrastructure/config/InfraSagaConfiguration.java)
    - `alop-integration`：[IntegrationRecoverySaga.java](../../backend/alop-integration/alop-integration-server/src/main/java/cc/ivera/alop/integration/application/saga/IntegrationRecoverySaga.java) + [IntegrationSagaConfiguration.java](../../backend/alop-integration/alop-integration-server/src/main/java/cc/ivera/alop/integration/infrastructure/config/IntegrationSagaConfiguration.java)
- **收尾（`alop-finance` 对账中心 Saga 维度差异报表与告警指标）**：
  - 强类型 RowEntity（零无类型 `Map`）：[SagaStatusCountRowEntity.java](../../backend/alop-finance/alop-finance-server/src/main/java/cc/ivera/alop/finance/infrastructure/persistence/entity/SagaStatusCountRowEntity.java)、[SagaDiscrepancyRowEntity.java](../../backend/alop-finance/alop-finance-server/src/main/java/cc/ivera/alop/finance/infrastructure/persistence/entity/SagaDiscrepancyRowEntity.java)、[UnreconciledRefundReservationRowEntity.java](../../backend/alop-finance/alop-finance-server/src/main/java/cc/ivera/alop/finance/infrastructure/persistence/entity/UnreconciledRefundReservationRowEntity.java)。
  - [ReconciliationCenterMapper.xml](../../backend/alop-finance/alop-finance-server/src/main/resources/mapper/ReconciliationCenterMapper.xml) & [ReconciliationCenterService.java](../../backend/alop-finance/alop-finance-server/src/main/java/cc/ivera/alop/finance/application/service/ReconciliationCenterService.java)：新增 `getSagaDiscrepancyReport` 与 `reconcileSagaDiscrepancies`（覆盖 `MANUAL_INTERVENTION`、`LEASE_EXPIRED_STALLED`、`RETRY_OVERDUE`、`UNKNOWN` 步骤及超期 `RESERVED` 退款预留交叉核对，并幂等落库 `SAGA_MANUAL_INTERVENTION` / `SAGA_LEASE_EXPIRED_STALLED` / `SAGA_REFUND_RESERVATION_UNRECONCILED` 对账异常自动触发合同关闭门禁）。
  - [ReconciliationV1Controller.java](../../backend/alop-finance/alop-finance-server/src/main/java/cc/ivera/alop/finance/interfaces/rest/ReconciliationV1Controller.java)：开放 `GET /api/admin/v1/reconciliation/saga-discrepancies` 与 `POST /api/admin/v1/reconciliation/saga-discrepancies/check`（`@RequirePermission("reconciliation:handle")`）。
  - [FinanceSagaConfiguration.java](../../backend/alop-finance/alop-finance-server/src/main/java/cc/ivera/alop/finance/infrastructure/config/FinanceSagaConfiguration.java) 新增 `FinanceSagaMetricsPoller` 定时刷新 Micrometer 告警指标（`alop.saga.backlog`、`alop.saga.lease_expired.backlog`、`alop.saga.step.unknown.backlog`、`alop.saga.discrepancy.refund_reservation_unreconciled`），并同步写入 [prometheus-alerts.yaml](../../deployment/k8s/prometheus-alerts.yaml) `alop.saga.reconciliation` 告警规则组。
  - 管理端前端面板（`alop-admin-web`）：新增 [SagaDiscrepancyPanel.tsx](../../alop-admin-web/src/features/finance/SagaDiscrepancyPanel.tsx)，并在 [finance.ts](../../alop-admin-web/src/api/finance.ts) 与 [ReconciliationCenter.tsx](../../alop-admin-web/src/features/finance/ReconciliationCenter.tsx) 接入「Saga 分布式事务差异报表」5 指标卡、实例分布标签、Saga 异常明细 + 诊断抽屉、超期退款预留交叉核对与一键「执行 Saga 巡检落库」（`alop-admin-web` `tsc --noEmit && vite build` 全绿，零相对导入）。
  - 单测验证：新增 [SagaDiscrepancyReconciliationTest.java](../../backend/alop-finance/alop-finance-server/src/test/java/cc/ivera/alop/finance/application/service/SagaDiscrepancyReconciliationTest.java) 与扩展 [FinanceBacklogGaugePollerTest.java](../../backend/alop-finance/alop-finance-server/src/test/java/cc/ivera/alop/finance/infrastructure/config/FinanceBacklogGaugePollerTest.java)（`alop-finance-server` **45/45 PASS**）。

### 0.0.2 待改造清单（21 模块 / 35 个 main 类 = 24 编排器 + 6 Port + 5 状态类型）

复现命令：`find backend -path '*/src/main/java/*/application/saga' -type d | wc -l` → `21`；`find backend -path '*/application/saga/*.java' -not -path '*/target/*' -not -path '*/src/test/*' -not -name 'package-info.java' | wc -l` → `35`。

| 模块 | Saga 编排器（待持久化） | 配套 Port / 状态类型 |
| --- | --- | --- |
| alop-payment | `RefundReservationSaga` | `FinanceRefundReservationPort` |
| alop-finance | `RefundReservationSagaCoordinator` | `PaymentRefundPort` |
| alop-tenant | `TenantProvisioningSaga`、`TenantMigrationSaga`、`TenantRetentionSaga` | `TenantSagaStepStatus` |
| alop-iam | —（仅状态类） | `TenantProvisioningSagaState` |
| alop-agreement | `AgreementSignSagaCoordinator`、`ResourceTransferSagaCoordinator`（后者已有 `agreement_resource_transfer_saga` 表，需并入内核） | `ReservationCommitPort` |
| alop-reservation | `CommitReservationSaga` | — |
| alop-billing | `BillingSagaCoordinator` | `BillingSagaStep` |
| alop-ap | `PayoutExecutionSagaCoordinator`、`OwnerSettlementPayableSagaCoordinator` | `PayoutProviderPort` |
| alop-owner-settlement | `StatementPayableSagaCoordinator` | — |
| alop-invoice | `InvoiceEmailDeliverySaga`、**`InvoiceQuotaSaga`（缺失，见 0.0.4）** | — |
| alop-tax | `TaxRulePublicationSaga` | — |
| alop-organization | `MembershipOffboardingTransferSaga` | — |
| alop-asset | `ResourceSaleCoordinator` | `ResourceSaleSagaState`、`ResourceSaleSagaStatus` |
| alop-operations | `RenovationConflictSagaCoordinator` | `ScheduleBlockPort` |
| alop-crm | `LeadConversionSagaCoordinator` | `CustomerConversionPort` |
| alop-file | `FileUploadSagaCoordinator` | — |
| alop-search | `TenantReindexSaga` | — |
| alop-workflow | `WorkflowApprovalSaga` | — |
| alop-notification | `NotificationFallbackCoordinator` | — |
| alop-infra | `IntegrationRecoverySaga` | — |
| alop-integration | `IntegrationRecoverySaga` | — |

### 0.0.3 分批计划与验收标准

| 批次 | 范围 | 状态 | 排序依据 |
| --- | --- | --- | --- |
| 批次1 | `alop-payment` + `alop-finance` 退款预留 | ✅ 已完成 | ADR-013 资金链路，风险最高；UNKNOWN 语义最严格 |
| 批次2 | `alop-tenant` 开通/迁移/保留 + `alop-iam` 开通状态 | ✅ 已完成 | 规范点名 `Tenant Provisioning` / `Tenant Migration`；跨租户、跨服务 |
| 批次3 | `alop-agreement` 签约/资源转移 + `alop-reservation` 提交 + `alop-billing` 账单流转 | ✅ 已完成 | 规范点名 `Agreement Sign`；与合同快照一致性直接相关 |
| 批次4 | `alop-ap` 付款执行 + `alop-owner-settlement` + `alop-invoice`（含补齐 Quota Saga）+ `alop-tax` + `alop-organization` + `alop-asset` | ✅ 已完成 | 资金出款与票据，风险次高 |
| 批次5 | `alop-operations` / `alop-crm` / `alop-file` / `alop-search` / `alop-workflow` / `alop-notification` / `alop-infra` / `alop-integration` | ✅ 已完成 | 观测类与恢复类，Saga 丢失仅影响最终一致性 |
| 收尾 | `alop-finance` 对账中心补 Saga 维度差异报表与告警指标 | ✅ 已完成 | 业务级对账可见性 |

每批统一验收标准：
1. 该服务新增 Flyway 迁移，建 `saga_instance` / `saga_step` 两表（含 `(tenant_id, saga_type, saga_key)` 与 `(tenant_id, saga_id, step_name)` 唯一键）；
2. 编排器改由 `DurableSagaExecutor` 驱动，步骤幂等，补偿按逆序；
3. 对账任务注册该服务的 `SagaDefinition` 并按调度周期运行；
4. 新增单测覆盖：续传、`UNKNOWN` 停车、补偿成功/失败、租约互斥；
5. `mvn -pl <module> -am clean test` 与全仓 `mvn -f backend/pom.xml clean test -B` 均 `BUILD SUCCESS`，且 `git diff --exit-code -- spec/alop-v7.0/` 退出码 `0`。

### 0.0.4 规范要求补齐状态

- **Invoice Quota（开票额度预占）**：✅ **已在批次 4 补齐** — 新增 [InvoiceQuotaSaga.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/application/saga/InvoiceQuotaSaga.java)（通过 `DurableSagaExecutor` 驱动「预占额度 → 签发电子发票 → 确认额度」三步持久化编排，签发失败逆序释放额度、`UNKNOWN` 停车转人工不盲重试也不误释放）与 [InvoiceQuotaSagaTest.java](../../backend/alop-invoice/alop-invoice-server/src/test/java/cc/ivera/alop/invoice/application/saga/InvoiceQuotaSagaTest.java)，并接入 [InvoiceSagaConfiguration.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/infrastructure/config/InvoiceSagaConfiguration.java) 恢复对账调度。

---

## 0.0a 2026-12-28 发版前全量总回归复检（覆盖 `de3ede69 → bb85065d → d2f6bf1b` 连续 8 笔主干提交）

- **全仓 85 模块 Maven 单元测试与打包**（`mvn -f backend/pom.xml clean package "-Dmaven.compiler.useIncrementalCompilation=false" -B`）：**`BUILD SUCCESS`（`85/85` 模块、`1005/1005 PASS, 0 FAIL, 0 ERROR, 0 SKIP`，耗时 `02:27`，`22/22` 可执行 Fat JAR 完整生成）**。
- **真实 MySQL 8.4 + RabbitMQ 3.13 + Redis 7 中间件集成测试**（`python scripts/verify_rabbit_mysql_docker.py`）：**`12/12` IT 类、`47/47 PASS, 0 FAIL, 0 ERROR, 0 SKIP`**（耗时 `1m10s`，含 `InvoiceQuotaConcurrencyIT` / `FinanceAllocationConcurrencyIT` / `PaymentCallbackConcurrencyIT` / `ReservationConcurrencyIT` / `BusinessClosureSagaIT` 等全量并发与 Saga 校验，一次性容器清理零残留）。
- **实时 30 容器 7 大业务闭环回归**（[verify_closed_loops.py](../../scripts/verify_closed_loops.py)）：**`40/40 PASSED, 0 FAILED`**（`30/30` 容器健康，完整覆盖安全/DataScope、租金水电规则、续租预挂网、押金结转与可开票核销、税务/Webhook、报修工单自动签发 `BILL-WO-*` & `AP-WO-*` 反向回写与 C 端收银台下单、电子发票诺诺官方 PDF 代理/同步预占 `409` 防重复/红冲释放与异步红点通知）。
- **发版合规门禁**：`git diff --exit-code -- spec/alop-v7.0/` 退出码 `0`、双端相对导入 `0`、`kubectl apply --dry-run=client` 退出码 `0`、`secrets.example.yaml` vs `external-secrets.example.yaml` `33/33` 键 100% 对齐。

---

## 0.0a 2026-12-28 交付（维修账单自动签发与 AP 应付反向回写 + 管理端/小程序一键跳转账单收银台缴费全闭环）

- **后端维修账单自动签发、应收联动与回写强化（`alop-billing` + `alop-ap` + `alop-operations`，零新 DDL、零无类型 `Map`）**：
  - [WorkOrderBillRequestedConsumer.java](../../backend/alop-billing/alop-billing-server/src/main/java/cc/ivera/alop/billing/interfaces/mq/WorkOrderBillRequestedConsumer.java) 在生成 `BILL-WO-{workOrderId}`（`REPAIR`）同事务自动执行 `issueBill` 签发为 `ISSUED`（待支付态），同步写入 Outbox 事件 `billing.work_order_bill.created.v1`（供 `alop-operations` [WorkOrderBillingBackwriteConsumer.java](../../backend/alop-operations/alop-operations-server/src/main/java/cc/ivera/alop/operations/interfaces/mq/WorkOrderBillingBackwriteConsumer.java) 幂等回写 `work_order_charge.bill_id`）及 `billing.bill.issued.v1`（关联合同时自动触发 `alop-finance` 创建 `REPAIR` 应收与 `alop-notification` 出账提醒）；同步升级 [WorkOrderBillRequestedConsumerTest.java](../../backend/alop-billing/alop-billing-server/src/test/java/cc/ivera/alop/billing/interfaces/mq/WorkOrderBillRequestedConsumerTest.java)。
  - [seed_demo_data.py](../../scripts/seed_demo_data.py) 对齐演示工单 `985001`（`bill_id=982002` + `ap_payable_id=987101`）与 `985003`（`ap_payable_id=987103`），开箱即展示双回写跳转闭环。
- **管理端一键跨模块跳转（`alop-admin-web`）**：
  - [leasingFlowStore.ts](../../alop-admin-web/src/stores/leasingFlowStore.ts) 扩展 `focusBillId` / `focusBillAmount` / `focusBillLabel` / `focusApPayableId` 跨页定位状态，经 [App.tsx](../../alop-admin-web/src/App.tsx) 与 [OperationsConsole.tsx](../../alop-admin-web/src/features/operations/OperationsConsole.tsx) 透传至 [WorkOrderBillingDispatchPanel.tsx](../../alop-admin-web/src/features/operations/WorkOrderBillingDispatchPanel.tsx)。
  - 工单面板新增「回写单据一键跳转」快捷栏，点击 **「账单 #xxx · 核销台账」**直达 [FinanceConsole.tsx](../../alop-admin-web/src/features/finance/FinanceConsole.tsx) 自动填单、点击 **「一键收银台收款 ¥xxx」**直达 [PaymentRefundConsole.tsx](../../alop-admin-web/src/features/payment/PaymentRefundConsole.tsx) 自动带入 `PAY-BILL-xxx` 与金额、点击 **「AP 应付单 #xxx」**直达 [ApOwnerConsole.tsx](../../alop-admin-web/src/features/ap/ApOwnerConsole.tsx) 并新增「应付单据台账（AP Payable）」表格高亮标记 `工单回写`。
- **用户端工单详情一键跳转账单收银台缴费（`alop-miniapp`）**：
  - [workorder/detail.vue](../../alop-miniapp/src/pages/workorder/detail.vue) 在租客点击「同意报价并去支付」后短轮询等待异步 `billId` 回写再跳转收银台；将「关联维修账单」升级为可点击链接 `账单 #xxx · 查看账单 ›`（直达 `/pages/bill/detail`），操作区并排提供「一键跳转账单收银台缴费 ¥xxx」与「查看账单」按钮；同步修复 [cashier.vue](../../alop-miniapp/src/pages/payment/cashier.vue) 对 `workOrderId` 兜底参数的解析。
- **验证**：`alop-billing-server`、`alop-ap-server`、`alop-operations-server`（20 模块 Reactor）全部单测通过；`alop-admin-web` 与 `alop-miniapp`（H5 + 微信小程序）构建全绿；[verify_closed_loops.py](../../scripts/verify_closed_loops.py) **`40/40 PASSED, 0 FAILED`**（端到端实测 `BILL-WO-*` `ISSUED` 签发、`bill_id` & `ap_payable_id` 双向回写、`GET /api/app/v1/bills/{billId}` `200/ISSUED` 与 `POST /api/app/v1/payments` `200/PAY-*`）；双端浏览器实测 `5174` 工单 `#985001` 一键跳转收银台自动带入 `#982002 / ¥300.00` 及 `5173` 管理端工单面板一键跳转 AP 应付台账（`工单回写` 高亮）与支付收银台（`PAY-BILL-982002 / 300`），`0` JS 报错；`SPEC_EXIT=0`、双端零相对导入、受改域零无类型 `Map`。

---

## 0.0a 2026-12-28 交付（电子发票开具/红冲异步通知 + 同步额度防重复开票门禁 + 小程序 TabBar 站内信红点全闭环）

- **同步防重复开票门禁与 Outbox 完整闭环（`alop-invoice` ↔ `alop-finance` ↔ `alop-notification`，零新 DDL、强类型零 `Map`）**：
  - `alop-invoice` 新增 [InvoiceQuotaReservationPort.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/application/service/InvoiceQuotaReservationPort.java) 与纯 JDK 适配器 [HttpFinanceInvoiceQuotaAdapter.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/infrastructure/integration/HttpFinanceInvoiceQuotaAdapter.java)（在 [InvoiceServiceConfiguration.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/infrastructure/config/InvoiceServiceConfiguration.java) 注入 `ALOP_FINANCE_INTERNAL_BASE_URL` 与 `ALOP_INTERNAL_AUTH_TOKEN`），在提交开票申请时同步调用 `POST /internal/v1/invoice-quota/reserve` 预占 `invoice_quota_reservation`（`RESERVED`），同一核销单超额或重复申请实时 fail-closed 返回 **`409 INVOICE_QUOTA_EXCEEDED`**（本地事务失败自动补偿调用 `/internal/v1/invoice-quota/release`）。
  - 修复 [AppInvoiceV1Controller.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/interfaces/rest/AppInvoiceV1Controller.java) `applyInvoice` 漏捕 `BusinessException` 导致 `409` 被吞为 `503` 的问题；升级 [InvoiceService.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/application/service/InvoiceService.java) 补齐 `UNKNOWN` 开票/红冲补账对 `invoice.invoice.issued.v1` / `invoice.invoice.red_flushed.v1` Outbox 投递与失败额度释放。
  - `alop-finance` 升级 [FinanceAllocationService.java](../../backend/alop-finance/alop-finance-server/src/main/java/cc/ivera/alop/finance/application/service/FinanceAllocationService.java) 与 [FinanceInternalController.java](../../backend/alop-finance/alop-finance-server/src/main/java/cc/ivera/alop/finance/interfaces/rest/FinanceInternalController.java)，新增补偿释放接口 `POST /internal/v1/invoice-quota/release` 并为 `/internal/v1/invoice-quota/*` 强制开启 `InternalTokenVerifier`（`503`/`403` fail-closed）；配合 [InvoiceQuotaEventConsumer.java](../../backend/alop-finance/alop-finance-server/src/main/java/cc/ivera/alop/finance/interfaces/mq/InvoiceQuotaEventConsumer.java) 实现 `RESERVED → COMMITTED → RELEASED` 全生命周期幂等联动。
  - 同步更新 [application.yml](../../backend/alop-invoice/alop-invoice-server/src/main/resources/application.yml)、[docker-compose.local.yml](../../deployment/docker-compose/docker-compose.local.yml) 与 [services.yaml](../../deployment/k8s/services.yaml)（为 `alop-invoice` 补齐 `ALOP_FINANCE_INTERNAL_BASE_URL` 并清理 `alop-notification` 重复环境变量）。
- **小程序底部「消息」TabBar 站内信红点与开票通知展示（`alop-miniapp`）**：
  - 新增 [tabBadge.ts](../../alop-miniapp/src/utils/tabBadge.ts)（封装 `uni.setTabBarBadge` / `uni.removeTabBarBadge`），接入 [home/index.vue](../../alop-miniapp/src/pages/home/index.vue)、[notification/list.vue](../../alop-miniapp/src/pages/notification/list.vue)（未读卡片新增红点圆标，点击查看或全部已读实时扣减角标）、[resource/list.vue](../../alop-miniapp/src/pages/resource/list.vue) 与 [mine/index.vue](../../alop-miniapp/src/pages/mine/index.vue)；[seed_demo_data.py](../../scripts/seed_demo_data.py) 补齐 `INVOICE_ISSUED` 未读示例站内信 `988704`。
- **验证**：`alop-finance-server`、`alop-invoice-server`（**30/30 PASS**，含新增 [HttpFinanceInvoiceQuotaAdapterTest.java](../../backend/alop-invoice/alop-invoice-server/src/test/java/cc/ivera/alop/invoice/infrastructure/integration/HttpFinanceInvoiceQuotaAdapterTest.java) 校验 `409` 拦截、补偿释放与 3 类 Outbox 事件入库）及 `alop-notification-server`（**27/27 PASS**，含 `INVOICE_ISSUED` / `INVOICE_RED_FLUSHED` 幂等消费）全部绿灯；`alop-miniapp` H5 与微信小程序双端构建通过；[verify_closed_loops.py](../../scripts/verify_closed_loops.py) **`40/40 PASSED, 0 FAILED`**（实测同步 `RESERVED` → 重复开票 `409 INVOICE_QUOTA_EXCEEDED` → 蓝票开具推 `INVOICE_ISSUED` 红点 + `COMMITTED` → 红冲推 `INVOICE_RED_FLUSHED` + `RELEASED` → 释放后重开 `200 OK`）；浏览器实测 `5174` 底部「消息」TabBar 红色数字角标 `4` 与「电子发票已开具（点击查看与下载 PDF）」未读红点卡片清晰渲染、`0` JS 报错；`SPEC_EXIT=0`、零相对导入、`kubectl apply --dry-run=client` 通过。

---

## 0.0a 2026-12-28 交付（对接诺诺开放平台官方 PDF/OFD/XML 发票版式地址 + SSRF 防护代理下载与过期自动刷新）

- **数据库扩展与持久化（不改冻结 `spec/alop-v7.0/`，强类型零 `Map`）**：
  - 新增扩展 DDL [V101__invoice_nuonuo_file_urls.sql](../../backend/alop-invoice/alop-invoice-server/src/main/resources/db/extensions/V101__invoice_nuonuo_file_urls.sql)（建表 `invoice_provider_file`，持久化诺诺官方 `pdf_url` / `ofd_url` / `xml_url` / `img_urls`、`provider_serial_no`、`url_source`、`synced_at` 与乐观 `version`），并同步至 [start_local_stack.py](../../scripts/start_local_stack.py) 与 [seed_demo_data.py](../../scripts/seed_demo_data.py)（演示票 `992001` 绑定官方版式地址）。
  - 新增强类型实体 [InvoiceProviderFileRowEntity.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/infrastructure/persistence/entity/InvoiceProviderFileRowEntity.java) / [TenantInvoiceProviderConfigRowEntity.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/infrastructure/persistence/entity/TenantInvoiceProviderConfigRowEntity.java)，升级 [InvoiceMapper.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/infrastructure/persistence/mapper/InvoiceMapper.java) 与 [InvoiceMapper.xml](../../backend/alop-invoice/alop-invoice-server/src/main/resources/mapper/InvoiceMapper.xml) 关联查询与幂等 upsert。
- **诺诺开放平台官方 PDF/OFD/XML 接入、SSRF 白名单校验与过期自动刷新（`alop-invoice`）**：
  - [NuonuoInvoiceProviderAdapter.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/infrastructure/integration/nuonuo/NuonuoInvoiceProviderAdapter.java) 完整解析诺诺官方 `nuonuo.OpeMplatform.queryInvoiceResult` 响应字段 `pdfUrl`（兼容 `c_url` / `invoicePdfUrl`）、`ofdUrl`、`xmlUrl`、`imgUrls` 与 `serialNo`。
  - 新增 [NuonuoPdfUrlValidator.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/infrastructure/integration/nuonuo/NuonuoPdfUrlValidator.java)（仅放行官方 HTTPS 域名 `*.nuonuo.com` / `*.nuonuocs.cn` / `*.jss.com.cn` / `*.kailingteck.com` 及运维白名单，严格拦截内网元数据/非白名单/带 `userInfo` 等 SSRF URL）与纯 JDK [NuonuoPdfFetcher.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/infrastructure/integration/nuonuo/NuonuoPdfFetcher.java)（逐跳校验最多 3 次重定向、10 MiB 上限与 `%PDF-` 魔数校验）。
  - [InvoiceService.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/application/service/InvoiceService.java)、[InvoiceV1Controller.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/interfaces/rest/InvoiceV1Controller.java)、[AppInvoiceV1Controller.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/interfaces/rest/AppInvoiceV1Controller.java) 与 [InvoiceCallbackV1Controller.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/interfaces/rest/InvoiceCallbackV1Controller.java) 全面打通：
    - 管理端新增 `GET /api/admin/v1/invoices/{invoiceId}/download-url` 与 `POST /api/admin/v1/invoices/{invoiceId}/sync-nuonuo-files`（支持直接调诺诺 `queryInvoiceResult` 拉取或绑定校验后的官方地址）。
    - C 端新增 `GET /api/app/v1/invoices/{invoiceId}/download-url`（严格 `actor.userId()` 归属校验，他客返回 `404`）。
    - 管理端与 C 端 `/pdf` 接口优先代理拉取诺诺官方 `pdfUrl` 字节流（返回 `X-Invoice-Pdf-Source: NUONUO_OFFICIAL` 与 `X-Nuonuo-Pdf-Url`），若官方临时链接过期（`401/403/404/410`）自动调用 `queryInvoiceResult` 刷新一次并重试；生产 K8s 配置 `ALOP_INVOICE_NUONUO_FALLBACK_LOCAL_PDF=false`（不可用时 fail-closed `502 NUONUO_PDF_UNAVAILABLE`），本地离线演示环境默认允许兜底本地 PDF。
    - 诺诺 Webhook 回调 `/api/callback/v1/invoices/nuonuo` 验签与税号核验通过后自动持久化官方 `pdfUrl/ofdUrl/xmlUrl`；`reconcileUnknownInvoices` 补账同时落库官方地址。
- **管理端、用户端与部署清单同步**：
  - 管理端 [InvoiceTaxConsole.tsx](../../alop-admin-web/src/features/invoice/InvoiceTaxConsole.tsx) & [finance.ts](../../alop-admin-web/src/api/finance.ts) 新增「诺诺官方版式」列（`诺诺官方 PDF` 标签 + `PDF / OFD / XML` 一键复制链接）、「同步诺诺」弹窗与全列无横向滚动条排版优化。
  - 小程序端 [list.vue](../../alop-miniapp/src/pages/invoice/list.vue) & [invoice.ts](../../alop-miniapp/src/api/invoice.ts) 展示「诺诺官方原件 · PDF/OFD/XML」来源徽章并新增「复制诺诺官方链接」按钮（实时走 `/download-url`）。
  - 同步 [docker-compose.local.yml](../../deployment/docker-compose/docker-compose.local.yml)、[services.yaml](../../deployment/k8s/services.yaml)、[secrets.example.yaml](../../deployment/k8s/secrets.example.yaml) 与 [external-secrets.example.yaml](../../deployment/k8s/external-secrets.example.yaml)（全量 `CHANGE_ME` 占位，`secrets` vs `ESO` 100% 键一致，`kubectl apply --dry-run=client` 通过）。
- **验证**：`alop-invoice-server` **29/29 单测全绿**（含 [NuonuoMultiTenantInvoiceTest.java](../../backend/alop-invoice/alop-invoice-server/src/test/java/cc/ivera/alop/invoice/NuonuoMultiTenantInvoiceTest.java) SSRF 拦截、官方字节代理、410 过期自动刷新、`502` fail-closed 与 Webhook 落库）；`alop-admin-web` 与 `alop-miniapp`（H5 + 微信小程序）构建全绿；[verify_closed_loops.py](../../scripts/verify_closed_loops.py) 升级至 **`40/40 PASSED, 0 FAILED`**；浏览器实测 `5174` 与 `5173`（含 `已开具电子发票台账` 1440px 零横向滚动条、同步弹窗与 `/download-url` / `/pdf` 200 下载），`0` JS 报错；`SPEC_EXIT=0`、零相对导入、零无类型 `Map`。

---

## 0.0a 2026-12-28 交付（电子发票 PDF 下载 + 发票开具/红冲异步通知与额度联动 + 维修账单/应付回写工单 + 全仓 85 模块 1002 单测 & 12 类中间件 IT 回归）

- **电子发票 PDF 下载全栈闭环（`alop-invoice` + `alop-admin-web` + `alop-miniapp`，零新 DDL、零外部字体依赖）**：
  - 新增纯 Java PDF 1.4 电子发票渲染引擎 [InvoicePdfGenerator.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/application/service/InvoicePdfGenerator.java)（标准 Type0 中文字体 `STSong-Light` + `UniGB-UCS2-H`、红双框与全国统一发票监制章、购销双方栏、价税分离明细表、红冲作废水印与 SHA-256 防伪校验码），并新增单测 [InvoicePdfGeneratorTest.java](../../backend/alop-invoice/alop-invoice-server/src/test/java/cc/ivera/alop/invoice/application/service/InvoicePdfGeneratorTest.java)。
  - [InvoiceV1Controller.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/interfaces/rest/InvoiceV1Controller.java) 开放 `GET /api/admin/v1/invoices/{invoiceId}/pdf`；[AppInvoiceV1Controller.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/interfaces/rest/AppInvoiceV1Controller.java) 开放 `GET /api/app/v1/invoices/{invoiceId}/pdf`（强制 `customerId == actor.userId()`，他客 IDOR 返回 `404`）。
  - 管理端 [InvoiceTaxConsole.tsx](../../alop-admin-web/src/features/invoice/InvoiceTaxConsole.tsx)（经 [client.ts](../../alop-admin-web/src/api/client.ts) `apiDownloadBlob`）新增台账行「PDF」下载按钮；小程序端 [list.vue](../../alop-miniapp/src/pages/invoice/list.vue)（经 [invoice.ts](../../alop-miniapp/src/api/invoice.ts) 兼容 H5 Blob 下载与微信小程序 `uni.downloadFile + uni.openDocument`）新增「下载电子发票 PDF」按钮。
- **电子发票开具/红冲异步通知 + 财务开票额度自动预占/提交/释放闭环（`alop-invoice` Outbox → RabbitMQ → `alop-notification` & `alop-finance` Inbox）**：
  - [InternalEventContext.java](../../backend/alop-framework/alop-common/src/main/java/cc/ivera/alop/framework/common/messaging/InternalEventContext.java) 注册 `alop-invoice` 服务身份；`alop-invoice` 新增 [InvoiceOutboxRelayConfiguration.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/infrastructure/config/InvoiceOutboxRelayConfiguration.java)，在申请提交、蓝票开具、红冲同事务写入 `invoice.application.submitted.v1` / `invoice.invoice.issued.v1` / `invoice.invoice.red_flushed.v1`。
  - `alop-notification` 升级 [BusinessEventNotificationConsumer.java](../../backend/alop-notification/alop-notification-server/src/main/java/cc/ivera/alop/notification/interfaces/mq/BusinessEventNotificationConsumer.java) 与 [NotificationMessagingConfiguration.java](../../backend/alop-notification/alop-notification-server/src/main/java/cc/ivera/alop/notification/infrastructure/config/NotificationMessagingConfiguration.java)，开票/红冲自动推送租客未读站内信红点（小程序点击直达 `/pages/invoice/list`）。
  - `alop-finance` 新增 [InvoiceQuotaEventConsumer.java](../../backend/alop-finance/alop-finance-server/src/main/java/cc/ivera/alop/finance/interfaces/mq/InvoiceQuotaEventConsumer.java) 与单测 [InvoiceQuotaEventConsumerTest.java](../../backend/alop-finance/alop-finance-server/src/test/java/cc/ivera/alop/finance/interfaces/mq/InvoiceQuotaEventConsumerTest.java)，同步修复 [FinanceMessagingConfiguration.java](../../backend/alop-finance/alop-finance-server/src/main/java/cc/ivera/alop/finance/infrastructure/config/FinanceMessagingConfiguration.java) 的 `DataSource` 事务工厂与 `@Qualifier` 队列绑定，自动完成 `invoice_quota_reservation` 的 `RESERVED → COMMITTED → RELEASED` 状态流转，彻底防止同一核销重复开票且红冲自动释放额度。
- **维修账单与外部师傅应付单反向回写工单闭环（`alop-billing` / `alop-ap` Outbox → RabbitMQ → `alop-operations` Inbox）**：
  - [WorkOrderBillRequestedConsumer.java](../../backend/alop-billing/alop-billing-server/src/main/java/cc/ivera/alop/billing/interfaces/mq/WorkOrderBillRequestedConsumer.java) 与 [WorkOrderApPayableConsumer.java](../../backend/alop-ap/alop-ap-server/src/main/java/cc/ivera/alop/ap/interfaces/mq/WorkOrderApPayableConsumer.java)（新增 [ApOutboxRelayConfiguration.java](../../backend/alop-ap/alop-ap-server/src/main/java/cc/ivera/alop/ap/infrastructure/config/ApOutboxRelayConfiguration.java)）在生成 `BILL-WO-*` / `AP-WO-*` 同事务发布 `billing.work_order_bill.created.v1` / `ap.work_order_payable.created.v1`。
  - `alop-operations` 新增 [WorkOrderBillingBackwriteConsumer.java](../../backend/alop-operations/alop-operations-server/src/main/java/cc/ivera/alop/operations/interfaces/mq/WorkOrderBillingBackwriteConsumer.java)、[OperationsMessagingConfiguration.java](../../backend/alop-operations/alop-operations-server/src/main/java/cc/ivera/alop/operations/infrastructure/config/OperationsMessagingConfiguration.java) 与单测 [WorkOrderBillingBackwriteConsumerTest.java](../../backend/alop-operations/alop-operations-server/src/test/java/cc/ivera/alop/operations/interfaces/mq/WorkOrderBillingBackwriteConsumerTest.java)，幂等回写 `work_order_charge.bill_id` / `ap_payable_id`。
  - 管理端 [WorkOrderBillingDispatchPanel.tsx](../../alop-admin-web/src/features/operations/WorkOrderBillingDispatchPanel.tsx) 展示「已关联账单 #」「已生成应付单 #」标签；小程序端 [detail.vue](../../alop-miniapp/src/pages/workorder/detail.vue) 展示「关联维修账单」并支持一键跳转收银台缴费。
  - 同步更新 [docker-compose.local.yml](../../deployment/docker-compose/docker-compose.local.yml)、[services.yaml](../../deployment/k8s/services.yaml)（`kubectl apply --dry-run=client` 通过）与 [start_local_stack.py](../../scripts/start_local_stack.py)（补齐 20 库从零初始化）。
- **发版前全量总回归验证**：
  - **全仓 85 模块 Maven 单元测试与打包**（`mvn -f backend/pom.xml clean package -B`）：**`BUILD SUCCESS`（`1002/1002 PASS, 0 FAIL, 0 ERROR, 0 SKIPPED`，耗时 `02:03`）**。
  - **真实 MySQL 8.4 + RabbitMQ 3.13 + Redis 7 集成测试**（`python scripts/verify_rabbit_mysql_docker.py`）：**12 类 IT 全部 PASS**（耗时 `58s`，临时容器零残留）。
  - **实时 30 容器全链路闭环回归**（[verify_closed_loops.py](../../scripts/verify_closed_loops.py)）：升级至 **`39/39 PASSED, 0 FAILED`**（实测 `6,763 B` `%PDF-1.4` 电子发票下载与他客 `404`、开票异步站内信红点与额度 `COMMITTED`/`4460.0`→红冲 `RELEASED`/`5520.0`、维修账单与应付单反向回写 `bill_id`/`ap_payable_id`）。
  - **前端与浏览器实测**：`alop-admin-web`（`8.96s`）与 `alop-miniapp`（H5 + 微信小程序）构建全绿；浏览器实测管理端 `5173` 与小程序 `5174` 点击下载 `INV-2026-DEMO-01.pdf`（`200 OK`, `application/pdf`, `6722 B`），`0` JS 报错；`SPEC_EXIT=0`、零相对导入、受改模块零无类型 `Map`。

---

## 0.0a 2026-12-28 交付（电子发票 C 端申请→管理端审核开蓝票→红冲全周期闭环 + 运维工单 RabbitMQ 自动生成维修账单与外部师傅 AP 应付单）

- **电子发票全生命周期闭环（`alop-invoice` + `alop-admin-web` + `alop-miniapp`，零新 DDL、强类型零 `Map`）**：
  - `alop-invoice`：[InvoiceService.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/application/service/InvoiceService.java)、[InvoiceMapper.xml](../../backend/alop-invoice/alop-invoice-server/src/main/resources/mapper/InvoiceMapper.xml)、[InvoiceV1Controller.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/interfaces/rest/InvoiceV1Controller.java) 与 [AppInvoiceV1Controller.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/interfaces/rest/AppInvoiceV1Controller.java) 全面升级：
    - C 端 `POST /api/app/v1/invoices/applications` 原子持久化 `invoice_application` + `invoice_application_item`（绑定所选 `allocationId`，强制归属 `actor.userId()` 忽略请求体伪造 `customerId`）；新增 `GET /api/app/v1/invoices/applications/me` 展示个人申请进度。
    - 管理端新增 `GET /api/admin/v1/invoice-applications`、`GET /api/admin/v1/invoices` 与 `POST /api/admin/v1/invoice-applications/{applicationId}/issue`（CAS `SUBMITTED/APPROVED → ISSUED`、按税率价税分离自动计算税额、同事务落库 `invoice` + `invoice_item` + `audit_log`，重复开具返回 `409`）；彻底消除 `submitApplication` 运行时返回 `Map<String, Object>`，改用强类型 `SubmitApplicationResult`，并为所有写操作补齐显式本地 JDBC 事务（`inLocalTransaction`）。
  - `alop-admin-web`：[InvoiceTaxConsole.tsx](../../alop-admin-web/src/features/invoice/InvoiceTaxConsole.tsx) 升级为完整的发票工作台，新增「开票申请待办队列（一键开具蓝票）」与「已开具电子发票台账（含二次确认 CAS 红冲）」，修复默认客户与冗余英文后缀并补全税务规则中文税目映射。
  - `alop-miniapp`：[list.vue](../../alop-miniapp/src/pages/invoice/list.vue) 升级为「已开发票 / 申请进度」双分段视图，实时展示租客待财务开票申请与已开具蓝/红票；[seed_demo_data.py](../../scripts/seed_demo_data.py) 补齐待开具演示申请 `991002`（`INVAPP-2026-DEMO-02`，`¥5,520.00`）。
- **运维工单 → 计费账单（`REPAIR`）与 AP 应付（`WORK_ORDER_DISPATCH`）异步消息闭环（`alop-operations` Outbox → RabbitMQ → `alop-billing` / `alop-ap` Inbox）**：
  - `alop-operations`：[WorkOrderBillingDispatchService.java](../../backend/alop-operations/alop-operations-server/src/main/java/cc/ivera/alop/operations/application/service/WorkOrderBillingDispatchService.java) 在租客确认报价（`operations.work_order.bill_requested.v1`）补齐 `customerId`/`agreementId`/`workOrderNo`，在外部师傅完工（`operations.work_order.ap_payable_requested.v1`）同事务补齐 `vendorSettleAmount`/`currency`。
  - `alop-billing`：新增 Inbox 幂等消费者 [WorkOrderBillRequestedConsumer.java](../../backend/alop-billing/alop-billing-server/src/main/java/cc/ivera/alop/billing/interfaces/mq/WorkOrderBillRequestedConsumer.java)（自动落库 `BILL-WO-{workOrderId}` `REPAIR` `DRAFT` 账单与可追溯明细），并修复 [BillingMessagingConfiguration.java](../../backend/alop-billing/alop-billing-server/src/main/java/cc/ivera/alop/billing/infrastructure/config/BillingMessagingConfiguration.java) Spring `SqlSessionFactory` 共享连接事务隐患及多队列 `@Qualifier`。
  - `alop-ap`：新增 Inbox 幂等消费者 [WorkOrderApPayableConsumer.java](../../backend/alop-ap/alop-ap-server/src/main/java/cc/ivera/alop/ap/interfaces/mq/WorkOrderApPayableConsumer.java)（自动落库 `AP-WO-{dispatchId}` `WORK_ORDER_DISPATCH` `OPEN` 应付单）；同步更新 [docker-compose.local.yml](../../deployment/docker-compose/docker-compose.local.yml)（启用 `alop-billing` 与 `alop-ap` 消费者）及 [start_local_stack.py](../../scripts/start_local_stack.py)（同步 `alop_ap`/`alop_operations` 通用表初始化）。
- **验证**：23 模块 Maven 增量 Reactor（含 `alop-invoice-server`、`alop-operations-server`、`alop-billing-server`、`alop-ap-server` 及新增 `WorkOrderBillRequestedConsumerTest` / `WorkOrderApPayableConsumerTest`）全部 `BUILD SUCCESS`；`alop-admin-web` 与 `alop-miniapp`（H5 + 微信小程序）构建全绿；[verify_closed_loops.py](../../scripts/verify_closed_loops.py) 升级至 **`36/36 PASSED, 0 FAILED`**（端到端实测 RabbitMQ 自动生成 `REPAIR` 账单、`WORK_ORDER_DISPATCH` 应付单以及电子发票 C 端申请→管理端开蓝票→红冲全链路）；管理端 `5173` 与小程序 `5174` 浏览器可视化核验 `0` JS 报错；`SPEC_EXIT=0`、零相对导入、零无类型 `Map`。

---

## 0.0a 2026-12-28 交付（C 端可开票核销闭环 + 运维事件 RabbitMQ 站内信自动推送 + V7.0 阶段性发版包与 K8s 100% 校验）

- **电子发票 C 端自动关联可开票收款闭环（`alop-finance` + `alop-gateway` + `alop-miniapp`，零新 DDL、强类型零 `Map`）**：
  - 遵循冻结 SPEC §6.4（开票依据有效 `payment_allocation`，排除非应税押金负债 `SECURITY_DEPOSIT`/`DEPOSIT`/`DEPOSIT_TOP_UP`），在 `alop-finance` 新增 `InvoiceableAllocationRowEntity`、`FinanceMapper.listCustomerInvoiceableAllocations`、`FinanceEnterpriseService.listCustomerInvoiceableAllocations` 与 `AppFinanceV1Controller` `GET /api/app/v1/finance/invoiceable-allocations`（严格按 `actor.userId()` 隔离并扣减冲正与已预占开票配额）。
  - `alop-gateway`（`application.yml` & `application-local.yml`）新增 `/api/app/v1/finance/**` 路由；`alop-miniapp` [apply.vue](../../alop-miniapp/src/pages/invoice/apply.vue) 自动加载并默认勾选已缴核销列表、实时汇总开票金额，彻底免除手填 `allocationId`；[seed_demo_data.py](../../scripts/seed_demo_data.py) 补齐 `984001` 收款与 `984101` 核销演示记录（`¥5,520.00`）。
- **运维事件自动触发站内信闭环（`alop-operations` Outbox → RabbitMQ → `alop-notification` Inbox）**：
  - `alop-operations` 补齐 `alop.messaging.internal.service-name: alop-operations`、`OperationsOutboxRelayConfiguration`（Claim-Token Outbox Relay），修复 `WorkOrderBillingDispatchService` 在 Spring 托管 `SqlSessionFactory` 下的显式本地事务边界（`inLocalTransaction`），在付费报价保存与派单完工时同事务写入 `operations.work_order.quoted.v1` / `operations.work_order.completed.v1`。
  - `alop-notification` 修复 `NotificationServiceConfiguration` 共享 `mq_inbox` 事务连接抛出 `UnsupportedOperationException` 的生产隐患，升级 `NotificationMessagingConfiguration`（全 `@Qualifier` 防多队列冲突）与 `BusinessEventNotificationConsumer` 幂等消费两类运维事件直写 `notification_message`；同步更新 [docker-compose.local.yml](../../deployment/docker-compose/docker-compose.local.yml) 与 [services.yaml](../../deployment/k8s/services.yaml)。
- **V7.0 阶段性发版说明与 K8s 全面核验**：
  - 新增正式发版说明与生产上线核对清单：[RELEASE-NOTES-2026-12-28.md](RELEASE-NOTES-2026-12-28.md)。
  - 完成 `deployment/k8s/*.yaml`（11 文件 / 63 资源 / 25 工作负载）`kubectl apply --dry-run=client` 与 Python 全量审计，顺手补齐 [external-secrets.example.yaml](../../deployment/k8s/external-secrets.example.yaml) 缺失的 16 项秘钥映射，实现与 `secrets.example.yaml` / `services.yaml` **28/28 `secretKeyRef` 100% 对齐**（零问题、零明文秘钥）。
- **验证**：`alop-finance-server`、`alop-gateway`、`alop-operations-server`、`alop-notification-server` 构建与单测全绿（含 `AppFinanceV1ControllerTest` 可开票核销 & IDOR、`BusinessEventNotificationConsumerTest` 5 事件幂等）；`alop-miniapp` `build:h5` + `build:mp-weixin` 均通过；[verify_closed_loops.py](../../scripts/verify_closed_loops.py) 升级至 **`31/31 PASSED, 0 FAILED`**（实测 `984101` 可开票 `¥5,520` + 他客空集、实测报修报价经 RabbitMQ 自动生成未读站内信 `MSG-...`）；浏览器核验 `#/pages/invoice/apply` `200 OK` 自动勾选 `¥5,520.00`、`0` JS 报错；`SPEC_EXIT=0`、零相对导入、零无类型 `Map`。

---

## 0.0a 2026-12-28 交付（管理端报价复核工作台联动 + 用户端首页/消息/预订/看房/购房/开票全站中文化与体验闭环）

- **管理端报价复核闭环与审批中心中文化（`alop-admin-web`）**：
  - [approval.ts](../../alop-admin-web/src/api/approval.ts) 新增 `startWorkflowInstance` 与 `getWorkflowInstance`；[WorkOrderBillingDispatchPanel.tsx](../../alop-admin-web/src/features/operations/WorkOrderBillingDispatchPanel.tsx) 默认加载演示工单 `#985001` 并提供 `#985001`/`#985002`/`#985003` 快捷切换芯片、实时报价与工作流复核状态标签、租客拒签提醒条、一键「提交报价内部复核」按钮（直连 `work-order-quote-approval`），同时将抢单池 `assigneeType` 全量中文化。
  - [ApprovalCenterConsole.tsx](../../alop-admin-web/src/features/approval/ApprovalCenterConsole.tsx) 将审批角色（`TENANT_ADMIN` → `租户管理员` 等）与待办状态（`PENDING` → `待审批` 等）全部中文化。
- **用户端全站剩余页面中文化、首页直达与消息点击跳转（`alop-miniapp`）**：
  - [home/index.vue](../../alop-miniapp/src/pages/home/index.vue)：4 列快捷筛选栏新增深青色「**地图找房**」入口直达 `/pages/resource/map`，账单快捷缴费透传 `subject` 并裁剪 `dueDate` 为 `YYYY-MM-DD`。
  - [notification/list.vue](../../alop-miniapp/src/pages/notification/list.vue) & [seed_demo_data.py](../../scripts/seed_demo_data.py)：补齐 `alop_notification.notification_message` 3 条演示消息种子（账单到期/报修报价/合同到期），全量中文化消息标题、业务类型与时间，新增「全部已读」与点击自动标已读并直达账单/工单/合同详情。
  - [reservation/list.vue](../../alop-miniapp/src/pages/reservation/list.vue)、[viewing/list.vue](../../alop-miniapp/src/pages/viewing/list.vue)、[sales/list.vue](../../alop-miniapp/src/pages/sales/list.vue)、[invoice/apply.vue](../../alop-miniapp/src/pages/invoice/apply.vue)：彻底清零残余英文枚举（`BOOKED`/`HELD`/`CONFIRMED`/`CONVERTED`/`HIGH`/`VAT_NORMAL`/`allocationId` 等）并修复窄屏长单号溢出与按钮折行。
- **验证**：`alop-admin-web` 构建通过（`6.37s`）；`alop-miniapp` `build:h5` 与 `build:mp-weixin` 均通过；双端浏览器实测（`5173` 审批中心/工单报价复核面板，`5174` 首页 4 芯片单行/看房 `已预约` 零溢出/消息 3 条中文直达卡片），`0` JS 报错；`SPEC_EXIT=0`、双端零相对导入。

---

## 0.0a 2026-12-28 交付（C 端交接单在线签字确认 + 报修报价复核/拒签/验收评价闭环 + 全仓 85 模块与真实中间件发版前总回归）

- **C 端交接单在线签字确认闭环（`alop-agreement` + `alop-miniapp`，零新 DDL、强类型零 `Map`）**：
  - [AgreementRenewalAndHandoverService.java](../../backend/alop-agreement/alop-agreement-server/src/main/java/cc/ivera/alop/agreement/application/service/AgreementRenewalAndHandoverService.java) & [AgreementMapper.xml](../../backend/alop-agreement/alop-agreement-server/src/main/resources/mapper/AgreementMapper.xml) 新增 `confirmHandoverByCustomer` 与条件 CAS 更新 `confirmHandoverCas`（`IN_PROGRESS` / `PENDING_CONFIRMATION` → `COMPLETED`，写入 `completed_at` 与可选 `signed_file_id`；非本人 `404`、重复确认 `409 HANDOVER_ALREADY_COMPLETED`、非法状态 `409 HANDOVER_INVALID_STATE`），并在同一事务写入 `audit_log`（`HANDOVER_CONFIRMED_BY_TENANT`）。
  - [AppAgreementV1Controller.java](../../backend/alop-agreement/alop-agreement-server/src/main/java/cc/ivera/alop/agreement/interfaces/rest/AppAgreementV1Controller.java) 开放 `POST /api/app/v1/handovers/{handoverId}/confirm`；[handover/detail.vue](../../alop-miniapp/src/pages/handover/detail.vue) 新增确认备注输入、二次确认弹窗与归档状态反馈。
- **用户端报修工单、报价内部复核门禁与验收评价闭环（`alop-common` + `alop-operations` + `alop-miniapp`）**：
  - 修复 [HttpWorkflowApprovalAdapter.java](../../backend/alop-framework/alop-common/src/main/java/cc/ivera/alop/framework/common/workflow/HttpWorkflowApprovalAdapter.java) 内部鉴权请求头（统一为 `X-Internal-Token` 对齐 `InternalTokenVerifier.HEADER_NAME`），修复 [OperationsWorkOrderMapper.xml](../../backend/alop-operations/alop-operations-server/src/main/resources/mapper/OperationsWorkOrderMapper.xml) 在严格 MySQL 8.4 下插入工单缺失 `created_at`/`updated_at` 的隐患。
  - [OperationsServiceConfiguration.java](../../backend/alop-operations/alop-operations-server/src/main/java/cc/ivera/alop/operations/infrastructure/config/OperationsServiceConfiguration.java) 接入按环境变量启用的 `HttpWorkflowApprovalAdapter`（已同步至 [docker-compose.local.yml](../../deployment/docker-compose/docker-compose.local.yml) 与 [services.yaml](../../deployment/k8s/services.yaml)），在 `work-order-quote-approval` 未审批前强制拦截 `409 QUOTE_APPROVAL_REQUIRED`。
  - [WorkOrderBillingDispatchService.java](../../backend/alop-operations/alop-operations-server/src/main/java/cc/ivera/alop/operations/application/service/WorkOrderBillingDispatchService.java)、[OperationsWorkOrderService.java](../../backend/alop-operations/alop-operations-server/src/main/java/cc/ivera/alop/operations/application/service/OperationsWorkOrderService.java) & [AppWorkOrderV1Controller.java](../../backend/alop-operations/alop-operations-server/src/main/java/cc/ivera/alop/operations/interfaces/rest/AppWorkOrderV1Controller.java) 新增：
    - `POST /api/app/v1/work-orders/{workOrderId}/charge/reject-quote`（归属校验 + CAS `QUOTED → QUOTE_REJECTED` + 原因留痕 + `operation_work_order_log`）。
    - `POST /api/app/v1/work-orders/{workOrderId}/verify-and-rate`（归属校验 + 1–5 星校验 + CAS `COMPLETED/WAITING_VERIFICATION → CLOSED` + 评分与评价写入 `operation_work_order_log`）。
    - `GET /api/app/v1/work-orders/{workOrderId}/billing-summary` 透出 `quoteApprovalStatus` 与 `verification`（零敏感内部结算字段泄露）。
  - [workorder/detail.vue](../../alop-miniapp/src/pages/workorder/detail.vue)、[list.vue](../../alop-miniapp/src/pages/workorder/list.vue)、[technician.vue](../../alop-miniapp/src/pages/workorder/technician.vue)：补齐 `WAITING_VERIFICATION`/`QUOTE_REJECTED`/`EXTERNAL_FREELANCER` 等中文化与时间裁剪，上线「报价内部复核」徽章、「同意报价并去支付 / 拒绝报价」并排操作区与「完工验收与 5 星评价」卡片；[seed_demo_data.py](../../scripts/seed_demo_data.py) 对齐 `985101` `QUOTED`、`985202` `OFFERED` 及 `993003` 已复核工作流实例。
- **发版前全量总回归验证**：
  - **全仓 85 模块 Maven 单元测试**：**`BUILD SUCCESS`（`997/997 PASS, 0 FAIL, 0 ERROR, 0 SKIPPED`，耗时 `01:49`）**。
  - **真实 MySQL 8.4 + RabbitMQ 3.13 + Redis 7 集成测试**（`python scripts/verify_rabbit_mysql_docker.py`）：**12 类 IT 全部 PASS**（临时容器零残留）。
  - **实时 30 容器闭环回归**（[verify_closed_loops.py](../../scripts/verify_closed_loops.py)）：升级至 **`29/29 PASSED, 0 FAILED`**（新增交接单在线确认 CAS+审计+IDOR `404`+重复 `409`、报修报价内部复核门禁 `409`、租客拒签/重报/审批/同意及完工 5 星验收全链路断言）。
  - **前端与浏览器核验**：`alop-miniapp` `build:h5` + `build:mp-weixin` 均通过；`5174` 实测交接单在线确认区、工单列表、`985003` 5 星评价卡与 `985001` 报价复核/拒签双按钮排版对齐，`0` JS 报错；`SPEC_EXIT=0`、零相对导入、零无类型 `Map`。

---

## 0.0a 2026-12-28 交付（C 端房屋交接与水电抄表自动闭环 + 用户端枚举全量中文化）

- **C 端合同交接单与水电抄表明细接口（`alop-agreement`，强类型零 `Map` + IDOR 隔离）**：
  - [AppAgreementV1Controller.java](../../backend/alop-agreement/alop-agreement-server/src/main/java/cc/ivera/alop/agreement/interfaces/rest/AppAgreementV1Controller.java) 新增 `GET /api/app/v1/agreements/{agreementId}/handovers`（返回合同下全部入驻/退租交接单、嵌套 `handover_item` 抄表/损耗明细及费用合计）与 `GET /api/app/v1/handovers/{handoverId}/items`，严格校验 `customerId == actor.userId()`（同租户非本人返回 `404`），复用既有网关 `/api/app/v1/agreements/**` 与 `/api/app/v1/handovers/**` 路由。
  - [AppAgreementV1ControllerTest.java](../../backend/alop-agreement/alop-agreement-server/src/test/java/cc/ivera/alop/agreement/interfaces/rest/AppAgreementV1ControllerTest.java) 补充本人 `200` 与他客 IDOR `404` 覆盖（`alop-agreement-server` **70/70 PASS**）。
- **用户端「查验交接单」自动加载与全站中文化打磨（`alop-miniapp`）**：
  - [handover/detail.vue](../../alop-miniapp/src/pages/handover/detail.vue) & [agreement.ts](../../alop-miniapp/src/api/agreement.ts)：从「合同详情」点击「查验交接单」携带 `?agreementId=` 进入时自动加载全部交接单与水/电/燃气抄表读数（`before → after`、单项金额与合计），隐藏手动查单输入框；无 `agreementId` 时保留手工按 ID 查询能力。
  - [agreement/list.vue](../../alop-miniapp/src/pages/agreement/list.vue)、[agreement/detail.vue](../../alop-miniapp/src/pages/agreement/detail.vue)、[bill/list.vue](../../alop-miniapp/src/pages/bill/list.vue)、[bill/detail.vue](../../alop-miniapp/src/pages/bill/detail.vue)、[wallet/index.vue](../../alop-miniapp/src/pages/wallet/index.vue)：全面清除残余英文枚举直出（`RENEWAL`/`LEASE`/`UNPAID`/`TERMINATING`/`EXPIRING`/`BANK_FALLBACK` 等）、裁剪合同列表 `T00:00:00` 时间戳为 `YYYY-MM-DD`，并在账单跳转收银台时透传 `subject=账单支付 - {billNo}`。
- **验证**：`14/14` Maven Reactor `BUILD SUCCESS`（`alop-agreement-server` **70/70 PASS**）；`alop-miniapp` `build:h5` 与 `build:mp-weixin` 均通过（`MINIAPP_EXIT=0`）；[verify_closed_loops.py](../../scripts/verify_closed_loops.py) 升级至 **`25/25 PASSED, 0 FAILED`**（新增 C 端 `988003` 交接单本人 `200`/`1` 份/`3` 项抄表与 `manager` IDOR `404` 断言）；浏览器实测 `5174` 合同列表与 `HO-OUT-988003-01` 交接单自动加载（水 `120.5→138.5 ¥81.00`、电 `1420→1620 ¥170.00`、燃气 `50→60 ¥32.00`，合计 `¥283.00`），`0` JS 报错；`SPEC_EXIT=0`、零相对导入、零无类型 `Map`。

---

## 0.0a 2026-12-28 交付（用户端「安全收银台」续租押金补差在线支付 → 财务自动入账与应收核销闭环）

- **异步支付回执自动入账与应收核销（`alop-finance`）**：
  - [PaymentSucceededConsumer.java](../../backend/alop-finance/alop-finance-server/src/main/java/cc/ivera/alop/finance/interfaces/mq/PaymentSucceededConsumer.java) 在坚守 V7.0 资金红线（先落 `collection_record` + 发 `finance.collection.created.v1`）基础上，解析 `payment.payment.succeeded.v1` 既有的 `data.businessRelations`：命中 `businessType = DEPOSIT_TOP_UP` 且校验同客户后，在**同一 Inbox 事务**内幂等（`PAY-TOPUP-{txId}-{agreementId}`）为 `security_deposit_account` 入账 `TOP_UP_RECEIPT`（足额自动 `TOP_UP_REQUIRED` → `HELD`），并同步以 `Collection → Allocation → Receivable` 核销对应的 `AR-DEP-TOPUP-{agreementId}` 补差应收单。
  - 新增单测 `PaymentSucceededConsumerTest.autoCreditsDepositTopUpAndAllocatesReceivableOnPaymentSucceeded`（覆盖自动转 `HELD`、`SETTLED`、`ALLOCATED` 与重复消息幂等）。
- **用户端安全收银台与合同详情一键拉起（`alop-miniapp`）**：
  - [detail.vue](../../alop-miniapp/src/pages/agreement/detail.vue)：当 `TOP_UP_REQUIRED` 且存在差额时显示主按钮「**立即补交押金差额 ¥...**」，一键携带 `businessType=DEPOSIT_TOP_UP`、`businessId`、`amount`、`subject` 跳转收银台。
  - [cashier.vue](../../alop-miniapp/src/pages/payment/cashier.vue) & [payment.ts](../../alop-miniapp/src/api/payment.ts)：新增「**续租押金补差**」单据类型标签、顶部渐变色「待付订单摘要」卡、专属自动核销说明提示及会话级幂等 `Idempotency-Key` 防双击重单。
  - [result.vue](../../alop-miniapp/src/pages/payment/result.vue)：修复 `PAYING` / `SUCCEEDED` / `INIT` / `CREATED` 英文枚举直出，全量中文化状态徽章并支持一键返回「查看合同押金 / 返回我的账单」。
- **验证**：`27/27` Maven Reactor `BUILD SUCCESS`（`alop-finance-server` **38/38 PASS**）；`alop-miniapp` `build:h5` 与 `build:mp-weixin` 均通过（`MINIAPP_EXIT=0`）；[verify_closed_loops.py](../../scripts/verify_closed_loops.py) 升级至 **`24/24 PASSED, 0 FAILED`**（新增 C 端 `DEPOSIT_TOP_UP` 创建与幂等防重检查）；`SPEC_EXIT=0`、零相对导入。

---

## 0.0a 2026-12-28 交付（C 端押金补差可视化、起草合同联动租金规则、VAT 税率修复与 K8s 桥接同步）

- **C 端租客押金托管与续租补差进度闭环（`alop-finance` + `alop-gateway` + `alop-miniapp`）**：
  - `alop-finance` 新增强类型、零 `Map` 的 [AppFinanceV1Controller.java](../../backend/alop-finance/alop-finance-server/src/main/java/cc/ivera/alop/finance/interfaces/rest/AppFinanceV1Controller.java)（`GET /api/app/v1/security-deposits/{agreementId}` 与 `/transactions`），严格按 `actor.userId()` 实施同租户归属隔离（非本人返回 `404`），自动计算并透出 `shortfallAmount`（续租押金差额）。
  - `alop-gateway`（`application.yml` 与 `application-local.yml`）新增 `/api/app/v1/security-deposits/**` 路由至 `alop-finance`；`alop-miniapp` `pages/agreement/detail.vue` 新增「押金托管与补差进度」卡片（含 `TOP_UP_REQUIRED` 橙色差额提醒条及最近 5 条押金流水）。
- **管理端起草合同联动租金规则库（`alop-admin-web`）**：
  - `AgreementConsole.tsx`「快速起草与签署」支持拉取已生效 `rent_pricing_rule` 模板，按计租面积与起止日期一键测算并自动回填租期总额与建议押金（2 个月基准月租），打通「计费规则 → 合同起草 → 押金结转」主链路。
- **税率演示基线补齐（`alop-tax`）**：
  - `scripts/seed_demo_data.py` 补齐 `RENT_VAT`（9% `VAT_EXCLUSIVE`）与 `PROPERTY_MANAGEMENT_FEE`（6% `VAT_EXCLUSIVE`）税目及生效税率规则，解决此前 `RENT_VAT` 查询返回 `0` 的问题。
- **K8s 生产清单同步（`deployment/k8s/services.yaml`）**：
  - 为 `alop-payment` 同步 `ALOP_FINANCE_INTERNAL_BASE_URL`、为 `alop-finance` 同步 `ALOP_PAYMENT_INTERNAL_BASE_URL`（均配合 `ALOP_INTERNAL_AUTH_TOKEN` 最小权限秘钥引用）。
- **验证**：`32/32` Maven Reactor `BUILD SUCCESS`（`alop-finance-server` **37/37 PASS** 含 `AppFinanceV1ControllerTest`、`alop-gateway` 策略测试全过）；`alop-admin-web`（`8.94s`）与 `alop-miniapp`（`build:h5` + `build:mp-weixin`）全部通过；升级后的 `scripts/verify_closed_loops.py` **`23/23 PASSED, 0 FAILED`**（实测 `RENT_VAT=0.09`、`PROP=0.06`、C 端押金本人 `200`/`¥12,000`、他客 IDOR `404`、30/30 容器健康）；`SPEC_EXIT=0`、零相对导入、零无类型 `Map`。

---

## 0.0a 2026-12-28 全链路闭环回归总验收（5 大业务闭环 + 85 模块 + 12 类真实 IT）

- **新增可复用自恢复闭环回归套件**：[verify_closed_loops.py](../../scripts/verify_closed_loops.py)（一键执行 `python scripts/verify_closed_loops.py`，自动清理临时记录并恢复演示数据）。
- **5 大业务闭环实测结果（`22/22 PASSED, 0 FAILED`，耗时 `11s`）**：
  - **L1 安全、DataScope 与房源目录**：未登录 `401`（admin/app）拦截；`alice` **`ALL(29)`** vs `manager` **`ORG_AND_SUB(4)`** 真实行级隔离；CRM 客户列表 `200`；公开目录 `20` 条与详情 `?id=9001`（含 `coverUrl`、`prelisted=false`）；ES `alop_listing_read` `16` 条索引。
  - **L2 租金与水电规则**：3 套租金模板、8 期递增与滞纳金试算（`¥283,200.00` / `¥60.00`）、新增/重码 `409`/CAS `v0→v1`/陈旧 `409`；`alice` 与 `cashier` 权限 `4061` 放行 4 套方案；阶梯水价 `78.80`、峰平谷电价 `334.95`、表底倒走 `400 INVALID_METER_READING`。
  - **L3 续租源链、预挂网与 MQ/ES 投影**：`AGR-REN-PRE-988003-5424` 透出 `previousAgreementId=988003`；合成 45 天到期合同发布预挂网 → RabbitMQ 异步点亮 ES `9002`「即将可租」（保留 `coverUrl`）→ 撤回预挂网异步清除 ES `9002` 角标（保留 `coverUrl`）。
  - **L4 续租押金结转与补差**：`988003` 保持 `CLOSED ¥0.00`；实测全部 3 场景（`INCREASED_TOP_UP` + 幂等重放 + 分笔 `¥4,000 + ¥6,400` 自动转 `HELD`、`DECREASED_REFUNDABLE` 余款 `¥7,400` 留存原账户、`UNCHANGED` 原账户 `CARRIED_OVER`）及跨客户 `409 DEPOSIT_CUSTOMER_MISMATCH`。
  - **L5 税务、回调与基础设施健康**：`RENT_VAT` 生效税率解析 `200`、未配秘钥支付回调 fail-closed `503`、`alop-local-e2e` **30/30 容器健康**。
- **全仓回归矩阵**：
  - **全仓 85 模块 Maven 单元测试**：**`BUILD SUCCESS`（`995/995 PASS, 0 FAIL, 0 ERROR`，耗时 `01:59`）**。
  - **真实 MySQL 8.4 + RabbitMQ 3.13 + Redis 7 集成测试**（`scripts/verify_rabbit_mysql_docker.py`）：**12 类 IT 全部 PASS**（临时容器零残留）。
  - **前端多端构建**：`alop-admin-web`（`8.39s`）、`alop-miniapp` `build:h5` 与 `build:mp-weixin` 全部通过（`MINIAPP_EXIT=0`）。
  - **浏览器视觉核验**：`5173` 打开 `AGR-REN-PRE-988003-5424` 押金抽屉，确认自动回填 `原合同 ID=988003`、`新应押=22400.00`、加载原账户 `已出款结清 ¥0.00` 与差额提示，`0` JS 报错；演示库核验零脏数据残留。

---

## 0.0a 2026-12-28 交付（续租押金提高结转与补差闭环）

- **合同续租源链打通（`alop-agreement`）**：
  - 复用冻结基线 `agreement.previous_agreement_id`（零新 DDL）：`AgreementRenewalAndHandoverService.createDraftFromAwardedPrelisting` 在生成 `RENEWAL` 草稿时自动写入 `previous_agreement_id = 原合同 ID`，`CustomerAgreementSummary` 与 `AgreementListItem` 透出 `previousAgreementId`。
- **原子双账户押金结转与补差引擎（`alop-finance`，零新表、乐观锁 CAS、强类型零 `Map`）**：
  - `FinanceEnterpriseService.carryoverDepositForRenewal` + `POST /api/admin/v1/security-deposits/renewal-carryover`（`@RequirePermission("finance:deposit:settle")`）：严格校验同租户、同客户（跨客 `409 DEPOSIT_CUSTOMER_MISMATCH`）与幂等键 `CO-OUT-/CO-IN-{src}-{tgt}`，完整覆盖 3 种续租押金场景：
    - **`INCREASED_TOP_UP`（押金提高）**：原账户扣减并置为 `CARRIED_OVER`（避免误走银行退款），新账户记入 `CARRYOVER_IN` 并置为 `TOP_UP_REQUIRED`，默认同事务生成 `DEPOSIT_TOP_UP` 补差应收单 `AR-DEP-TOPUP-{targetAgreementId}`（哨兵 `bill_id = -targetAgreementId` 防碰撞且满足冻结 `uk_recv_bill_charge`）。
    - **`UNCHANGED`（押金持平）**：等额结转，原 `CARRIED_OVER` / 新 `HELD`，无补差应收。
    - **`DECREASED_REFUNDABLE`（押金降低）**：仅转出新应押额至新账户（`HELD`），多余押金留存原账户可继续走既有 `create-withdraw` 退差。
  - `FinanceEnterpriseService.recordDepositTopUpReceipt` + `POST /api/admin/v1/security-deposits/{agreementId}/top-up-receipt`：支持分笔/全额幂等补差实收入账（`TOP_UP_RECEIPT`），足额后自动将状态推进为 `HELD`；全程写入不可变 `audit_log`。
- **管理端交互（`alop-admin-web`）**：
  - `DepositSettlementDrawer.tsx` 新增「续租押金结转与补差工作台」（自动带出 `previousAgreementId`、实时读取原押金、3 场景差额预览、一键结转并可选生成 `DEPOSIT_TOP_UP` 应收单）及 `TOP_UP_REQUIRED` 卡片下的「登记补差实收」表单，补齐中文状态与流水标签。
- **验证**：`27/27` Maven Reactor `BUILD SUCCESS`（`alop-agreement-server` **70/70 PASS**、`alop-finance-server` **36/36 PASS**，含 `FinanceDepositRenewalCarryoverTest`）；顺手修复 `AppAgreementV1ControllerTest` 泛型与 4 个 `alop-agreement` H2 内存表缺失的 `previous_agreement_id` 列；`alop-admin-web` 构建通过（`8.39s`）；实时 E2E（`988001` `¥12,000` → `988999` `¥22,400`：`INCREASED_TOP_UP` 差额 `¥10,400` → `AR-DEP-TOPUP-988999` → 幂等重放 → 分笔 `¥4,000` + `¥6,400` 推进至 `HELD` → 还原演示库）全部通过，`SPEC_EXIT=0`、零相对导入、Mapper/Controller 零无类型 `Map`。

---

## 0.0a 2026-12-28 交付（租金规则与水电费收费规则落地优化）

- **冻结基线外新增扩展迁移 `V102__rent_and_utility_pricing_rules.sql`（同步至 `scripts/start_local_stack.py` 与 `scripts/seed_demo_data.py`）**：
  - 新增 `rent_pricing_rule` 租户级租金规则模板表（支持 `FIXED_MONTHLY` / `UNIT_AREA_MONTHLY` / `UNIT_AREA_DAILY`、`MONTHLY`/`QUARTERLY`/`SEMI_ANNUAL`/`ANNUAL` 付款周期、首期免租天数、复合递增率与间隔月数、逾期日违约金与宽限天数、`HALF_UP`/`DOWN`/`CEIL` 取整策略及乐观锁 `version` CAS）。
  - 新增 `utility_tariff_policy_ext` 伴生策略表（不修改冻结 `utility_tariff_plan` DDL），补齐默认表计倍率、线损/公摊损耗率（%）、分摊方式（`DIRECT`/`AREA_RATIO`/`HEADCOUNT`）、保底费用及峰平谷时段说明。
- **核心缺陷修复与强类型后端闭环（`alop-billing`）**：
  - 修复 `BillingMapper.insertUtilityTariffPlan` 忽略 `tariff_name`（原写入 `tariff_code`）的问题。
  - 修复 `BillingService.previewUtilityCharge` 对多行 `TIME_OF_USE` 方案误按 `TIERED` 阶梯计费的缺陷：显式查询 `utility_tariff_plan.pricing_mode`，`TIME_OF_USE` 明确抛出 `UTILITY_TOU_USAGE_REQUIRED`（`400`），并同时应用损耗率与保底费用。
  - 新增 `RentAndUtilityRuleService` 及强类型零 `Map` 端点（全部复用既有网关路径 `/api/admin/v1/billing/**` 与 `/api/admin/v1/utility-tariffs/**`）：租金规则 CRUD/CAS 启停/实时账期与违约金试算器，水电费率方案列表/升版发布/CAS 启停/`FLAT`・`TIERED`・`TIME_OF_USE` 分项试算器（含 `INVALID_METER_READING` 防倒走校验与可追溯 `calculation_trace` JSON）。
  - 补齐 `start_local_stack.py` 与 `seed_demo_data.py` 此前缺失的 `billing:utility-tariff:manage` 权限种子（ID `4061`），并预置 3 套租金模板与 4 套水/电/燃气方案（阶梯水价、峰平谷电价、民电平价、居民燃气）。
- **管理端工作台与跨模块联动（`alop-admin-web`）**：
  - 新增 `RentUtilityRuleConsole.tsx`，以标签页挂载于 `FinanceConsole.tsx`（「账单出账与核销」/「租金与水电规则中心」），提供租金模板库 + 实时账期试算器、水电方案库 + 阶梯/峰平谷动态配置弹窗与抄表试算器。
  - `DepositSettlementDrawer.tsx` 退租验收抄表联动读取生效水电费率方案，提供一键填入单价标签。
- **验证**：`13/13` Maven Reactor `BUILD SUCCESS`（`alop-billing-server` **33/33 PASS**，含 `RentAndUtilityRuleServiceTest` 与 `BillingTariffPreviewInvariantTest`，已生成 `-exec.jar`）；`alop-admin-web` 构建通过（`6.90s`）；`SPEC_EXIT=0`、`PY_EXIT=0`、零相对导入、Mapper/Controller 零无类型 `Map`。
- **实时 E2E 验证（`alop-local-e2e` 30 容器全健康）**：
  - `V102` DDL 与 `seed_demo_data.py` 写入成功（10 库 + ES 16 条房源）；`alice`（53 权限）与 `cashier` 均通过 `billing:utility-tariff:manage`（`4061`）鉴权。
  - **租金与水电规则 API**：`GET /billing/rent-rules` 返回 3 条、`RENT-OFFICE-Q` 试算（8 期 / 总应收 `283200.00` / 免租抵扣 `12000.00` / 滞纳金 `60.00`）、新增/重码 `409`/CAS `v0→v1`/陈旧 `409`；`GET /utility-tariffs` 返回 4 条（含正确中文 `tariffName`）、阶梯水价（`100→120` + 3% 损耗 = `20.6 m³` → `78.80`）、峰平谷电价（`100/200/50` + 5% 损耗 = `367.5 kWh` → `334.95`）、表底倒走 `400 INVALID_METER_READING`。
  - **预挂网定标与角标清除（`e026fae5` 补跑实测）**：`PRE-988003-5424` 定标 `INCUMBENT` 后 `agreement.prelisting.closed.v1` 经 Outbox（`PUBLISHED`, `retry_count=0`）→ RabbitMQ → `alop-search.prelisting-closed` 与 `alop-asset.prelisting-closed` 双 `PROCESSED`；ES `100:9001` 与 `resource_listing_profile` `9001` 均清除 `prelisted` 且完整保留 `coverUrl`；`create-draft` 幂等生成 `AGR-REN-PRE-988003-5424`（`RENEWAL` / `DRAFT` / `268800.00` / 押金 `22400.00`）；`AWARDED` 后撤回拦截 `409 PRELIST_NOT_OPEN`。
  - **浏览器 E2E（`5173` / `5174`）**：管理端「租金与水电规则中心」渲染 3 套租金模板、试算 `¥283,200.00`、4 套水电方案与试算明细 `¥20.40`，合同台账可见 `AGR-REN-PRE-988003-5424`，`988003` 押金抽屉显示「已出款结清 v2」并隐藏出款表单；用户端 `9001`（`APT-A802`）实景封面图正常且已清除琥珀金「即将可租」角标，双端均 `0` JS 报错。

---

## 0.0a 2026-12-27 交付（定标一键生成新合同草稿 + 撤回/定标清除「即将可租」角标）

- **定标后一键生成新租户合同草稿（`alop-agreement`）**：
  - `AgreementRenewalAndHandoverService.createDraftFromAwardedPrelisting` 与 `POST /api/admin/v1/agreements/{agreementId}/prelisting/create-draft`（`@RequirePermission("agreement:create")`，强类型零 `Map`）校验 `AWARDED` 状态后按 `AGR-REN-{listingNo}` 幂等创建 `DRAFT` 合同（原租户中标为 `RENEWAL`、新租户中标为 `LEASE`），起租日衔接 `available_from_date`（到期日次日）、总额 = `月租 × 租期`、默认 2 个月押金，并同步写入 `agreement_item` 关联房源 `resource_unit_id` 及 `audit_log`（`PRELISTING_DRAFT_CREATED`）。
- **`PRE_LISTED` 撤回 / 定标 → `agreement.prelisting.closed.v1` → 清除 ES 与用户端「即将可租」角标**：
  - `alop-agreement` 新增 `cancelPrelisting` 与 `POST /api/admin/v1/agreements/{agreementId}/prelisting/cancel`（CAS `version` 更新为 `CANCELLED` 并撤回未定标出价），且 `awardBid` 与 `cancelPrelisting` 均同事务写入 `agreement.prelisting.closed.v1` 至 `mq_outbox`。
  - `alop-search` 订阅 `alop-search.prelisting-closed` 队列（Inbox 幂等），调用 `ElasticsearchListingIndexGateway.clearPrelisted` 局部置空 `prelisted=false` / `prelistingNo=null` / `availableFromDate=null` / `incumbentCanBid=false`（完整保留 `coverUrl` 与经纬度）；`alop-asset` 新增 `PrelistingClosedConsumer` 订阅 `alop-asset.prelisting-closed`（带 `@Qualifier`），重置 `resource_listing_profile.prelisted=0` 并递增 `data_version`。
- **管理端交互打磨（`alop-admin-web`）**：
  - `RenewalPrelistDrawer.tsx` 新增「撤回预挂网」按钮与 `AWARDED` 状态下的「一键生成新合同草稿」操作卡（回显合同编号、类型、租期、总额与押金并自动刷新台账）。
  - `DepositSettlementDrawer.tsx` 在押金账户状态为 `CLOSED` 时隐藏「生成出款单」表单并展示已结清提示。
- **验证与说明**：
  - Maven `20/20` 模块 `BUILD SUCCESS`：`alop-agreement-server` **70/70 PASS**、`alop-asset-server` **32/32 PASS**、`alop-search-server` **18/18 PASS**；`alop-admin-web` 构建通过（`9.07s`）；`SPEC_EXIT=0`、零相对导入、零无类型 `Map`。
  - 因宿主重启后 Docker Desktop 暂未启动，待启动 Docker Desktop 后可一键重建 `alop-agreement`/`alop-search`/`alop-asset` 并补跑实时 MQ/ES 与浏览器 E2E。

---

## 0.0a 2026-12-27 交付（预挂网事件异步投影「即将可租」与出款状态回写财务闭环）

- **Loop A — `agreement.prelisting.published.v1` → RabbitMQ → `alop-search` (ES) + `alop-asset` → 用户端「即将可租」角标**：
  - `alop-search` 扩展 `ListingSearchDocument`（`prelisted`、`prelistingNo`、`availableFromDate`、`prelistAskingRent`、`incumbentCanBid`，保留向后兼容构造器），在 `SearchMessagingConfiguration` / `SearchProjectionConsumer` 订阅 `agreement.prelisting.published.v1`（`alop-search.prelisting-published` 队列 + `JdbcInboxDeduplicator` 幂等），经 `ElasticsearchListingIndexGateway.markPrelisted` 执行 ES **局部 `_update` 更新**（实测 `100:9001` 更新成功且完整保留 `coverUrl`）。
  - `alop-asset` 新增扩展迁移 `V105__resource_prelisting_projection.sql`（同步至 `scripts/start_local_stack.py`），启用 `ALOP_ASSET_CONSUMER_ENABLED=true` 并新增 `PrelistingPublishedConsumer`（修复 `AssetMessagingConfiguration` 双队列 / 双 `TopicExchange` 缺失 `@Qualifier` 导致 Spring Boot 3.5 启动冲突），经 `PreparedStatement` 同事务更新 `resource_listing_profile`；`ResourceCatalogSupport` 透出预挂网字段至 `/api/app/v1/public/resources/**`。
  - `alop-miniapp` `PropertyCard.vue` 与 `pages/resource/detail.vue` 新增琥珀金「**即将可租 · MM-DD起**」角标、「**原租户可竞租**」标签及预挂网单号/起租日提示条。
  - `scripts/seed_demo_data.py` 补充 `alop_agreement.agreement_item` `988103`（绑定 `988003 → 9001`）。
- **Loop B — `alop-payment` `DEPOSIT_REFUND` 审批/出款结果 → `alop-finance` 状态回写**：
  - `alop-payment` 新增 `DepositWithdrawSyncPort` 与 `HttpDepositWithdrawSyncAdapter`，在 `WithdrawOrderService`（`approveAndDispatch`、`reconcileUnknown`、`confirmUserReceipt`）中仅对 `DEPOSIT_REFUND` 出款单推送状态至 `alop-finance` `POST /internal/v1/security-deposits/withdraw-status`（使用 `InternalTokenVerifier.HEADER_NAME` = `X-Internal-Token`；失败仅记日志不回滚外部真实出款结果）。
  - `alop-finance` 在 `FinanceInternalController` 增加强类型 fail-closed（`503`/`403`）接收端点，`FinanceEnterpriseService.applyDepositWithdrawStatus` 按 `WD-CB-{withdrawNo}-{status}` 幂等键写 `security_deposit_transaction`（`REFUND_CONFIRMED` / `REFUND_FAILED` / `REFUND_PROCESSING` / `REFUND_UNKNOWN`）并推动账户状态至 `CLOSED` / `REFUND_FAILED` / `REFUNDING`，同步写 `audit_log`。
  - 管理端 `DepositSettlementDrawer.tsx` 补齐「已结算待出款确认 / 出款成功回写 / 已出款结清 / 出款失败待重试」中文标签；`docker-compose.local.yml` 为 `alop-payment` 增加 `ALOP_FINANCE_INTERNAL_BASE_URL`、为 `alop-asset` 开启 `ALOP_ASSET_CONSUMER_ENABLED=true`。
- **验证与回归**：
  - 单测：`alop-search-server` **18/18 PASS**、`alop-asset-server` **32/32 PASS**、`alop-finance-server` 与 `alop-payment-server` 全部通过（含 `SearchPrelistingConsumerTest`、`PrelistingPublishedConsumerTest`、`FinanceDepositWithdrawCallbackTest`）。
  - 前端构建：`alop-admin-web`（`10.15s`）、`alop-miniapp` `build:h5` 与 `build:mp-weixin` 均通过；`SPEC_EXIT=0`、零相对导入、零无类型 `Map`。
  - 实时全链路 E2E：`evt-prelist-e2e-9001-v1` 经 Outbox → RabbitMQ → `alop_search.mq_inbox` / `alop_asset.mq_inbox` 双双 `PROCESSED`，ES `100:9001` 与公开接口 `9001` 均返回 `prelisted=true`、`2027-01-01`、`coverUrl` 未丢；`withdraw-status` 错 Token 拦截 `403`、`SUCCEEDED` 推进 `986003` 至 `CLOSED`（`v2`）、重放 `idempotentReplay=true`。
  - 浏览器 E2E：`5174` 房源列表卡片渲染「即将可租 · 01-01起」与「原租户可竞租」及实景封面图、详情页渲染预挂网提示条，`5173` 管理端抽屉展示「已出款结清（v2）」及「出款成功回写 ¥14,749.00（`BANK-RCPT-20261227-01`）」，零 JS 报错。

---

## 0.0a 2026-12-27 交付（押金退回出款桥接、退租验收抄表联动、到期前90天预挂网与原租户保留竞租闭环）

- **押金结算 → 一键生成 `alop-payment` `DEPOSIT_REFUND` 待复核出款单**：
  - `alop-finance` 新增 `FinancePaymentWithdrawPort` 与 `HttpFinancePaymentWithdrawAdapter`（镜像 `alop-ap` 内部 Token 鉴权 `POST /internal/payment/v1/withdraws`，严禁跨库直写；未配置 URL/Token 时 fail-closed 返回 `503`）。
  - `FinanceEnterpriseService.createDepositWithdrawOrder` 与 `POST /api/admin/v1/security-deposits/{agreementId}/create-withdraw`（`@RequirePermission("finance:deposit:refund")`，强类型零 `Map`）生成幂等出款单号 `WD-DEP-{agreementId}-V{version}`，并写入不可变 `audit_log`（`DEPOSIT_WITHDRAW_CREATED`）。
  - 修复 `docker-compose.local.yml` 中 `alop-finance` 缺失 `ALOP_PAYMENT_INTERNAL_BASE_URL` 与 `alop-payment` 缺失 `ALOP_INTERNAL_AUTH_TOKEN` 导致内部桥接 `503` 的问题。
  - 实时 E2E 验证：`988003` 扣除 `¥251.00` 并释放 `¥14,749.00` 后一键生成 `WD-DEP-988003-V1`（`DEPOSIT_REFUND` / `BANK_FALLBACK` / `PENDING_REVIEW`），幂等重试通过，`alop_payment.withdraw_order` 与管理端「支付与退款 → 提现 / 退押金审批工作台」实时可见。
- **退租验收抄表（水电燃气读数自动算费 → 一键带入押金扣款项）**：
  - 复用 `alop_agreement.handover_order` 与 `handover_item`（零重复建表），新增 `HandoverItemRowEntity` 与 `AgreementRenewalAndHandoverService` 验收接口（网关对齐路径 `/api/admin/v1/agreements/handovers/{handoverOrderId}/items`）。
  - 支持按 `unitPrice` 与 `beforeValue`/`afterValue` 自动算费 `amount = (after - before) × unitPrice`（表底倒走拦截 `400 INVALID_METER_READING`）；拆出独立 `DepositSettlementDrawer.tsx` 提供「录入抄表/损耗」与「一键带入扣款项」。
- **续租意向、到期前 90 天不续租预挂网与原租户保留竞租资格**：
  - 冻结基线外新增扩展迁移 `V102__renewal_and_prelisting_bidding.sql`（`prelisting_record`、`renewal_bidding_entry`，乐观锁 `version` CAS），同步至 `scripts/start_local_stack.py` 与 `scripts/seed_demo_data.py`（预置 `988903` `MOVE_OUT` 及水/电抄表明细）。
  - 严格强制业务红线：仅当合同处于**到期前 90 天内**（否则 `409 PRELIST_TOO_EARLY_BEFORE_90_DAYS`）且原租户登记**「暂不续租」**（否则 `409 RENEWAL_NOT_DECLINED`）时允许预挂网（`available_from_date = end_date + 1`），同事务经 `inLocalTransaction` 写入 `agreement.prelisting.published.v1` Outbox 事件（实测 `PUBLISHED`、`retry_count=0`）。
  - **原租户（`INCUMBENT`）在放弃续租触发预挂网后仍永久保留竞租资格**（`incumbent_can_bid = 1`），可与新意向租户（`PROSPECT`）同台竞价并支持 CAS 定标（`AWARDED` / `OUTBID`）。
  - 管理端新增 `RenewalPrelistDrawer.tsx`，用户端 `alop-miniapp/src/pages/agreement/detail.vue` 新增「续租意向与预挂网竞租」卡片（实测 `alice` 隔离与 `PRE-988003-5424` 竞租报价提交）。
- **验证与回归**：
  - 单测：`alop-agreement-server` **70/70 PASS**、`alop-finance-server` **33/33 PASS**（含 90 天窗口拦截、原租户竞租定标、IDOR 隔离、表底校验与出款桥接 `503` fail-closed）；**27/27 Maven Reactor 打包通过**。
  - 前端构建：`alop-admin-web`（`tsc --noEmit && vite build` `7.45s`）、`alop-miniapp` `build:h5` 与 `build:mp-weixin` 全部通过；零相对导入、零无类型 `Map`、`SPEC_EXIT=0`。
  - 双端浏览器 E2E（`5173` 管理端双抽屉 + 提现队列、`5174` 用户端合同详情页）：`0` JS 报错、`0` 登录后 4xx/5xx。

---

## 0.1 2026-12-26 最新交付（统一审批、动态 RBAC、前端性能与高德地图 `georegeo` 闭环）

- **本地 Compose 扩容与网关路由闭环（`fc851ed5`、`2852c634`）**：
  - `docker-compose.local.yml` 纳入 `alop-workflow`（`48104`）、`alop-agreement`（`48108`）、`alop-invoice`（`48113`）、`alop-infra`（`48103`），补齐 `application.yml` 与 `application-local.yml` 的 `/api/admin/v1/hr/leaves/**` 与 `/api/*/v1/geo/**` 路由。
  - `start_local_stack.py` 与 `seed_demo_data.py` 同步全部新库 DDL、13 项 `agreement:*`/`invoice:*` 权限（`4041–4053`）及演示数据。
  - 补齐用户端首页、合同、发票中文状态枚举映射。
- **管理端人员、菜单与权限中心（`8c738f30`）**：
  - 新增统一菜单权限配置 `alop-admin-web/src/config/navigation.ts`，侧边栏严格按登录用户权限码动态过滤（实测 `alice` 可见 14/14 项、`cashier` 动态过滤为 8/14 项）。
  - 升级 `RbacConsole.tsx` 支持自动加载「人员信息（增/改/停用/分配角色）」、「角色与授权（按模块树勾选权限）」、「菜单与权限矩阵」。
- **前端加载性能优化（`c51a34bb`）**：
  - `ListingDataDashboard.tsx` 改用 `echarts/core` 按需引入，`vendor-echarts` **`1,126.65 kB` → `527.57 kB`（-53.2%）**（gzip `378.32 kB` → `180.07 kB`）。
  - `nginx.local.conf` 与 `nginx-miniapp.local.conf` 开启 `gzip` 压缩（级别 6）与分级缓存（`/assets/*` `max-age=31536000, immutable`、`/index.html` `no-cache`）。
- **高德地图 Web Service v3 `georegeo` 基础设施闭环（`b24850ea`、`b30cb0c5`、`a2e1ecdc`、`dc4f72da`、`7cf48e58`、`d087c5d9`、`baea713a`、`80db3ef7`）**：
  - 后端收口于 `alop-infra`（`GeoCodingModels`、`AmapWebServiceGeoAdapter`、`GeoCodingService`、`TenantAwareGeoCredentialResolver`、`GeoV1Controller`），严格遵守 `GCJ-02` 坐标、强类型零 `Map`、无明文 Key。
  - 修复 mTLS `JAVA_TOOL_OPTIONS` 下外呼公网 HTTPS 的 `SSLHandshakeException`（显式挂载 JDK 默认 `cacerts` 信任库，保持严格 TLS 校验）。
  - 落地 `V100__tenant_geo_config.sql`（仅存 `credential_ref`），支持 **`PLATFORM_MANAGED`（默认）** 与 **`TENANT_DIRECT`（租户直连）** 双模式、全局共享缓存（命中不扣配额）、按租户月度限额及乐观锁 `version` CAS（`409` 冲突映射）。
  - 管理端接入 `GeoAddressResolver`（资产录入一键解析回填坐标/商圈）与 `TenantGeoConfigPanel`（通知与租户页配置模式/配额）；用户端接入 `regeo` 逆地理定位降级与房源详情页 **「高德导航 ›」**（H5 高德 URI / 小程序 `uni.openLocation`）。
  - 高德二期可视化（`207c56f0`、`68012660`、`47fe54e7`）：新增用户端 `pages/resource/map.vue`（联动 `userLat`/`userLng`/`maxDistanceMeters` 环形距离查询与价格气泡）、管理端数据大屏「资产地理分布图」（`echarts/core` `ScatterChart` 城市/商圈聚合与出租率），并按最小权限同步 `ALOP_AMAP_WEB_SERVICE_KEY` / `ALOP_AMAP_MONTHLY_QUOTA` 至 K8s 清单（`CHANGE_ME` 占位）。
  - 实测回归：未登录 `401`、跨租户 `403`、乐观锁 `v0→v1→v2` 与 `409` 冲突、真实高德 `OK → CACHE_HIT`、Flyway 21 服务版本唯一性（修复 `alop-infra` `V100→V101`，`52a259b1`）与双端浏览器 E2E 全部 PASS；全仓 **85/85 模块 976/976 单测 PASS**。
- **周边配套 POI、附近师傅派单推荐与部门多对多体系（`7756613e`、`a6a45996`、`aec71670`、`7a947963`）**：
  - `alop-infra` 接入高德 `/v3/place/around`（`subway`/`bus`/`mall`/`hospital`/`school`，**30 天全局共享缓存**），用户端 `detail.vue` 新增「周边配套（2km）」Tab 与一键高德导航（实测 `OK → CACHE_HIT`）。
  - `alop-operations` 新增 `NearbyTechnicianRecommender`（纯领域 `GCJ-02` Haversine 距离 + 在办工单 + 评分综合排序），管理端 `WorkOrderBillingDispatchPanel` 接入「附近师傅距离推荐」与一键「选中派单」。
  - 真实 MySQL 8.4 + RabbitMQ 3.13 + Redis 7 集成测试回归 `python scripts/verify_rabbit_mysql_docker.py` → **`IT_EXIT=0`**（12 类 IT 全部通过，容器零残留）。
  - 部门体系全链路打通：`alop-organization`（`48102`）纳入本地 Compose 与 `start_local_stack.py`/`seed_demo_data.py`，侧边栏更名为「部门与组织」并自动展开两级部门树 + 统计人数；新增扩展表 `V100__membership_department_rel.sql` 支持 **1 个主部门 + N 个兼职/副部门** 多对多绑定与跨部门筛选（`alop-organization-server` **12/12 PASS**、浏览器 E2E 零报错）。
- **部门树点击下钻成员、多部门 DataScope 联动与 `alop-infra` Redis 分布式地理缓存**：
  - 管理端 `OrganizationConsole.tsx` 新增部门树点击下钻成员明细卡片（联动 `GET /api/admin/v1/organizations/{orgId}/members` 与 `iamRbacApi.listUsers()`，区分「主部门 / 兼职」与岗位，实测点击「招商租赁部」与「财务结算部」零报错）。
  - `alop-organization` `OrganizationDataScopeService` 联动 `membership_department_rel`，在 `ORG_ONLY` / `ORG_AND_SUB` 下自动合并主部门与兼职部门及其子树（`alop-organization-server` **13/13 PASS**；实测 `alice` 对兼职部门 `6005` `allowed: true`、对其他部门 `6003` `allowed: false`）。
  - `alop-infra` 接入 `GeoCacheStore` + `RedisGeoCacheStore`（前缀 `alop:geo:v1:`，`geo`/`regeo` TTL `7d`、`poi` TTL `30d`，Redis 故障自动降级内存），补齐 `spring-boot-starter-data-redis`、Compose Redis 依赖与 K8s `SPRING_DATA_REDIS_PASSWORD`（`services.yaml` / `external-secrets.example.yaml` 全部 `CHANGE_ME` 占位，`11/11` YAML 校验通过，`alop-infra-server` **28/28 PASS**，实测 `OK → CACHE_HIT` 与 `redis-cli TTL=2592000`）。
- **本地 Compose 全量 22/22 后端微服务就绪（`30/30 healthy`）与全仓回归**：
  - 将最后 3 个未启动的后端服务 **`alop-tax`（`48110`）**、**`alop-file`（`48119`，直连 `rustfs:9000`）**、**`alop-integration`（`48120`）** 纳入 `docker-compose.local.yml` 与 `scripts/start_local_stack.py`（补齐 `alop_tax`/`alop_file`/`alop_integration` 建库初始化）。
  - **修复 `alop-integration` 启动故障**：`IntegrationServiceConfiguration` 补充注册 `MyBatisExternalProviderRepository` 与 `ProviderHealthProbeAdapter` Bean（此前 `InternalIntegrationStatusController` 启动报 `No qualifying bean`）；`alop-integration-server` **13/13 PASS**。
  - **网关冒烟与容器健康**：`TAX_UNAUTH 401 → AUTH 200`、`FILE_UNAUTH 401 → AUTH 200`、`INT_UNAUTH 401 → AUTH 403`（RBAC fail-closed）；本地栈 **`30/30 healthy`**（22 Java 服务 + 6 基础设施 + 2 前端）。
  - **全仓总回归**：**85/85 Maven 模块、`39` 个测试模块 `982/982 PASS`**（`FAIL=0`、`ERR=0`、`SKIP=0`）；`alop-miniapp` `build:h5` + `build:mp-weixin` 双端构建通过。
- **集成运维与文件中心、跨服务多部门 DataScope 与税率联动闭环**：
  - **管理端「集成与文件」**：新增 [integrationFile.ts](file:///d:/release/alop-cloud/alop-admin-web/src/api/integrationFile.ts) 与 [IntegrationFileConsole.tsx](file:///d:/release/alop-cloud/alop-admin-web/src/features/integration/IntegrationFileConsole.tsx)（接入 `alop-integration` 任务列表/重试/人工介入/解决/取消/导出/审计与 `alop-file` 初始化/RustFS 预签名/完成/绑定/扫描），补齐种子权限 `4054–4057`（`platform:integration:retry`、`audit:view`、`tax:rule:manage`、`tax:rule:publish`），`alice` 侧边栏扩容至 **15 项菜单 / 49 权限**。
  - **跨服务多部门 DataScope 真实链路**：`alop-iam` JWT 签发真实 `primaryOrgId` 与 `ORG_AND_SUB`（非管理员有主部门时）；为 `alop-asset` / `alop-crm` / `alop-billing` 接入 `ALOP_ORGANIZATION_BASE_URL` + `ALOP_INTERNAL_AUTH_TOKEN`、`org_id` 扩展列与强类型 `AssetDataScopeController` / `CrmDataScopeController` / `BillingDataScopeController`（真实 HTTP 调用 `alop-organization` 合并兼职部门）。实测 `alice`（`ALL`）见 `6002/6003/6005` 全量；`manager`（主 `6002` + 兼职 `6005`）返回 `allowedOrgs=[6002, 6005]` 并过滤掉 `6003`；Flyway 21 服务空库烟雾测试 PASS。
  - **税率规则与发票联动**：在 `alop_tax` 预置 6 类中国增值税税目与 **`ACTIVE`** 生效规则（租赁 `9%`、物业 `6%`、车位 `9%`、水 `3%`、电 `13%`、维修 `6%`，并修正 `TaxMapper.xml` 匹配状态为 `ACTIVE`），升级 `InvoiceTaxConsole.tsx` 自动加载台账与税目下拉选择；实测 6 项 `effective-rate` 精确返回，双页浏览器 E2E 零错误。
- **房源图库与多渠道挂网媒体闭环（一期 + 二期完整落地，RustFS 实测）**：
  - 对齐 `FileV1Controller` 签名（`sha256` 在 `initiate` 传入、`complete` 传 `scanResult` + `version`），实测 `alop-file` `initiate` → `presign-upload` → `complete` 全绿 `200 AVAILABLE`。
  - 新增 `V104__resource_and_listing_media.sql`（`resource_listing_profile` 扩展 `cover_file_id` / `cover_url` / `gallery_json`，并新建 `resource_media` 私有图库表 + `listing_media` 多渠道快照表）。
  - `alop-asset` 新增强类型 `AssetMediaMapper.{java,xml}`、`AssetMediaService` 与 `AssetMediaV1Controller`（CRUD / 拖拽排序 / 设为封面 / 多渠道发布 / 匿名公开接口 `/api/app/v1/public/resources/media`），`alop-search` `ListingSearchDocument` 与 ES 同步 `coverUrl`；`alop-gateway` 补充 `/api/app/v1/public/resources/media` 与 `/api/admin/v1/listings/**`（`40/40` 策略与路由测试 PASS）。
  - 本地 RustFS 创建 `alop-assets-private` 与公开读 `alop-listings-public` 双桶并上传实景图；管理端 `AssetDashboard` 集成 **`ResourceMediaStudio`**（直传 RustFS / URL 添加 / 拖拽排序 / 设封面 / 渠道发布）；用户端 `PropertyCard` 优先渲染 `coverUrl`，`detail.vue` 升级多图 `<swiper>` 轮播与「全部 / 实景 / 户型」切换；`alop-asset-server` **31/31**、`alop-search-server` **17/17**、双前端构建全部 PASS。
- **管理端全局防篡改水印、从零启动脚本同步与 983/983 总回归**：
  - `alop-organization` 新增本人只读接口 `GET /api/admin/v1/organizations/my-departments`（零越权），管理端接入 Ant Design `<Watermark>`（显示**部门 + 姓名 + 账号 + 日期**，字号 `14`、倾角 `-22°`、间距 `[160, 120]`、浅/深色自适应透明度 `0.09/0.095`，浏览器实测通过）。
  - `scripts/start_local_stack.py` 补齐 `V102`–`V104`（`alop_asset`）、`V100__crm_org_scope.sql`（`alop_crm`）、`V100`/`V101`（`alop_billing`）；`scripts/seed_demo_data.py` 补齐 `org_id` 部门归属、`resource_media`/`listing_media`、`cover_url` 与 ES `coverUrl`。
  - `OrganizationConsole` 新增「跨服务数据权限实时预览（资产 / 客户 / 账单）」卡片，联动 `GET /api/admin/v1/{assets,customers,bills}`；`map.vue` 补充 `coverUrl` 类型。
  - **全仓总回归**：**85/85 Maven 模块、`39` 个测试模块 `983/983 PASS`**（`FAIL=0`、`ERR=0`、`SKIP=0`）；双前端（`alop-admin-web`、`alop-miniapp` H5 + `mp-weixin`）构建全部通过。
- **房源图库 Outbox → MQ → `alop-search` 异步闭环与 K8s 上线就绪包核验（2026-12-27）**：
  - `alop-asset`：`AssetMediaService`（`publishToListing` / `setCover` / `reorder` / `softDelete`）在更新 `resource_listing_profile` 快照的**同一数据库事务**内通过 `AssetMediaMapper.findListingSyncSnapshot`（强类型 `ListingSyncSnapshotRowEntity`）读取最新 `cover_url` 与递增后的 `data_version`，并经 `JdbcOutboxStore` 原子写入 `asset.listing.published.v1` 至 `mq_outbox`（严格跳过 `OFFLINE` 房源，绝不复活下架房源）；`ListingProfileRowEntity` / `AssetMapper.xml` / `JdbcAssetRepository` 同步保留 `cover_url`，防止后续改价覆盖清空 ES 封面。
  - `alop-search`：`SearchProjectionMessageParser.parseListingEvent` 补传 `coverUrl` 至 21 参 `ListingSearchDocument`，依托 `external_gte` 单调版本幂等更新 ES 索引（零双写、零手工补 ES）。
  - 单测验证：`alop-asset-server` **31/31 PASS**、`alop-search-server` **17/17 PASS**（含 `mq_outbox` 断言 `coverUrl` 与 `OFFLINE` 防复活测试）；`spec/alop-v7.0/` 零改动（`SPEC_EXIT=0`），零无类型 `Map`。
  - **K8s 就绪包同步与静态校验**：`deployment/k8s/services.yaml` 为 `alop-file` 补齐 `ALOP_FILE_STORAGE_ENDPOINT`、`ALOP_FILE_STORAGE_ACCESS_KEY` / `ALOP_FILE_STORAGE_SECRET_KEY`（映射至 `ALOP_RUSTFS_*`）及 `ALOP_INTERNAL_AUTH_TOKEN`，为 `alop-integration` 补齐 `ALOP_INTERNAL_AUTH_TOKEN`；`external-secrets.example.yaml` 补充 `ALOP_MTLS_STORE_PASSWORD`、`SPRING_RABBITMQ_USERNAME`、`SPRING_RABBITMQ_PASSWORD`（全部 `CHANGE_ME` 占位）。Python YAML + Schema 核验 **`11` 文件 / `63` 文档全部通过**，`secrets.example.yaml` 零缺项，8 个目标核心服务引用秘钥在 ESO 模板 100% 覆盖。
  - **待 Docker Desktop 启动后补跑** → **已于 2026-12-27 全部完成实测**：
    - **真实 MySQL 8.4 + RabbitMQ 3.13 + Redis 7 集成回归**：`python scripts/verify_rabbit_mysql_docker.py` → **`47/47 PASS`**（12 类 IT 全部通过，容器零残留）。
    - **K8s `kubectl apply --dry-run=client`**：对本地集群校验全部 **59 个核心 K8s 对象全部通过**（`services.yaml` 42/42、`configmap-common.yaml`、`cronjobs.yaml`、`frontends.yaml`、`gateway-deployment.yaml`、`ingress.yaml`、`namespace.yaml`、`secrets.example.yaml`、`zipkin.yaml`；仅 `external-secrets.example.yaml` 与 `prometheus-alerts.yaml` 因本地集群未安装 ESO/Prometheus Operator CRD 提示缺少 CRD）。
    - **实测捕获并修复 `AssetMediaService` Spring Boot 事务 bug**：`SqlSessionFactoryBean` 下的 `openSession(false)` 默认 `autoCommit=true`，导致 `JdbcOutboxStore` 抛出 `Outbox operations require an explicit local transaction`（`HTTP 500`）。已为 `AssetMediaService` 增加 `inLocalTransaction` 本地 JDBC 事务封装（兼容 Spring 与独立 MyBatis），`alop-asset-server` **31/31 PASS**。
    - **本地全量 `alop-local-e2e`（`30/30 healthy`）实测闭环**：为 `alop-asset` 补齐 RabbitMQ 依赖与 `ALOP_OUTBOX_RELAY_ENABLED=true` 后实测切换房源 `9001` 封面并发布 `MINIAPP`：`mq_outbox` 写入 `asset.listing.published.v1`（`v5`/`v6` → `PUBLISHED`），3 秒内 ES `_doc/100:9001` 从 `v2` 自动刷新至 `v6` 的 `coverUrl`，恢复后 1 秒自动回到 `v8` 原封面（零双写、零手工补 ES）。
    - **跨服务 DataScope 实时预览 API 与浏览器双视角验收**：`alice`（`49` 权限）可见 `部门与组织` 预览卡片全部 `ALL`（资产 `20` 条 / 客户 `4` 条 / 账单 `4` 条，API 全量含 `[6002, 6003, 6005]`）；`manager`（`14` 权限）侧边栏正确隐藏 `部门与组织`（RBAC fail-closed），API 返回 `ORG_AND_SUB` / `allowedOrgIds=[6002, 6005]`（资产 `4` 条 / 客户 `3` 条，过滤掉 `6003`；账单 `403 TENANT_ACCESS_DENIED`）。
- **管理端权限门控去重与 DataScope 可视化打磨（2026-12-27）**：
  - [PermissionProvider.tsx](file:///d:/release/alop-cloud/alop-admin-web/src/permissions/PermissionProvider.tsx) 与 [App.tsx](file:///d:/release/alop-cloud/alop-admin-web/src/App.tsx)：合并登录/刷新时重复的 `GET /api/admin/v1/auth/me` 请求（**3 次 → 1 次**），并在权限加载完成后再渲染侧边栏与受控模块（同步计算 `resolvedTab`），彻底消除 `manager` 登录瞬间短暂挂载 `OrganizationConsole` 触发 `403` 的现象（浏览器实测登录及后续 `12/12` 请求全 `200`，零 `403`、零 JS 错误）。
  - [OrganizationConsole.tsx](file:///d:/release/alop-cloud/alop-admin-web/src/features/organization/OrganizationConsole.tsx)：将「新增部门 / 组织节点」与「新建房源管理团队」重构为对称双列排布（消除左侧空白），跨服务 DataScope 预览卡片补齐「命中部门」标签（`alice` 三卡均展示 `#6002`、`#6003`、`#6005`）与清晰的无权限提示。
  - [AssetDashboard.tsx](file:///d:/release/alop-cloud/alop-admin-web/src/features/asset/AssetDashboard.tsx)：顶部新增只读「当前资产数据权限域」状态条，`manager` 登录后直接可见 `ORG_AND_SUB · 授权部门（含兼职）：#6002 / #6005 · 可见楼栋资产 4 栋`。
  - 构建校验：`alop-admin-web` `tsc --noEmit && vite build` 通过（`8.82s`），`src/` 零跨目录相对导入。
- **跨控制台 DataScope 可视化、启动模板 Outbox→ES 对齐与发版前总回归（2026-12-27）**：
  - 新增通用只读组件 [DataScopeStrip.tsx](file:///d:/release/alop-cloud/alop-admin-web/src/components/DataScopeStrip.tsx)，接入 `AssetDashboard`（含新增 **`楼栋（部门域）`** 独立视图与部门筛选下拉）、`CrmReservationConsole` 与 `FinanceConsole`；浏览器实测 `manager` 在 `楼栋（部门域）` 仅见 `#6002`/`#6005`（4 栋，筛 `#6005` 得 2 栋）、`CRM 与预订` 见 `3 位`、`alice` 在 `账单与核销` 见 `ALL 4 张`，JS/HTTP 错误均为 `0`。
  - 启动模板与 K8s 对齐：[docker-compose.full.yml](file:///d:/release/alop-cloud/deployment/docker-compose/docker-compose.full.yml) 为 `alop-asset`/`alop-search` 补齐 `rabbitmq` 健康依赖，[services.yaml](file:///d:/release/alop-cloud/deployment/k8s/services.yaml) 为 `alop-search` 显式补齐 `ALOP_SEARCH_ES_ENABLED`/`BASE_URL`/`INDEX_ALIAS`（`kubectl apply --dry-run=client` **42/42 OK**），[start_local_stack.py](file:///d:/release/alop-cloud/scripts/start_local_stack.py) 支持自动追加 `--env-file deployment/docker-compose/.env`。
  - **发版前总回归**：**85/85 Maven 模块 `BUILD SUCCESS`，39 测试模块 `983/983 PASS`**（`FAIL=0`、`ERR=0`、`SKIP=0`，`02:05 min`）；双前端（`alop-admin-web` `10.54s`、`alop-miniapp` `build:h5` & `build:mp-weixin`）全部通过，零跨目录相对导入。已产出阶段性发版说明 [RELEASE-NOTES-2026-12-27.md](file:///d:/release/alop-cloud/docs/project-management/RELEASE-NOTES-2026-12-27.md)。
- **退租退押金全链路深度打磨与真实现场问题修复（2026-12-27）**：
  - **补齐缺失数据库表与权限**：本地 `alop_finance` 应用冻结基线 `V2__refund_amount_reservation.sql` 与 `V3__security_deposit_unidentified_collection.sql`（修复 `security_deposit_account` 表缺失）；`alop_agreement` 应用 `integration/V1__init.sql`（消除 `mq_outbox` 每 2 秒 WARN）；`alop_iam` 补齐 `finance:deposit:view/settle/refund`（`4058–4060`）并同步至 `scripts/start_local_stack.py`（补齐完整 `alop_finance` 建库）与 `scripts/seed_demo_data.py`（新增 `988003 EFFECTIVE` 退租演示合同、`986001`/`986003` 押金账户与 `988901` 交接单）。
  - **后端服务修复**：`alop-agreement`（**69/69 PASS**）新增强类型 `GET /api/admin/v1/agreements`、对齐状态机支持 `EFFECTIVE`/`EXPIRING` → `TERMINATING`、补充 `inLocalTransaction` 本地事务封装、补齐 `findAgreement` 与 `AppAgreementV1Controller.getMyAgreement` 全字段（总额/押金/租期），并在 `docker-compose.local.yml` 接通 `alop-finance` fail-closed `close-readiness` 门禁与 Outbox Relay；`alop-finance`（**31/31 PASS**）新增 `GET /api/admin/v1/security-deposits/{agreementId}/transactions`、区分 `INSUFFICIENT_DEPOSIT_BALANCE`（`409`）、结算写入不可变 `audit_log`（`DEPOSIT_SETTLED`）并补齐 `inLocalTransaction`。
  - **双前端打磨**：`AgreementConsole.tsx` 升级为完整「合同台账 + 发起退租 + 押金托管与退租结算抽屉（多笔抵扣/实时预计退还/流水明细）+ 关闭合同门禁」工作台；`WithdrawApprovalPanel.tsx` 状态标签全部中文化；`alop-miniapp` `agreement/detail.vue`、`handover/detail.vue`、`wallet/index.vue` 中文化状态并按生命周期显隐按钮、修复交接单参数提示、实现点击「申请退押金」自动预填 `12000`。
  - **端到端实测通过**：API 实测 `988003` 退租 → 超额扣款 `409 INSUFFICIENT_DEPOSIT_BALANCE` → 扣 `¥500`/退 `¥14,500` + `audit_log` → `close` 被 `alop-finance` 门禁实时拦截（`OPEN_CRITICAL_RECONCILIATION_EXCEPTIONS`），随后恢复演示数据；管理端与用户端浏览器 E2E 全部 PASS（零 JS 错误）。

---

## 0. 最新架构治理与 P0/P1/P2 收口（已完成并推送）

- **P0 生产就绪（4/4）**：
  - Flyway 扩展 DDL 自动迁移路径（`alop-payment`/`alop-operations`/`alop-asset`/`alop-invoice`），修复 `alop-payment` 重复 `V100` → `V101__withdraw_order.sql`
  - 空库烟雾测试 [verify_empty_db_extensions_smoke.py](file:///d:/release/alop-cloud/scripts/verify_empty_db_extensions_smoke.py)（21 服务版本唯一 + 9/9 空库迁移成功）
  - CI 工作流 [ci.yml](file:///d:/release/alop-cloud/.github/workflows/ci.yml)（强制 `mvn clean test` + `mvn clean package` + 双前端构建）
  - K8s [cronjobs.yaml](file:///d:/release/alop-cloud/deployment/k8s/cronjobs.yaml)、5 条核心 Prometheus 告警（[prometheus-alerts.yaml](file:///d:/release/alop-cloud/deployment/k8s/prometheus-alerts.yaml)）与 External Secrets / Vault 模板（[external-secrets.example.yaml](file:///d:/release/alop-cloud/deployment/k8s/external-secrets.example.yaml)）
- **P1 资金安全与解耦（4/4）**：
  - `alop-agreement` 强制接入 fail-closed `close-readiness` 门禁 + `alop-payment` `UNKNOWN` 提现单定时查单任务（`544ba39`）
  - `SensitiveAccountCrypto` AES-256-GCM 随机 IV 信封加密工具（`a284cca`）
  - 对账游标分页查询（`listChannelStatementItemsAfterId` / `listCollectionsAfterId`）与 `alop-operations` 事务型 Outbox 事件（`7febd19`）
- **P2 性能与体验（3/3）**：
  - `alop-admin-web` `React.lazy` + Vite `manualChunks` 拆包，入口主包 **`2,483.33 kB` → `20.04 kB`（-99.2%）**（`0184ab2`）
  - App 端师傅工作台接入 `uni.chooseImage` 拍照/选图（`7febd19`）
  - 一键幂等演示种子脚本 [seed_local_demo_data.py](file:///d:/release/alop-cloud/scripts/seed_local_demo_data.py)（已写入租户 `100` 演示数据）
- **对象存储迁移**：全仓 **MinIO → RustFS**（S3 兼容，`430b900`），本地 Compose 端口 `49000` / `49001`。
- **管理端 E2E 稳定性与交互收口（已完成并推送）**：
  - `WithdrawOrderService.approveAndDispatch` 遇 fail-closed `503`/本地校验异常时自动回滚至原状态（`f94354a7`）
  - 全站 15 个控制台/面板统一收口 `<AntApp>` + `AntApp.useApp()`，消除 React 19 下静态 `message.*` 不弹出问题（`f94354a7`、`c34ff2f7`）
  - 全局 `401` 事件拦截（`alop:unauthorized`）自动跳回登录页与 `handleLogout()` 异常加固（`54d1c2c4`）
  - 新增 `LazyChunkErrorBoundary`，旧标签页点击失效懒加载模块时提示一键刷新（`87d52334`）
  - `seed_local_demo_data.py` 补齐 `reconciliation:handle`、`payment:refund:approve` 与 8 条 `ap:*`/`owner:*` 权限（`f94354a7`、`4fe1884c`）
  - 新增 K8s 新手指南 [K8S-BEGINNER-GUIDE.md](file:///d:/release/alop-cloud/docs/operations/K8S-BEGINNER-GUIDE.md) 并通过 `9/11` 核心清单客户端 `dry-run` 校验（`c34ff2f7`）
  - `docker-compose.local.yml` 接入 `alop-ap`（`48114`）与 `alop-owner-settlement`（`48115`），网关全链路联调通过（`64033c58`）

---

## 1. 测试与构建基线

| 校验项 | 命令 | 结果 |
| --- | --- | --- |
| **全仓 85 模块后端单元测试** | `mvn -f backend/pom.xml test -Dmaven.compiler.useIncrementalCompilation=false -B` | **983 / 983 PASS**（`FAIL=0`、`ERR=0`、`SKIP=0`） |
| **MySQL 8.4 + RabbitMQ 3.13 + Redis 7 集成测试** | `python scripts/verify_rabbit_mysql_docker.py` | **12 类 IT / 47 / 47 PASS**（一次性容器自动清理） |
| **`alop-gateway` 路由与安全测试** | `mvn -f backend/pom.xml package -pl "alop-gateway" -am -B` | **40 / 40 PASS** |
| **管理端构建与别名校验** | `npm --prefix alop-admin-web run build` | **PASS**（零跨目录相对导入） |
| **App 端构建（H5 + 微信小程序）** | `npm --prefix alop-miniapp run build:h5` / `build:mp-weixin` | **PASS**（零跨目录相对导入） |
| **本地 Elasticsearch 8.15.3** | `http://127.0.0.1:49200`（别名 `alop_listing_read` → `alop_listing_v1`） | **`healthy`**（已验证文档索引与查询） |

---

## 2. 本轮已交付核心能力

1. **搜索与公开房源浏览（`alop-asset` + `alop-search` + `alop-miniapp`）**
   - 免登录房源浏览、多城市筛选、定位与距离区间检索（`1000m–2000m`）、Outbox + MQ + Elasticsearch `external_gte` 逻辑下架一致性。
   - 房源证书与归属单位台账（`V102__asset_certificate_and_ownership.sql`）。
   - 房源数据大屏 Phase 1（ES 单次 `aggs` 聚合 + `echarts` 五图联动与全屏深/浅模式）。
2. **多租户收款与诺诺电子发票（`alop-payment` + `alop-invoice`）**
   - `TENANT_DIRECT` 租户独立直连商户回调隔离（fail-closed，禁止跨租户/平台秘钥回退）。
   - 诺诺开放平台多租户电票适配（`ISV_OAUTH` + `TENANT_DIRECT`、超时返回 `UNKNOWN`、回调验签路由）。
3. **五层零容差对账中心 Phase 1–3（`alop-finance` + `alop-admin-web`）**
   - L1/L2 零容差（`>= 0.01` RMB 判 `AMOUNT_MISMATCH` / `CRITICAL`）、`23:55–00:05` 跨日缓冲（`PENDING_NEXT_DAY`）、必填备注处置审计。
   - L3（收款 ↔ 核销）、L4（核销 ↔ 诺诺额度）、L5（双分录 `SUM(DEBIT) == SUM(CREDIT)`）、合同 `CLOSED` 内部门禁。
   - 微信/支付宝官方账单下载适配器（`TENANT_DIRECT` `credential_ref` 隔离）与 RustFS（S3 兼容）原始账单 SHA-256 归档。
   - T+1 `withdraw_order` 出款单零容差对账与滞留 `UNKNOWN` 告警。
4. **报修工单免费/付费与外部接单（`alop-operations` + `alop-admin-web` + `alop-miniapp`）**
   - `work_order_charge`（`FREE` / `PAID`、材料/人工费、报价确认后转 `BILLED`）与 `work_order_dispatch`（定向派单 / 脱敏抢单池、乐观锁 CAS 防并发抢单、GPS 到场打卡、维修前后附件与 30 天质保）。
   - App 端用户工单详情（费用判定、确认报价并去支付、前后照片查看）与外部师傅接单工作台（`pages/workorder/technician`）。
5. **合规退押金与真实 `withdraw_order` 出款链路（`alop-payment` + `alop-ap` + `alop-miniapp` + `alop-admin-web`）**
   - 严守无支付牌照红线（不做储值资金池）：原路退押金/多收款 + 超期实名银行卡降级。
   - `WechatV3TransferBillAdapter`（`/v3/fund-app/mch-transfer/transfer-bills`、`WAIT_USER_CONFIRM`）与 `AlipayUniTransferAdapter`（`alipay.fund.trans.uni.transfer`），无真实证书时保持 fail-closed `503`。
   - `UNKNOWN` 禁止盲目重试与 `reconcileUnknown` 查单恢复；大额（`>= ¥5,000`）与 `BANK_FALLBACK` 自动进入 `PENDING_REVIEW` 双人复核。
   - `alop-ap` → `alop-payment` 内部 HTTP 桥接（无跨库读写）；管理端「提现 / 退押金审批工作台」闭环复核与查单操作。

---

## 3. 本地 Compose 全链路网关健康状态

`alop-local-e2e` 环境已拉起并验证通过（`alop-gateway` `48080`）：
- `alop-payment`（`48111`）：`healthy`（已建 `withdraw_order`，503 回滚已实测）
- `alop-finance`（`48112`）：`healthy`（已修复 `financeInternalController` 同名 Bean 冲突，23 张表就绪）
- `alop-ap`（`48114`）：`healthy`（`/api/admin/v1/suppliers`、`payables` → `200`；`create-withdraw` 未配内部令牌时 fail-closed `503`）
- `alop-owner-settlement`（`48115`）：`healthy`（`/api/admin/v1/property-owners` → `200`）
- `alop-operations`（`48117`）：`healthy`（17 张表就绪，含 `work_order_charge`、`work_order_dispatch`）
- `alop-search`（`48118`）+ `elasticsearch`（`49200`）：`healthy`
- `rustfs`（`49000` / `49001`）：`healthy`
- `alop-admin-web`（`5173`）+ `alop-miniapp-h5`（`5174`）：`healthy`（浏览器 E2E 实测通过）
- 网关路由实测：`/api/app/v1/public/resources/cities` → `200`；`/api/app/v1/withdraws/me`、`/api/admin/v1/withdraws`、`/api/admin/v1/reconciliation/overview`、`/api/app/v1/technician/dispatches/pool`、`/api/app/v1/work-orders/me`、`/api/admin/v1/search/listings/dashboard` → 均正确转发并受 JWT 保护（`401`），零 `404`。

---

## 4. 生产上线前外部必做门禁

1. 通过 SealedSecrets / External Secrets Operator 替换全部占位秘钥，并接入真实微信 V3 商户证书、支付宝私钥、诺诺 OAuth 凭据与 RustFS 存储端点。
2. 使用微信开发者工具对 `alop-miniapp/dist/build/mp-weixin` 完成真机联调。
3. 在目标 K8s 集群执行部署、mTLS 证书轮换、全链路压测与告警联动演练。
