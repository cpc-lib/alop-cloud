"""Generate deployment/docker-compose/.generated/init-full.sql for all 16 Flyway domains + 4 auxiliary service DBs."""

from __future__ import annotations

import pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
FLYWAY = ROOT / "spec" / "alop-v7.0" / "03-database" / "flyway"
OUT = ROOT / "deployment" / "docker-compose" / ".generated" / "init-full.sql"

DOMAIN_DBS = [
    ("iam", "alop_iam"),
    ("tenant", "alop_tenant"),
    ("organization", "alop_organization"),
    ("asset", "alop_asset"),
    ("reservation", "alop_reservation"),
    ("crm", "alop_crm"),
    ("agreement", "alop_agreement"),
    ("billing", "alop_billing"),
    ("tax", "alop_tax"),
    ("payment", "alop_payment"),
    ("finance", "alop_finance"),
    ("invoice", "alop_invoice"),
    ("ap", "alop_ap"),
    ("owner-settlement", "alop_owner_settlement"),
    ("notification", "alop_notification"),
    ("integration", "alop_integration"),
]

# Non-Flyway auxiliary services whose tables are defined in service code/tests (keep spec/alop-v7.0/ frozen).
AUX_DBS = {
    "alop_infra": """
CREATE TABLE IF NOT EXISTS system_config (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  config_key VARCHAR(128) NOT NULL,
  config_value VARCHAR(1024),
  value_type VARCHAR(32) NOT NULL,
  status VARCHAR(32) NOT NULL,
  version INT NOT NULL,
  updated_at TIMESTAMP NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS system_dict (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  dict_type VARCHAR(64) NOT NULL,
  item_code VARCHAR(64) NOT NULL,
  item_label VARCHAR(128) NOT NULL,
  sort_order INT NOT NULL,
  status VARCHAR(32) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS secret_ref (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  secret_key VARCHAR(128) NOT NULL,
  provider VARCHAR(64) NOT NULL,
  vault_path VARCHAR(255) NOT NULL,
  key_version INT NOT NULL,
  masked_preview VARCHAR(64),
  status VARCHAR(32) NOT NULL,
  version INT NOT NULL,
  updated_at TIMESTAMP NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
""",
    "alop_workflow": """
CREATE TABLE IF NOT EXISTS workflow_instance (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  instance_id VARCHAR(128) NOT NULL,
  process_key VARCHAR(128) NOT NULL,
  process_version INT NOT NULL,
  business_type VARCHAR(64) NOT NULL,
  business_id BIGINT NOT NULL,
  starter_id BIGINT NOT NULL,
  status VARCHAR(32) NOT NULL,
  variables_json TEXT NOT NULL,
  version INT NOT NULL,
  started_at TIMESTAMP NOT NULL,
  completed_at TIMESTAMP NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS workflow_task (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  workflow_instance_id BIGINT NOT NULL,
  task_key VARCHAR(64) NOT NULL,
  task_name VARCHAR(128) NOT NULL,
  assignee_role VARCHAR(64) NOT NULL,
  assignee_id BIGINT NULL,
  status VARCHAR(32) NOT NULL,
  decision VARCHAR(32) NULL,
  comment VARCHAR(512) NULL,
  version INT NOT NULL,
  created_at TIMESTAMP NOT NULL,
  completed_at TIMESTAMP NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
""",
    "alop_operations": """
CREATE TABLE IF NOT EXISTS operation_work_order (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  work_order_no VARCHAR(64) NOT NULL,
  work_order_type VARCHAR(32) NOT NULL,
  resource_unit_id BIGINT NULL,
  customer_id BIGINT NULL,
  priority VARCHAR(16) NOT NULL,
  status VARCHAR(32) NOT NULL,
  assignee_id BIGINT NULL,
  sla_due_at TIMESTAMP NULL,
  description VARCHAR(512) NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
""",
    "alop_file": """
CREATE TABLE IF NOT EXISTS tenant_storage_quota (
  tenant_id BIGINT PRIMARY KEY,
  max_storage_bytes BIGINT NOT NULL,
  used_storage_bytes BIGINT NOT NULL,
  version INT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS file_object (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  object_key VARCHAR(255) NOT NULL,
  bucket VARCHAR(64) NOT NULL,
  original_name VARCHAR(255) NOT NULL,
  content_type VARCHAR(128) NOT NULL,
  size_bytes BIGINT NOT NULL,
  sha256 VARCHAR(128),
  virus_scan_status VARCHAR(32) NOT NULL,
  status VARCHAR(32) NOT NULL,
  uploaded_by BIGINT NOT NULL,
  version INT NOT NULL,
  created_at TIMESTAMP NOT NULL,
  updated_at TIMESTAMP NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS file_binding (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  file_id BIGINT NOT NULL,
  business_type VARCHAR(64) NOT NULL,
  business_id BIGINT NOT NULL,
  tag VARCHAR(64) NOT NULL,
  bound_by BIGINT NOT NULL,
  created_at TIMESTAMP NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
""",
    "alop_search": """
CREATE TABLE IF NOT EXISTS search_document (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  doc_type VARCHAR(64) NOT NULL,
  doc_id BIGINT NOT NULL,
  title VARCHAR(512) NOT NULL,
  keywords TEXT NULL,
  status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  source_event_id VARCHAR(64) NULL,
  source_version BIGINT NOT NULL DEFAULT 0,
  updated_at TIMESTAMP(3) NOT NULL,
  UNIQUE KEY uk_search_doc (tenant_id, doc_type, doc_id),
  KEY idx_search_doc_tenant_type (tenant_id, doc_type, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
""",
}


