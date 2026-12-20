# ALOP Cloud 一手开发商商品房预售域设计文档（方式 1：现有域原地扩展）

> **状态**：APPROVED FOR IMPLEMENTATION（用户于 2026-12-19 切换回**方式 1**并指令“基于这个文件进行落地”）  
> **日期**：2026-12-19  
> **对应问题**：[ISSUE-009](../../../ISSUE.md)  
> **产品边界**：方案 B（一手开发商商品房预售）  
> **架构选型**：方式 1（零新建微服务，在现有 `alop-asset` / `alop-agreement` / `alop-billing` / `alop-payment` / `alop-finance` / `alop-tax` / `alop-ap` 边界内按 `sale/` 子包与扩展表原地演进）  
> **冻结红线**：`spec/alop-v7.0/` 零修改；扩展 DDL 统一位于各服务 `src/main/resources/db/extensions/`，由 `scripts/generate_full_init_sql.py` 在冻结 DDL 之后追加执行。

---

## 1. 选型变更与已确认的 6 项核心决策

基于 Builder Check 与用户最终决策，采用**方式 1（零新建 `alop-sales` 服务，严格遵守 `AGENTS.md` 不新增 Bounded Context 红线）**，并固化以下 6 项默认决策：

1. **账单/应收与可转定金**：保留 `bill.agreement_id` / `receivable.agreement_id`（售卖场景存 `contract_id`/`subscription_id`），在扩展 DDL 新增 `source_type`（`LEASE`/`SALE`）、`milestone_id`、`escrow_account_id`；`CONVERTIBLE` 定金在首付里程碑生成时**净额抵扣**（免强建独立 `customer_advance` 总账）。
2. **监管专户余额与线下按揭/退款**：`alop-finance` 维护监管银行对公收退指令表 `escrow_bank_instruction` 并作为余额真相；`alop-payment` 扩展 `tenant_payment_merchant.{account_purpose, escrow_account_id}`，监管期下单未匹配生效 `ESCROW` 商户 fail-closed 返 `409 ESCROW_MERCHANT_NOT_CONFIGURED`；超 `supervision_cap_amount` 告警放行不拒收真实到账。
3. **扩展 DDL 存放位置**：各服务 `src/main/resources/db/extensions/V100__*.sql`（保持 `spec/alop-v7.0/` 字节零变更），由 `scripts/generate_full_init_sql.py` 自动追加。
4. **多房源捆绑与锁库存**：`sale_subscription_item` / `sale_contract_item` 支持 1:N（如住宅 + 车位）；`alop-asset` 修正 `"ON_SHELF"` → `sellable ? "FOR_SALE" : "NOT_FOR_SALE"`（含历史回填 SQL），新增 `estimated_area`/`measured_area` 列、`POST /internal/asset/v1/sales/verify` 以及 `SALE_RESERVED`/`SOLD` 租赁预约阻断。
5. **税费 fail-closed、开票与底价**：`alop-tax` 新增 `tax_tier_bracket`、`tax_deduction_rule` 与 `POST /internal/v1/tax/calculate-sale-bundle`（**零硬编码法定税率，缺必需规则 fail-closed `409 TAX_RULE_NOT_FOUND`**）；契税/印花税/土增税预征 V1 做不可变测算快照 + 完税凭证门禁；退差/退房走全额红冲重开；低于底价折让须审批。
6. **流程并行度、晚到回调与佣金回溯**：`SIGNED` 后允许并行收首付和办按揭（**过户强卡 `FILED` 等 5 项门禁**）；逾期晚到定金回调不抢新买家（入稽核单）；`alop-ap` 增加 `(tenant_id, source_type, source_id)` 唯一幂等索引，已付佣金退房标记 `CLAWBACK_PENDING` 抵扣未来应付。

---

## 2. 域边界映射（保持 22 Java 服务）

| 现有服务 | 承担的售卖域职责 | 扩展包 / DDL |
|---|---|---|
| `alop-asset` | 修正 `ON_SHELF` 偏差、预测/实测面积、售卖核验 `/internal/asset/v1/sales/verify`、`SALE_RESERVED`/`SOLD` 乐观 CAS 与租赁预约阻断 | `db/extensions/V100__sales_asset_extension.sql` |
| `alop-tax` | 差额增值税（一般/简易/预征）、阶梯契税、印花税、土增税预征估算（fail-closed `409`） | `db/extensions/V100__sales_tax_extension.sql` + `SaleTaxBundleService` |
| `alop-agreement` | `sale/` 子包承载预售许可证、监管专户、防超卖护栏、认购（1:N 明细）、预售合同与不可变快照、网签备案（`UNKNOWN`）、收款里程碑、面积补退差（`TIERED_3PCT`）、按揭节点（`UNKNOWN`）、交房过户 5 门禁、退房违约（SoD）、佣金台账、`VACANT_DELIVERY` 未来租约核验 | `db/extensions/V100__sales_presale_extension.sql` + `com.company.alop.agreement.*.sale` |
| `alop-billing` | 账单归属扩展列（`source_type`/`milestone_id`/`escrow_account_id`） | `db/extensions/V100__sales_billing_extension.sql` |
| `alop-payment` | 商户监管标签（`account_purpose`/`escrow_account_id`）与监管户下单 fail-closed 护栏 | `db/extensions/V100__sales_payment_extension.sql` |
| `alop-finance` | 应收归属扩展列与 `escrow_bank_instruction` 对公按揭/退房指令表 | `db/extensions/V100__sales_finance_extension.sql` |
| `alop-ap` | `payable` 业务来源唯一幂等索引 `(tenant_id, source_type, source_id)` | `db/extensions/V100__sales_ap_extension.sql` |
| `alop-gateway` | 新增 `/api/admin/v1/sales/**` → `lb://alop-agreement` | `application.yml` |

