# ALOP Cloud V7.0 实现覆盖审计、17 大业务闭环与并发扩展 DDL

> 当前真实测试与上线门禁状态请以唯一进度台账 [`docs/project-management/PROGRESS.md`](../../project-management/PROGRESS.md) 为准。

---

## 1. 契约实现与红线合规基线

- **冻结基线一致性**：`spec/alop-v7.0/` 下全部 OpenAPI、DDL、Event Schema 与状态机零修改（`git diff --exit-code -- spec/alop-v7.0/` 退出码 `0`）。
- **强类型契约**：全仓 MyBatis `*Mapper.java` / `mapper/*.xml` 与 REST Controller / Dubbo 3 RPC 接口 **零无类型 `Map`**（由 `scripts/verify_production_readiness.py` 每次构建静态守护）。
- **RBAC 权限闭环**：后端全部 Controller `@RequirePermission` 共 **75/75** 项权限码与初始化种子脚本 100% 自动对账。
- **全局唯一雪花 ID**：各服务统一收口单实例 `SnowflakeIdGenerator`，Kubernetes `StatefulSet` 按 32 步长分配全局不重叠 `WORKER_ID` 区间（`32..703`）。

---

## 2. 17 大跨服务全自动业务闭环矩阵（`scripts/verify_closed_loops.py`，75/75 断言）

| 闭环编号 | 覆盖微服务链路 | 核心验收断言 |
| --- | --- | --- |
| **L1–L3** | `gateway` → `iam` / `tenant` / `organization` / `asset` | JWT + mTLS 准入、多部门+兼职部门 DataScope 行级过滤、房源与多渠道水印图集发布同步 ES |
| **L4–L6** | `crm` → `reservation` → `agreement` → `billing` → `payment` → `finance` | 预订冲突组乐观抢占、签约 Durable Saga、账单签发转应收、HMAC 支付回调自动入账与核销 |
| **L7–L8** | `payment` ↔ `finance`（Durable Saga + SIGKILL 恢复） | 部分退款三阶段额度预占、`UNKNOWN` 停车阻断关单门禁、`docker kill` 后过期租约自动接管续传 |
| **L9** | 强 Token `/internal/**` + `payment` → `finance` → `invoice` | 内部区无 Token/缺租户头 `403`、核销余款 C 端开票额度预占、诺诺蓝票 `%PDF-1.4` 下载与红冲释放 |
| **L10** | `agreement` ↔ `operations` ↔ `billing` ↔ `ap` ↔ `notification` | 退租抄表交接在线确认、押金补差/退还提现、报修师傅报价审批回写工单账单/AP 应付及站内信红点 |
| **L11** | `owner-settlement` → `ap` → `payment` → `ap` → `owner-settlement` | 业主托管分成批次审批 Outbox 转 AP、SoD 双人登记银行回单、反向核销 AP 并驱动分成批次 `SETTLED` |
| **L12** | `agreement`（预售）↔ `billing` / `ap` / `asset` | 多单元认购防重占、网签 `UNKNOWN` 对账、3% 面积补差账单、渠道佣金转 AP、5-Gate 过户落 `SOLD` |
| **L13** | `ap` ↔ `payment`（Dubbo 3 Triple + RabbitMQ） | 跨供应商混拼请款拦 `400`、同供应商多单合并请款桥接提现、SoD 双人回单确认后批量核销 `PAID` |
| **L14** | `crm` → `reservation` | 线索原子 CAS 转化（防重转 `409`）、商机阶段状态机推进与轨迹留痕、带看完成与报价单闭环 |
| **L15** | `operations` ↔ `workflow`（Dubbo 3 Triple） | HR 员工请假审批门禁、发起人与审批人 SoD 自审拦截（`403`）、运维 SLA 巡检 |
| **L16** | `file`（RustFS S3 SigV4）↔ `integration` | 真实 RustFS 预签名直传与 SHA-256 下载校验、集成任务创建及异步导入导出绑定 `fileId` 完结 |
| **L17** | `notification`（多通道模板 + HMAC 防重放） | 定向 `recipientRefId` 站内信投递、Webhook 时间窗 + Redis Nonce 防重放拦截 |

---

## 3. 并发约束扩展 DDL 清单（保持 `spec/alop-v7.0/` 零改动）

在不触碰冻结 Flyway 基线的前提下，于各服务 `src/main/resources/db/extensions/` 增量维护 8 份并发唯一索引与乐观版本扩展脚本（全部经 `scripts/verify_empty_db_extensions_smoke.py` 与 `scripts/backup_and_restore_drill.py` 在真实 MySQL 8.4 21 库空库与冷备恢复中自动核验）：

1. `alop-finance` (`V102__finance_allocation_quota_reservation.sql`)：`payment_allocation` 原子 `reserved_invoice_amount` / `reserved_refund_amount` / `version` 互斥计数器；
2. `alop-payment` (`V103__payment_tx_notnull_unique.sql`)：消除可空列绕过渠道交易号/退款单号唯一约束隐患；
3. `alop-iam` (`V103__iam_role_version.sql`)：`role.version` 乐观并发控制列；
4. `alop-organization` (`V102__organization_concurrency_guards.sql`)：`membership_dept_guard` 点查守护表、`organization_tree_version` 与单主部门生成列唯一索引；
5. `alop-asset` (`V107__asset_concurrency_guards.sql`)：单调 `prelist_version` 与 `listing_media` 源图唯一索引；
6. `alop-operations` (`V103__operations_active_dispatch_unique.sql`)：每张工单至多 1 条活跃派单生成列唯一索引；
7. `alop-workflow` (`V102__workflow_active_instance_unique.sql`)：同一业务单据至多 1 条 `RUNNING` 审批实例唯一索引；
8. `alop-file` (`V101__file_binding_unique.sql`)：`file_binding` 幂等唯一约束。

---

## 4. 一键回归验证入口

```powershell
# 1. 全仓 88 模块编译、1,116+ 单元测试与 22 个可执行 Fat JAR 打包
mvn -f backend/pom.xml clean package "-Dmaven.compiler.useIncrementalCompilation=false" -B

# 2. 真实 MySQL 8.4 + RabbitMQ 3.13 + Redis 7 一次性容器集成测试（14 类 IT）
python scripts/verify_rabbit_mysql_docker.py

# 3. 21 库空库 DDL 烟雾测试与一致性热备/异库冷恢复演练
python scripts/verify_empty_db_extensions_smoke.py
python scripts/backup_and_restore_drill.py

# 4. 上线前静态全门禁（冻结基线、K8s 82 文档、18 Dubbo 提供端、10 栅栏锁定时任务、Grafana、75 RBAC）
python scripts/verify_production_readiness.py
```
