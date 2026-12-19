# AI Coding Rules

每个 Task 生成代码前：

1. 阅读 `MASTER-SPEC-V7.0` 与对应 Domain SPEC。
2. 阅读 DDL / OpenAPI / Event Schema / State Machine。
3. 核对改动边界并输出 SPEC 实现映射后再编码。

## 禁止事项（业务与架构红线）

- 修改冻结基线 `spec/alop-v7.0/`（提交前校验 `git diff --exit-code -- spec/alop-v7.0/` 为 `0`）。
- 自行新增 Bounded Context 或跨服务直接读/写他域数据库。
- 合并 `Bill` 与 `Receivable`，或由 Payment 直接修改 `Bill` 状态。
- 用 Redis 作为房源排期/库存真相，或直接 `UPDATE` 已签合同快照。
- 对 `UNKNOWN` 状态的资金操作执行盲目重试。
- 使用 `SELECT ... FOR UPDATE` 或 `LOCK IN SHARE MODE`（统一使用乐观锁 `version` / 条件 CAS / Claim Token 租约）。
- 提交真实秘钥、密码或生产证书（配置模板统一使用 `CHANGE_ME` 占位）。

## 仓内强制工程规范

- **租户与鉴权**：`TenantContext` 仅来自 `DownstreamTenantJwtFilter`（覆盖 `/api/`）或已验签 Bearer Token，严禁回退信任 `X-Tenant-Id` / `X-User-Id` 等客户端请求头。
- **公开路径与回调**：`public-paths` 必须是无通配符的精确路径；外部回调必须校验原始报文 HMAC-SHA256 `X-Callback-Signature`（fail-closed `503`/`403`），严禁信任请求体 `signatureValid`。
- **同租户归属隔离**：`/api/app/v1/**` 涉及客户/收件人归属的查询与写入统一按 `actor.userId()` 过滤，忽略请求体 `customerId`。
- **Spring MVC 参数显式命名**：统一显式指定 `@PathVariable("name")` 与 `@RequestParam("name")`。
- **前端导入别名**：`alop-admin-web` 与 `alop-miniapp` 禁止跨目录 `./`、`../` 相对导入，统一使用 `@/`。
- **数据库驱动与打包**：新增 JDBC 服务须同时声明 `com.mysql:mysql-connector-j`（`runtime`）；若被其他 Maven 模块测试编译引用，须为 `spring-boot-maven-plugin` 配置 `<classifier>exec</classifier>`。