def main() -> None:
    OUT.parent.mkdir(parents=True, exist_ok=True)
    integration_sql = "\n".join(
        p.read_text(encoding="utf-8") for p in sorted((FLYWAY / "integration").glob("*.sql"))
    )
    chunks: list[str] = []
    for folder, db_name in DOMAIN_DBS:
        sql_files = sorted((FLYWAY / folder).glob("*.sql"))
        assert sql_files, f"No Flyway SQL files found for {folder}"
        body = "\n".join(p.read_text(encoding="utf-8") for p in sql_files)
        chunks.append(
            f"CREATE DATABASE IF NOT EXISTS {db_name} CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;\n"
            f"USE {db_name};\n"
            f"{body}\n"
        )
        if folder != "integration":
            chunks.append(f"{integration_sql}\n")
        ext_dir = ROOT / "backend" / f"alop-{folder}" / f"alop-{folder}-server" / "src" / "main" / "resources" / "db" / "extensions"
        if ext_dir.is_dir():
            ext_files = sorted(ext_dir.glob("*.sql"))
            if ext_files:
                ext_sql = "\n".join(p.read_text(encoding="utf-8") for p in ext_files)
                chunks.append(f"-- Extensions from {ext_dir.relative_to(ROOT)}\n{ext_sql}\n")

    aux_folders = {
        "alop_infra": "infra",
        "alop_workflow": "workflow",
        "alop_operations": "operations",
        "alop_file": "file",
        "alop_search": "search",
    }
    for db_name, ddl in AUX_DBS.items():
        chunks.append(
            f"CREATE DATABASE IF NOT EXISTS {db_name} CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;\n"
            f"USE {db_name};\n"
            f"{ddl.strip()}\n"
            f"{integration_sql}\n"
        )
        folder = aux_folders.get(db_name)
        if folder:
            mig_dir = ROOT / "backend" / f"alop-{folder}" / f"alop-{folder}-server" / "src" / "main" / "resources" / "db" / "migration"
            if mig_dir.is_dir():
                mig_files = sorted(mig_dir.glob("*.sql"))
                if mig_files:
                    mig_sql = "\n".join(p.read_text(encoding="utf-8") for p in mig_files)
                    chunks.append(f"-- Migrations from {mig_dir.relative_to(ROOT)}\n{mig_sql}\n")
            ext_dir = ROOT / "backend" / f"alop-{folder}" / f"alop-{folder}-server" / "src" / "main" / "resources" / "db" / "extensions"
            if ext_dir.is_dir():
                ext_files = sorted(ext_dir.glob("*.sql"))
                if ext_files:
                    ext_sql = "\n".join(p.read_text(encoding="utf-8") for p in ext_files)
                    chunks.append(f"-- Extensions from {ext_dir.relative_to(ROOT)}\n{ext_sql}\n")

    total = len(DOMAIN_DBS) + len(AUX_DBS)
    OUT.write_text("\n".join(chunks), encoding="utf-8")
    print(f"WROTE {OUT} ({total} databases: {len(DOMAIN_DBS)} Flyway + {len(AUX_DBS)} auxiliary)")


if __name__ == "__main__":
    main()
