# Service Boundaries

全仓共 **22 个 Java 可执行服务**（`alop-gateway` + 21 个 `*-server`），遵循“领域自治、禁止跨库直读/直写”。

| 服务 | 端口 | MySQL 库名 | DDL 来源 | Fat JAR Classifier | 核心职责 |
|---|---:|---|---|---|---|
| `alop-gateway` | `48080` | - | - | default | 统一入口、防伪头清洗、本地 RS256 验签、并行 mTLS 核验 IAM/Tenant 准入 |
| `alop-tenant` | `48100` | `alop_tenant` | Flyway (`tenant`) | `exec` | 租户生命周期（乐观 CAS）、v2 开通 Saga、内部准入与批量目录查询 |
| `alop-iam` | `48101` | `alop_iam` | Flyway (`iam`) | `exec` | 登录/登出、Redis 会话、DB 加密 RS256 密钥与 JWKS、平台授权、租户内 RBAC |
| `alop-organization` | `48102` | `alop_organization` | Flyway (`organization`) | default | 组织树、管理团队、Resource ACL 与行级 DataScope 评估 |
| `alop-infra` | `48103` | `alop_infra` | 辅助 DDL | default | 系统配置、字典、敏感凭据引用与运行元信息 |
| `alop-workflow` | `48104` | `alop_workflow` | 辅助 DDL | default | 审批流实例与任务编排（不作为业务真相） |
| `alop-asset` | `48105` | `alop_asset` | Flyway (`asset`) | default | 资产/空间/资源层级、冲突组、装修改造、车位与水电表读数 |
| `alop-reservation` | `48106` | `alop_reservation` | Flyway (`reservation`) | `exec` | 预约防重（规范排序乐观 CAS + 占用区间重叠校验） |
| `alop-crm` | `48107` | `alop_crm` | Flyway (`crm`) | default | 线索、客户、商机、报价单与看房预约 |
| `alop-agreement` | `48108` | `alop_agreement` | Flyway (`agreement`) | `exec` | 合同生命周期、签署流程、交接单与房源转移 |
| `alop-billing` | `48109` | `alop_billing` | Flyway (`billing`) | `exec` | 计费规则、可追溯账单明细与水电/物业/停车计费 |
| `alop-tax` | `48110` | `alop_tax` | Flyway (`tax`) | default | 税率规则与有效税率计算 |
| `alop-payment` | `48111` | `alop_payment` | Flyway (`payment`) | `exec` | 支付单/尝试/交易、退款与 HMAC-SHA256 验签回调 |
| `alop-finance` | `48112` | `alop_finance` | Flyway (`finance`) | default | 应收、收款、双乐观锁核销、押金、对账与借贷平衡总账 |
| `alop-invoice` | `48113` | `alop_invoice` | Flyway (`invoice`) | default | 开票申请、配额控制与交付指令 |
| `alop-ap` | `48114` | `alop_ap` | Flyway (`ap`) | default | 供应商、应付账款与付款申请 |
| `alop-owner-settlement` | `48115` | `alop_owner_settlement` | Flyway (`owner-settlement`) | default | 业主信息与业主结算 |
| `alop-notification` | `48116` | `alop_notification` | Flyway (`notification`) | default | 规则/模板/偏好、站内信与 SMS/Email HMAC 回执回调 |
| `alop-operations` | `48117` | `alop_operations` | 辅助 DDL | default | 售后/维修工单（C 端按 `customer_id` 隔离） |
| `alop-search` | `48118` | -（内存索引） | - | default | 租户隔离检索索引（无 JDBC 依赖） |
| `alop-file` | `48119` | `alop_file` | 辅助 DDL | default | 文件对象元数据、绑定关系与租户存储配额 |
| `alop-integration` | `48120` | `alop_integration` | Flyway (`integration`) | default | 集成任务、导入导出、人工介入与审计 |

> 说明：16 个 Flyway 域库与 4 个辅助库（`alop_infra`、`alop_workflow`、`alop_operations`、`alop_file`）的本地全量初始化脚本统一由 `scripts/generate_full_init_sql.py` 生成；`exec` classifier 表示该模块被其他 Maven 模块测试编译引用，需以 `-exec.jar` 启动。
