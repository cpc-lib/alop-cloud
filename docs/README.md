# ALOP Cloud V7.0 文档总导航

> 业务规格唯一冻结真源：[`spec/alop-v7.0/`](../spec/alop-v7.0/00-master/MASTER-SPEC-V7.0.md)（严禁修改，`git diff --exit-code -- spec/alop-v7.0/` 恒为 `0`）。  
> 工程编码红线与本地/K8s 命令速查：[`AGENTS.md`](../AGENTS.md)。

---

## 1. 架构设计（`docs/architecture/`）

- [统一架构总览（22 服务矩阵、Dubbo 3 Triple / Nacos / Sentinel、安全与无锁并发）](architecture/README.md)
- [五层财务对账与 Saga 差异中心设计](architecture/RECONCILIATION-DESIGN.md)
- [统一工作流审批集成与 SoD 职责分离设计](architecture/UNIFIED-APPROVAL-INTEGRATION-DESIGN.md)
- [资产产权证照与多业主分成归属设计](architecture/ASSET-CERTIFICATE-AND-OWNERSHIP-DESIGN.md)
- [招商挂网数据与经营看板设计](architecture/LISTING-DATA-DASHBOARD-DESIGN.md)
- [运维工单派单、报价审批与账单/应付双向闭环设计](architecture/WORK-ORDER-BILLING-AND-DISPATCH-DESIGN.md)
- [预售认购与产权销售域设计](superpowers/specs/2026-12-19-sales-presale-domain-design.md)
- [Nacos 注册中心 + Sentinel 三层治理 + Dubbo 3 Triple RPC 设计](superpowers/specs/2026-12-29-nacos-sentinel-dubbo3-design.md)

## 2. 开发与实现覆盖（`docs/development/implementation/`）

- [OpenAPI 全域实现覆盖、17 大业务闭环（L1–L17）与并发扩展 DDL 台账](development/implementation/README.md)

## 3. 运维、部署与演练手册（`docs/operations/`）

- [生产高可用 K8s 部署、mTLS 零停机轮换、灾备与压测演练手册](operations/PRODUCTION-DEPLOYMENT-AND-DRILL-RUNBOOK.md)
- [Kubernetes 部署入门与校验指南](operations/K8S-BEGINNER-GUIDE.md)
- [Arthas 线上诊断容器手册](../deployment/arthas/RUNBOOK.md)

## 4. 项目进度与阶段发版说明（`docs/project-management/`）

- [真实进度唯一台账（PROGRESS.md）](project-management/PROGRESS.md)
- [阶段性发版说明（2027-01-02：统一 Dubbo 3 Triple 18 提供端 + 57 项并发/死锁清零 + Redis `fence_token` + SRE 全门禁）](project-management/RELEASE-NOTES-2027-01-02.md)
- [历史阶段发版说明（2026-12-29）](project-management/RELEASE-NOTES-2026-12-29.md) · [2026-12-28](project-management/RELEASE-NOTES-2026-12-28.md) · [2026-12-27](project-management/RELEASE-NOTES-2026-12-27.md)
- [2026-12 交付历史归档](project-management/archive/PROGRESS-2026-12-deliveries.md)
