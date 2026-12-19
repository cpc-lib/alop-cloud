"""Generate deployment/docker-compose/.generated/init-full.sql for all 16 Flyway domains."""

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

    OUT.write_text("\n".join(chunks), encoding="utf-8")
    print(f"WROTE {OUT} ({len(DOMAIN_DBS)} databases)")


if __name__ == "__main__":
    main()
