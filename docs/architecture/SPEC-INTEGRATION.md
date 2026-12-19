# V7.0 SPEC Integration

原始 `alop-saas-spec-v7.0-codegen-ready` 基线包已原样集成至：

`spec/alop-v7.0/`

> **冻结原则**：`spec/alop-v7.0/` 须保持逐字节不变（提交前以 `git diff --exit-code -- spec/alop-v7.0/` 校验退出码 `0`）。

## 主要构成

- 架构 ADR 与领域规约 / 状态机
- Flyway SQL、数据字典与表目录（16 个域库）
- 21 份 OpenAPI 契约（当前 156/156 精确对齐，详见 [OPENAPI-COVERAGE-AUDIT.md](../development/implementation/OPENAPI-COVERAGE-AUDIT.md)）
- Event JSON Schema 与 BPMN 流程定义
- 安全策略、并发/混沌测试方案与运维 Runbook
- 注册表、代码生成矩阵、Release Gates 与 TASK 上下文包
