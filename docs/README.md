# ALOP Cloud 文档导航

> 本目录汇总架构说明、开发规范、实现验收报告、本地联调/部署手册与项目管理文档。业务真源位于冻结基线 `spec/alop-v7.0/`（禁止修改）。

## 当前已验证快照

- **契约覆盖**：`spec/alop-v7.0/04-openapi/*.yaml` **21/21** 份契约、**156/156** 端点精确对齐（见 [OPENAPI-COVERAGE-AUDIT.md](development/implementation/OPENAPI-COVERAGE-AUDIT.md)）。
- **后端构建与测试**：85 个 Maven 模块、**22/22** 个可执行 Fat JAR；单元测试 **435/435** PASS；真实 MySQL 8.4 + RabbitMQ 3.13 + Redis 7 集成测试 **47/47** PASS。
- **容器与前端验证**：14 容器本地 Compose + HMAC 回调 + 无头 Chrome CDP E2E PASS；`docker-compose.full.yml` 全部 **27/27** 服务（22 Java 服务 + 3 中间件 + 2 前端）均已实机启动达 `running/healthy`。
- **生产就绪度**：**NOT READY**（待外部环境完成微信开发者工具真机联调、K8s 实集群部署压测与真实 OAuth/HMAC 秘钥注入）。

## 目录结构

### 1. 架构设计（`docs/architecture/`）
- [SERVICE-BOUNDARIES.md](architecture/SERVICE-BOUNDARIES.md) — 22 个 Java 服务边界、端口、库名与打包 classifier 矩阵
- [TARGET-ARCHITECTURE.md](architecture/TARGET-ARCHITECTURE.md) — 总体分层、安全准入边界与 Outbox/Inbox 一致性模型
- [SPEC-INTEGRATION.md](architecture/SPEC-INTEGRATION.md) — 冻结基线 `spec/alop-v7.0/` 集成边界与构成
- [USER-APP-STRUCTURE.md](architecture/USER-APP-STRUCTURE.md) — UniApp 用户端（`alop-miniapp/`）目录与当前实现状态
- [YUDAO-ADOPTION.md](architecture/YUDAO-ADOPTION.md) — 相对 `yudao-cloud` 的复用/重写策略与差异
- [ADR-PROPOSAL-002-JWT-IAM-MEMBERSHIP-VERIFICATION.md](architecture/ADR-PROPOSAL-002-JWT-IAM-MEMBERSHIP-VERIFICATION.md) — 网关到 IAM 实时 Membership 核验桥接 ADR
- [ALOP-V7.0-YUDAO-CLOUD-ADAPTATION.md](architecture/ALOP-V7.0-YUDAO-CLOUD-ADAPTATION.md) — 初期目录蓝图与适配说明（参考文档）

### 2. 开发规范与实现报告（`docs/development/`）
- [AI-CODING-RULES.md](development/AI-CODING-RULES.md) — 编码红线与仓内强制安全/工程规范
- [DDD-PACKAGE-GUIDE.md](development/DDD-PACKAGE-GUIDE.md) — 四层包结构、装配规范与 `exec` classifier 约定
- [OPENAPI-COVERAGE-AUDIT.md](development/implementation/OPENAPI-COVERAGE-AUDIT.md) — 全量 21 份 OpenAPI 契约 156/156 对齐核查
- 分阶段实现报告：
  - [TASK-001-IAM-GATEWAY-BRIDGE.md](development/implementation/TASK-001-IAM-GATEWAY-BRIDGE.md)
  - [TASK-002-TENANT-LIFECYCLE-ADMISSION.md](development/implementation/TASK-002-TENANT-LIFECYCLE-ADMISSION.md)
  - [TASK-003-IAM-PLATFORM-AUTHORIZATION.md](development/implementation/TASK-003-IAM-PLATFORM-AUTHORIZATION.md)
  - [TASK-004-TENANT-PROVISIONING.md](development/implementation/TASK-004-TENANT-PROVISIONING.md)
  - [WORKSTREAM-B-IAM-AUTH-JWKS.md](development/implementation/WORKSTREAM-B-IAM-AUTH-JWKS.md)
  - [WORKSTREAM-C-RBAC-ORG-DATASCOPE.md](development/implementation/WORKSTREAM-C-RBAC-ORG-DATASCOPE.md)
  - [WORKSTREAM-D-ASSET-HIERARCHY.md](development/implementation/WORKSTREAM-D-ASSET-HIERARCHY.md)

### 3. 运维与本地联调（`docs/operations/`）
- [RUNBOOK-LOCAL-AND-K8S.md](operations/RUNBOOK-LOCAL-AND-K8S.md) — 构建、单测、Docker IT、14/27 容器联调与 K8s 秘钥部署说明

### 4. 项目管理（`docs/project-management/`）
- [PROGRESS.md](project-management/PROGRESS.md) — **当前真实进度唯一台账**
- [MASTER-ROADMAP.md](project-management/MASTER-ROADMAP.md) — 初始 80 周总体路线图（基线参考）
- [MILESTONES.md](project-management/MILESTONES.md) — 初始里程碑与核心业务/财务闭环验收定义（基线参考）
- [RELEASE-PLAN.md](project-management/RELEASE-PLAN.md) — 初始版本发布节奏（基线参考）
- [ALOP全量实现_单人AI_20个月计划.md](project-management/ALOP全量实现_单人AI_20个月计划.md) — 初始单人 + AI 20 个月实施计划

### 5. 历史设计与执行记录（`docs/superpowers/`）
- `docs/superpowers/specs/`（7 份设计稿）与 `docs/superpowers/plans/`（10 份执行计划）：保留为历史过程归档，不随当前状态回写。
