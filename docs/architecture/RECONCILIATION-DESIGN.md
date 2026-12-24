# ALOP Cloud 五层对账功能设计方案

> 状态：已评审待实施（Phase 1 就绪）  
> 适用范围：`alop-finance`、`alop-payment`、`alop-invoice`（诺诺）、`alop-agreement`、`alop-admin-web`  
> 约束前提：严格遵循 `MASTER-SPEC-V7.0` 红线——**人民币零容差（`|channelAmount - localAmount| >= 0.01` 即判不平）**、差异必须形成 `ReconciliationException`、严禁直接 SQL 修改历史金额“修平”

---

## 1. 多租户对账隔离模型

对账批次按 **`(tenant_id, channel, merchant_id, bill_date)`** 唯一隔离（复用现有 [ReconciliationPolicy.java](../../backend/alop-finance/alop-finance-server/src/main/java/com/company/alop/finance/domain/policy/ReconciliationPolicy.java)）：

| 收款/开票模式 | 对账单来源 | 拆账方式 |
| --- | --- | --- |
| **`TENANT_DIRECT`（租户直连）** | 按该租户 `TenantPaymentMerchant.credential_ref` 独立拉取微信/支付宝 T+1 对账单（或管理端手动上传 CSV/Excel） | 直接落入该租户自己的 `reconciliation_batch` |
| **`PLATFORM_MANAGED`（平台代收）** | 平台统一拉取渠道总账单 | 按全局唯一 `paymentNo` 反查 `PaymentOrder.tenant_id`，拆分到各租户明细，互不可见 |
| **诺诺发票对账** | 按 `(tenant_id, saler_tax_num, bill_date)` 拉取开票/红冲流水 | 与 `Allocation` / `Invoice` / `RedFlush` 精确核对 |

---

## 2. 五层全链路对账体系

```text
L1  渠道对账单（微信/支付宝/银行）  ↔  PaymentTransaction / RefundTransaction   [资金实收层]
L2  PaymentTransaction (SUCCESS)    ↔  Collection（收款单）                     [防 MQ 漏单/重复]
L3  Collection                      ↔  Allocation / Receivable（核销与应收）    [防多收漏挂预收/少付误结清]
L4  Eligible Allocation             ↔  Invoice / RedFlush（诺诺发票/红票）       [防超额开票/红冲未恢复额度]
L5  业务财务事实                      ↔  Ledger（双分录总账）                     [SUM(DEBIT) == SUM(CREDIT)]
```

---

## 3. T+1 自动化流水线与批次状态机

```text
每日定时任务（09:30，支持管理端手动补拉/重跑）
  └─ PENDING → FETCHING（拉取并留存原始账单文件哈希/MinIO）
       → MATCHING（流式分片核对，不一次性拉全量入内存）
       → MATCHED（全平，放行关联业务关闭检查）
       或 EXCEPTION（生成 ReconciliationException 明细）
       → 人工/自动处置全部闭环 → CLOSED
```

### 跨日缓冲机制（减少假差异）
对 23:55–00:05 产生的 `LOCAL_ONLY` / `CHANNEL_ONLY` 标记为 `PENDING_NEXT_DAY`，在 T+2 批次自动二次复核；连续两日仍不一致才升级为正式异常。

---

## 4. 差异分类与合规处置（禁止 SQL 改历史金额）

| 差异类型 | 典型原因 | 合规处置路径 |
| --- | --- | --- |
| `CHANNEL_ONLY`（长款/掉单） | 渠道扣款成功但回调丢失或未创建本地流水 | 反查 `PaymentOrder` → 补发 `Collection` 核销，或挂待认领池/原路退款 |
| `LOCAL_ONLY`（短款） | 本地状态异常或跨日延迟清算 | 先调 `PaymentProviderQueryPort` 查渠道真态；确系未付则走关单/冲销，严禁 `DELETE` 流水 |
| `AMOUNT_MISMATCH`（金额不符） | 精度/部分退款/手续费混入/篡改 | 标记 **`CRITICAL`** 异常并**阻塞关联 `Agreement` 进入 `CLOSED`**；人工审批后生成独立 `Adjustment` / `Refund` 调整单，留存审计链 |
| `BOTH_MISSING` | 索引或业务关联缺失 | 触发告警与人工核查 `IntegrationTask` |

---

## 5. 管理端「对账中心」UI 与告警

1. **概览条**：昨日批次状态、总笔数、匹配率、待处理异常数（`CRITICAL` 高亮）。
2. **批次台账**：按日期 / 租户商户号 / 渠道筛选，支持一键重跑与手动导入账单。
3. **差异处置抽屉**：左右对比“渠道记录 vs 本地记录”（差额精确到分标红），提供受权限控制的动作按钮（`重查渠道`、`标记跨日复核`、`发起补单/调整申请`、`结案归档`），强制填写备注留痕。
4. **告警联动**：存在 `CRITICAL` 差异或 T+1 12:00 仍未完成对账时，经 `alop-notification` 推送财务负责人。

---

## 6. 分阶段实施路线

1. **Phase 1（核心闭环）**：完善 `alop-finance` 的 `ReconciliationBatch` / `ReconciliationException` MyBatis XML 仓储与状态机、T+1 核对用例（L1 + L2 零容差比对）及管理端 API（导入、执行、查询、处置结案）。
2. **Phase 2（五层扩展）**：补齐 L3（收款 ↔ 核销）、L4（核销 ↔ 诺诺发票）、L5（双分录平衡校验），接入合同 `CLOSED` 门禁。
3. **Phase 3（渠道直连拉单）**：接入微信/支付宝官方对账单下载适配器（按 `TENANT_DIRECT` `credential_ref` 隔离）与 MinIO 原始账单归档。
