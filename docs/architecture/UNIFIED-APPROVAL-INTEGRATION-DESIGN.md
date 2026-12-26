# 统一审批接入设计方案（业务数据与审批数据严格分离）

> **约束前提**：严禁修改冻结基线 `spec/alop-v7.0/`；所有业务数据归属原业务域数据库，所有审批实例/任务/意见归属 `alop_workflow` 数据库；跨域调用仅传 `CompactWorkflowVariables` 5 个路由字段（`tenantId`、`businessId`、`amountLevel`、`discountLevel`、`creditLevel`），严禁把合同全文、PII 或大对象 JSON 塞进工作流引擎。

## 一、统一流程键矩阵（`WorkflowApprovalService.ALLOWED_PROCESS_KEYS`）

| 场景 | 业务域服务 | `processKey` | `businessType` | 路由等级变量（精简） | 强约束 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 合同审批 | `alop-agreement` | `agreement-approval` | `AGREEMENT` | `amountLevel`, `discountLevel`, `creditLevel` | 审批通过前严禁签署（`SIGNED`）；记录 `workflowInstanceId` |
| 员工请假审批 | 新增轻量扩展表 `hr_leave_request` | `hr-leave-approval` | `HR_LEAVE` | `amountLevel`（请假天数等级：`SHORT`/`LONG`） | 请假数据与审批数据严格分离；支持撤回/驳回 |
| 报修报价复核 | `alop-operations` | `work-order-quote-approval` | `WORK_ORDER_CHARGE` | `amountLevel`（报价金额等级） | 内部审核通过后才允许推送用户端 `confirm-quote` |
| 大额提现双人复核 | `alop-payment` | `withdraw-dual-approval` | `WITHDRAW_ORDER` | `amountLevel`（`HIGH` ≥ 阈值） | **强制双人复核**：`approverId != applicantUserId && approverId != starterId` |
| 退租结算 | `alop-finance` | `lease-settlement-approval` | `LEASE_SETTLEMENT` | `amountLevel`（押金抵扣/退还金额等级） | 审批通过后释放退款额度并触发原路退回或 `withdraw_order` |

## 二、内部交互契约（`WorkflowInternalController`）

全部端点采用 `InternalTokenVerifier` **fail-closed** 鉴权（未配置返回 `503`，令牌无效返回 `403`），响应统一使用 `ApiEnvelope<T>`：

- `POST /internal/workflow/v1/instances` — 业务域发起审批实例，返回 `StartResult(instance, initialTask)`
- `GET /internal/workflow/v1/instances?tenantId=&businessType=&businessId=` — 查询审批实例状态
- `POST /internal/workflow/v1/tasks/{taskId}/complete` — 完成审批任务（`APPROVED` / `REJECTED`），乐观锁 `version` 校验

## 三、分阶段落地清单

- **Phase 1（已完成）**：
  - `WorkflowApprovalService.ALLOWED_PROCESS_KEYS` 扩展 4 个新流程键（共 14 个）
  - 新增 `WorkflowInternalController`（强类型 DTO + fail-closed token 鉴权）
  - 编写设计文档与 `WorkflowInternalControllerTest` 单测验证
- **Phase 2（下一步）**：
  - 在 `alop-agreement` / `alop-payment` / `alop-operations` / `alop-finance` 接入 `WorkflowClientPort`（Outbox + 幂等补偿，防止审批服务短暂重启丢单）
  - `alop-payment` 大额提现双人复核（超过阈值强制走 `withdraw-dual-approval`）
  - 新增 `hr_leave_request` 扩展表（`V100__hr_leave_request.sql`）与 CRUD + 审批联动接口
- **Phase 3**：
  - 将 `alop-workflow` 与 `alop-agreement` 纳入本地 Compose 栈
  - 在 `alop-admin-web` 增加「统一审批待办中心」（聚合 5 类待办，点击详情按 `businessType` + `businessId` 反查业务域实时真源）
