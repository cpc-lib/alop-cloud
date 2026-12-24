# ALOP Cloud 房源证书与归属单位扩展设计方案

> 状态：已评审待实施  
> 适用范围：`alop-asset`（扩展表）、`alop-organization`、`alop-owner-settlement`、`alop-file`、`alop-admin-web`  
> 约束前提：不修改冻结基线 `spec/alop-v7.0/`，所有新增表放入 `backend/alop-asset/alop-asset-server/src/main/resources/db/extensions/`

---

## 1. 现状与缺口

| 能力 | 现状 | 已有表/模块 | 缺口 |
| --- | --- | --- | --- |
| 管理/运营归属团队 | 已支持 | `alop_asset.asset.management_team_id`、`alop_organization.management_team` / `organization_unit` / `ownership_history` | 偏运营团队维度，缺显式“产权归属单位” |
| 产权人/业主主数据 | 已支持 | `alop_owner_settlement.property_owner`、`owner_operating_agreement` | 尚未在 `asset` 台账与详情直接展示归属单位及共有比例 |
| 房源证书（不动产权证/房产证等） | 未建模 | `alop_file.file_object` + `file_binding` 可存扫描件/PDF | 缺结构化证书台账、有效期及抵押/查封状态 |

---

## 2. 扩展表设计

### 2.1 房源证书表 `asset_certificate`

```sql
CREATE TABLE IF NOT EXISTS asset_certificate (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  asset_id BIGINT NOT NULL,
  resource_unit_id BIGINT NULL,            -- 整栋证书为空，单套证书填单元ID
  cert_type VARCHAR(32) NOT NULL,          -- REAL_ESTATE | LAND | FIRE_SAFETY | LEASE_FILING | OTHER
  cert_no VARCHAR(128) NOT NULL,           -- 证书编号
  owner_unit_name VARCHAR(256) NULL,       -- 证载权利人/归属单位名称
  issuing_authority VARCHAR(128) NULL,     -- 发证机关
  cert_area DECIMAL(12,2) NULL,            -- 证载面积
  usage_type VARCHAR(64) NULL,             -- 规划用途（住宅/商业/办公/工业）
  issued_date DATE NULL,
  expire_date DATE NULL,                   -- 有效期止（到期预警）
  encumbrance_status VARCHAR(32) NOT NULL DEFAULT 'CLEAR', -- CLEAR | MORTGAGED | SEALED
  status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',            -- ACTIVE | EXPIRED | ARCHIVED
  file_id BIGINT NULL,                     -- 关联 alop-file.file_object.id（MinIO 预签名下载）
  remark VARCHAR(512) NULL,
  version INT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_asset_cert (tenant_id, cert_type, cert_no),
  KEY idx_asset_cert_target (tenant_id, asset_id, resource_unit_id, status),
  KEY idx_asset_cert_expire (tenant_id, status, expire_date)
);
```

### 2.2 房源归属单位表 `asset_ownership_unit`

```sql
CREATE TABLE IF NOT EXISTS asset_ownership_unit (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  asset_id BIGINT NOT NULL,
  resource_unit_id BIGINT NULL,
  owner_ref_type VARCHAR(32) NOT NULL,     -- ORG_UNIT | PROPERTY_OWNER | EXTERNAL_ENTITY
  owner_ref_id BIGINT NULL,                -- 关联 organization_unit.id 或 property_owner.id
  owner_unit_name VARCHAR(256) NOT NULL,   -- 归属单位快照名称
  owner_credit_code VARCHAR(64) NULL,      -- 统一社会信用代码（可选）
  ownership_ratio DECIMAL(5,2) NOT NULL DEFAULT 100.00, -- 产权占比(%)
  is_primary TINYINT NOT NULL DEFAULT 1,   -- 是否主归属单位
  effective_from DATE NOT NULL,
  effective_to DATE NULL,
  status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  version INT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  KEY idx_asset_owner_target (tenant_id, asset_id, resource_unit_id, status)
);
```

---

## 3. 业务联动与隐私保护

1. **合规上架门禁**：资产审批（`submitAsset`）或发布房源时可校验是否绑定有效归属单位与不动产权证；存在 `SEALED`（查封）状态的证书禁止上架/新签约。
2. **到期预警**：按 `expire_date` 提前 90/30 天经 `alop-notification` 提醒管理员。
3. **业主结算与开票联动**：`is_primary=1` 的归属单位可作为 `owner-settlement` 分成主体及诺诺开票销方主体（`userTax`）参考。
4. **C 端隐私隔离**：证书编号、统一社会信用代码、扫描件原件仅限管理端 `@RequirePermission("asset:view")` 查看；用户端仅展示脱敏的“已核验产权真房源”标识。
