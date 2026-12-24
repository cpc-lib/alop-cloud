# ALOP Cloud 报修工单计费（免费/付费）与外部接单结算设计方案

> 状态：已评审待实施  
> 适用范围：`alop-operations`、`alop-billing`、`alop-payment`、`alop-finance`、`alop-ap`、`alop-file`、`alop-iam`  
> 约束前提：不修改冻结基线 `spec/alop-v7.0/`，新增表放入 `backend/alop-operations/alop-operations-server/src/main/resources/db/extensions/`；并发抢单统一使用乐观锁 `version` / 条件 CAS（禁止 `SELECT ... FOR UPDATE`）

---

## 1. 服务承接方（Assignee）统一模型

| 类型 | 说明 | 认证与权限 | 结算方式 |
| --- | --- | --- | --- |
| `INTERNAL_STAFF` | 内部物业/工程人员 | 常规租户成员账号 | 走内部薪酬/绩效，不产生 AP 应付 |
| `VENDOR_COMPANY` | 签约合作维修公司 | 供应商账号，关联 `alop-ap.supplier` | 按月/按单汇总走 `alop-ap` 对公结算 |
| `EXTERNAL_FREELANCER` | 外部个人接单师傅 | 实名认证 + 技能标签轻量账号 | 按单验收后走 `alop-ap` 结算（可对接灵工代发） |

---

## 2. 扩展表设计

### 2.1 工单费用表 `work_order_charge`（应收/免费判定）

```sql
CREATE TABLE IF NOT EXISTS work_order_charge (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  work_order_id BIGINT NOT NULL,
  charge_mode VARCHAR(32) NOT NULL,          -- FREE（无需付款） | PAID（需付款）
  payer_type VARCHAR(32) NOT NULL,           -- TENANT | OWNER | PLATFORM
  responsibility_reason VARCHAR(256) NULL,   -- 质保期/自然损耗/人为损坏
  material_fee DECIMAL(12,2) NOT NULL DEFAULT 0.00,
  labor_fee DECIMAL(12,2) NOT NULL DEFAULT 0.00,
  total_amount DECIMAL(12,2) NOT NULL DEFAULT 0.00,
  vendor_settle_amount DECIMAL(12,2) NOT NULL DEFAULT 0.00, -- 外部师傅应付结算额
  currency CHAR(3) NOT NULL DEFAULT 'CNY',
  payment_status VARCHAR(32) NOT NULL DEFAULT 'NOT_REQUIRED', -- NOT_REQUIRED | PENDING_QUOTE | QUOTED | BILLED | PAID | WAIVED
  bill_id BIGINT NULL,                       -- 关联 alop-billing 账单ID（严禁在工单表直记实收）
  ap_payable_id BIGINT NULL,                 -- 关联 alop-ap.payable.id（仅外部承接方）
  user_confirmed_at DATETIME(3) NULL,        -- 付费工单须用户确认报价
  version INT NOT NULL DEFAULT 0,
  updated_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_wo_charge (tenant_id, work_order_id)
);
```

### 2.2 派单与抢单记录 `work_order_dispatch`

```sql
CREATE TABLE IF NOT EXISTS work_order_dispatch (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  work_order_id BIGINT NOT NULL,
  dispatch_mode VARCHAR(32) NOT NULL,        -- DIRECT（定向派单） | POOL（抢单池）
  assignee_type VARCHAR(32) NOT NULL,        -- INTERNAL_STAFF | VENDOR_COMPANY | EXTERNAL_FREELANCER
  assignee_id BIGINT NULL,
  supplier_id BIGINT NULL,                   -- 关联 alop-ap.supplier.id
  status VARCHAR(32) NOT NULL,               -- OFFERED | ACCEPTED | REJECTED | TIMEOUT | ARRIVED | COMPLETED | CANCELLED
  respond_deadline_at DATETIME(3) NULL,      -- 接单超时自动回收重派
  accepted_at DATETIME(3) NULL,
  arrived_at DATETIME(3) NULL,
  completed_at DATETIME(3) NULL,
  checkin_lat DECIMAL(10,7) NULL,
  checkin_lng DECIMAL(10,7) NULL,
  before_file_ids VARCHAR(512) NULL,         -- 维修前照片（alop-file）
  after_file_ids VARCHAR(512) NULL,          -- 维修后照片（alop-file）
  warranty_days INT NOT NULL DEFAULT 30,     -- 返修质保天数
  version INT NOT NULL DEFAULT 0,            -- 乐观锁抢单防并发
  updated_at DATETIME(3) NOT NULL,
  KEY idx_wo_dispatch_order (tenant_id, work_order_id, status),
  KEY idx_wo_dispatch_assignee (tenant_id, assignee_id, status)
);
```

---

## 3. 核心业务流转

```text
工单创建 → 调度派单（定向派单 / 抢单池）
  → 乐观锁抢单或接单（超时未接自动回收重派）
  → 上门定位打卡 + 拍维修前照片（alop-file）
  → 费用判定：
      • FREE（自然损耗/质保期内） → 直接施工
      • PAID（人为损坏/超保范围） → 现场报价 → 用户端在线确认报价
           → Outbox 事件通知 alop-billing 生成 Bill（回写 bill_id）
           → 支持「先付后修」或「完工后付」（均经 alop-payment → alop-finance 核销）
  → 施工完工 + 拍维修后照片
  → 用户在线验收 & 评价（超时 N 天自动验收）
  → 若为外部承接方：Outbox 事件通知 alop-ap 生成 Payable → 财务审批 Payout 打款
```

---

## 4. 权限隔离、隐私与风控红线

1. **最小权限（`EXTERNAL_TECHNICIAN` + `DataScope=SELF`）**：
   - 抢单池仅展示脱敏摘要（商圈、类目、预计距离、预估佣金），不暴露门牌号与电话；
   - 接单后才展示精确地址与临时脱敏联系方式（优先虚拟中间号），工单关闭后立即回收权限；
   - 严禁外部师傅访问租赁合同、租金账单、房源证书、住户身份证等非维修信息。
2. **收付彻底分离（防私下飞单）**：
   - 用户端付款必须走平台 `alop-billing` → `alop-payment` → `alop-finance`，严禁师傅私下收现金；
   - 外部师傅工费统一走 `alop-ap` 结算打款，免费维保的外部成本归集至业主（`owner-settlement`）或平台成本。
3. **证据链与质保期**：上门定位、维修前后照片、报价确认记录全量归档；质保期（默认 30 天）内同类故障返修不重复计费。