---

## 3. 状态机与核心规则

### 3.1 认购单 `sale_subscription`
`DRAFT` → `DEPOSIT_PENDING`（CAS 锁 `sale_inventory_guard` → `SALE_RESERVED`）→ `ACTIVE` → `CONVERTED`；超时由 `SaleSubscriptionExpireJob` 推进 `EXPIRED` 并释放护栏回 `FOR_SALE`；审批通过取消 → `CANCELLED`。

### 3.2 购房合同 `sale_contract` & 网签备案 `sale_online_filing`
`DRAFT` → `PENDING_APPROVAL` → `APPROVED` → `SIGNED`（写不可变 `SIGNING` 快照）→ `FILING_PENDING` / `FILED`（网签超时落 `UNKNOWN`，**禁盲重发**）→ `PERFORMING`（并行首付/按揭）→ `AREA_SETTLED` → `DELIVERED` → `TITLE_TRANSFERRED`（强卡 5 门禁：里程碑全清、按揭放款、面积差结清、契税与维修资金已登记、网签 `FILED`）。退房走 `CANCELLING` → `CANCELLED`（若已 `FILED` 须先撤销网签），申请人 `!=` 审批人（SoD）。

### 3.3 面积误差补退差 `sale_area_settlement`（默认 `TIERED_3PCT`）
记 $r = (S_{\text{measured}} - S_{\text{estimated}}) / S_{\text{estimated}}$：
- $|r| \le 3\%$：据实多退少补（单价不变）。
- $r > +3\%$：标记 `buyerCanCancel = true`；继续履行时仅按 $+3\%$ 封顶补交，超 $+3\%$ 部分由开发商承担。
- $r < -3\%$：标记 `buyerCanCancel = true`；继续履行时 $3\%$ 以内单倍退还、超 $3\%$ 部分按配置倍数（默认 `2.0`）退还。

### 3.4 税费差异规则（`LEASE` vs `SALE_FIRST_HAND`）
- **增值税**：`GENERAL_DEDUCTIBLE`（$(\text{含税价款} - \text{允许扣除土地价款}) / (1 + r)$）、`SIMPLE`、`PREPAY`。
- **契税**：仅 `SALE_FIRST_HAND` 适用，按 `(jurisdiction, buyerHomeOrdinal, propertyType, area)` 查 `tax_tier_bracket`（租赁不适用）。
- **印花税**：按不含税价款 × 辖区规则率（可配置住宅免征）。
- **土地增值税**：预售阶段仅输出 `lat_prepay_estimate` 预征估算提示，不混入应收。

---

## 4. 并发、安全与审计红线

- **零 `SELECT ... FOR UPDATE`**：全表使用 `version` 乐观 CAS。
- **不可变审计**：认购提交、合同签署、网签确认、面积结算、退房审批、过户完成、监管户建档全部经 `JdbcAuditLogWriter` 同事务写入 `audit_log`。
- **退租门禁**：`AgreementTenantTerminationReadinessController` 同步核查未终态 `sale_subscription`、`sale_contract`、`sale_online_filing = 'UNKNOWN'`、`sale_cancellation`。
- **权限与 DataScope**：`/api/admin/v1/sales/**` 挂载 `@RequirePermission` 与 `org_id`/`team_id`/`owner_user_id` 归属列。

---

## 5. 分期落地状态

- **Phase 1（本次落地垂直切片）**：`alop-asset` 修正 + 售卖核验 + 租赁阻断；`alop-tax` 多税种 fail-closed 策略引擎；`alop-agreement` `sale/` 全套领域模型、状态机、无锁服务、REST、过期 Job 与退租探针；5 个下游服务扩展 DDL + `alop-payment` 监管商户护栏 + `generate_full_init_sql.py` + Gateway 路由 + 全套单测。
- **Phase 2（后续联调与前端）**：`alop-billing`/`alop-finance`/`alop-ap` 售卖 MQ 消费者接线、真实银行监管/住建网签外部适配器、管理端 & H5 售卖页、Docker MySQL+RabbitMQ 端到端压测。
