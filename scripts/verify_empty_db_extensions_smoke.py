#!/usr/bin/env python3
"""Empty-DB Flyway-order migration & extension DDL smoke test.

1. Static gate: verifies every service has strictly unique V<num>__*.sql versions
   across db/migration and db/extensions (prevents Flyway duplicate version crashes).
2. Live MySQL 8.4 smoke test: spins up a disposable container, applies frozen
   spec/alop-v7.0 Flyway SQL + service db/migration + db/extensions in strict
   numeric version order, asserts key extension tables exist, and cleans up.
"""
from __future__ import annotations

import argparse
import re
import subprocess
import sys
import time
import uuid
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "scripts"))
from generate_full_init_sql import AUX_DBS  # noqa: E402

BACKEND_DIR = ROOT / "backend"
SPEC_FLYWAY_DIR = ROOT / "spec" / "alop-v7.0" / "03-database" / "flyway"
VERSION_RE = re.compile(r"^V(\d+)__.+\.sql$")

EXPECTED_EXTENSION_TABLES = {
    "alop_iam": ["user_external_identity", "user_password_history", "user_credential_state", "saga_instance"],
    "alop_tenant": ["saga_instance"],
    "alop_organization": ["membership_department_rel", "membership_dept_guard", "organization_tree_version", "saga_instance"],
    "alop_payment": ["withdraw_order", "saga_instance"],
    "alop_operations": ["work_order_charge", "work_order_dispatch", "hr_leave_request", "saga_instance"],
    "alop_asset": ["resource_listing_profile", "asset_ownership_unit", "asset_certificate", "resource_media", "listing_media", "saga_instance"],
    "alop_invoice": ["tenant_invoice_provider_config", "saga_instance"],
    "alop_finance": ["saga_instance"],
    "alop_workflow": ["workflow_instance", "saga_instance"],
    "alop_file": ["file_binding", "saga_instance"],
    "alop_infra": ["tenant_geo_config", "saga_instance"],
    "alop_integration": ["saga_instance"],
}

EXPECTED_CONCURRENCY_GUARDS = [
    ("alop_finance", "payment_allocation", "reserved_invoice_amount", None),
    ("alop_finance", "payment_allocation", "reserved_refund_amount", None),
    ("alop_iam", "role", "version", None),
    ("alop_asset", "resource_listing_profile", "prelist_version", None),
    ("alop_asset", "listing_media", None, "uk_lm_source"),
    ("alop_organization", "membership_department_rel", "primary_slot", "uk_mem_primary_dept"),
    ("alop_operations", "work_order_dispatch", "active_work_order_id", "uk_wo_dispatch_active"),
    ("alop_workflow", "workflow_instance", "active_running_slot", "uk_wf_running_biz"),
    ("alop_file", "file_binding", None, "uk_file_binding_unique"),
]

SERVICES_TO_VERIFY = [
    ("iam", "alop-iam", "alop-iam-server", "alop_iam"),
    ("tenant", "alop-tenant", "alop-tenant-server", "alop_tenant"),
    ("organization", "alop-organization", "alop-organization-server", "alop_organization"),
    ("asset", "alop-asset", "alop-asset-server", "alop_asset"),
    ("reservation", "alop-reservation", "alop-reservation-server", "alop_reservation"),
    ("crm", "alop-crm", "alop-crm-server", "alop_crm"),
    ("agreement", "alop-agreement", "alop-agreement-server", "alop_agreement"),
    ("billing", "alop-billing", "alop-billing-server", "alop_billing"),
    ("tax", "alop-tax", "alop-tax-server", "alop_tax"),
    ("payment", "alop-payment", "alop-payment-server", "alop_payment"),
    ("finance", "alop-finance", "alop-finance-server", "alop_finance"),
    ("invoice", "alop-invoice", "alop-invoice-server", "alop_invoice"),
    ("ap", "alop-ap", "alop-ap-server", "alop_ap"),
    ("owner-settlement", "alop-owner-settlement", "alop-owner-settlement-server", "alop_owner_settlement"),
    ("notification", "alop-notification", "alop-notification-server", "alop_notification"),
    ("integration", "alop-integration", "alop-integration-server", "alop_integration"),
    ("infra", "alop-infra", "alop-infra-server", "alop_infra"),
    ("workflow", "alop-workflow", "alop-workflow-server", "alop_workflow"),
    ("operations", "alop-operations", "alop-operations-server", "alop_operations"),
    ("file", "alop-file", "alop-file-server", "alop_file"),
    ("search", "alop-search", "alop-search-server", "alop_search"),
]


def parse_version(path: Path) -> int | None:
    m = VERSION_RE.match(path.name)
    return int(m.group(1)) if m else None


def check_unique_versions() -> dict[str, list[Path]]:
    """Checks all backend services for duplicate Flyway V<n> versions."""
    duplicates: list[str] = []
    service_sqls: dict[str, list[Path]] = {}

    for group_dir in sorted(BACKEND_DIR.glob("alop-*")):
        if not group_dir.is_dir():
            continue
        for server_dir in sorted(group_dir.glob("*-server")):
            res_db = server_dir / "src" / "main" / "resources" / "db"
            if not res_db.exists():
                continue
            seen: dict[int, Path] = {}
            collected: list[Path] = []
            for sub in ("migration", "extensions"):
                sub_dir = res_db / sub
                if not sub_dir.exists():
                    continue
                for sql_file in sorted(sub_dir.glob("*.sql")):
                    ver = parse_version(sql_file)
                    if ver is None:
                        continue
                    if ver in seen:
                        duplicates.append(
                            f"{server_dir.name}: duplicate V{ver} -> "
                            f"{seen[ver].name} vs {sql_file.name}"
                        )
                    else:
                        seen[ver] = sql_file
                        collected.append(sql_file)
            service_sqls[server_dir.name] = sorted(
                collected, key=lambda p: (parse_version(p) or 0, p.name)
            )

    if duplicates:
        print("[FAIL] Duplicate Flyway migration versions detected:")
        for d in duplicates:
            print(f"  - {d}")
        sys.exit(1)

    print(f"[PASS] Static Flyway version uniqueness check passed ({len(service_sqls)} services)")
    return service_sqls


def run(cmd: list[str], *, input_bytes: bytes | None = None, check: bool = True) -> subprocess.CompletedProcess:
    return subprocess.run(cmd, input=input_bytes, capture_output=True, check=check)


def wait_mysql(container: str, password: str, timeout_s: int = 90) -> None:
    deadline = time.time() + timeout_s
    while time.time() < deadline:
        res = run(
            ["docker", "exec", container, "mysqladmin", "ping", "-h", "127.0.0.1", f"-p{password}"],
            check=False,
        )
        if res.returncode == 0:
            return
        time.sleep(2)
    raise RuntimeError(f"MySQL container {container} did not become ready within {timeout_s}s")


def run_docker_smoke(service_sqls: dict[str, list[Path]]) -> None:
    container = f"alop-ddl-smoke-{uuid.uuid4().hex[:8]}"
    password = f"smoke_{uuid.uuid4().hex[:8]}"
    print(f"[START] {container} (mysql:8.4)")
    try:
        run([
            "docker", "run", "-d", "--rm",
            "--name", container,
            "-e", f"MYSQL_ROOT_PASSWORD={password}",
            "mysql:8.4",
            "--character-set-server=utf8mb4",
            "--collation-server=utf8mb4_unicode_ci",
        ])
        wait_mysql(container, password)
        print(f"[READY] {container}")

        int_sql = SPEC_FLYWAY_DIR / "integration" / "V1__init.sql"
        for spec_name, group, server, db_name in SERVICES_TO_VERIFY:
            run([
                "docker", "exec", container, "mysql", "-uroot", f"-p{password}",
                "-e", f"CREATE DATABASE `{db_name}` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;",
            ])
            # 1. Frozen spec Flyway baseline (or auxiliary service baseline DDL)
            spec_dir = SPEC_FLYWAY_DIR / spec_name
            if spec_dir.exists():
                spec_files = sorted(
                    [p for p in spec_dir.glob("*.sql") if parse_version(p) is not None],
                    key=lambda p: (parse_version(p) or 0, p.name),
                )
                for f in spec_files:
                    res = run(
                        ["docker", "exec", "-i", container, "mysql", "-uroot", f"-p{password}", db_name],
                        input_bytes=f.read_bytes(),
                        check=False,
                    )
                    if res.returncode != 0:
                        raise RuntimeError(f"{db_name} failed on {f.name}: {res.stderr.decode('utf-8', 'ignore')}")
            elif db_name in AUX_DBS:
                res = run(
                    ["docker", "exec", "-i", container, "mysql", "-uroot", f"-p{password}", db_name],
                    input_bytes=AUX_DBS[db_name].encode("utf-8"),
                    check=False,
                )
                if res.returncode != 0:
                    raise RuntimeError(f"{db_name} failed on AUX_DBS baseline: {res.stderr.decode('utf-8', 'ignore')}")
            if int_sql.exists() and spec_name != "integration":
                run(
                    ["docker", "exec", "-i", container, "mysql", "-uroot", f"-p{password}", "--force", db_name],
                    input_bytes=int_sql.read_bytes(),
                    check=False,
                )

            # 2. Service db/migration + db/extensions in strict numeric version order
            for f in service_sqls.get(server, []):
                res = run(
                    ["docker", "exec", "-i", container, "mysql", "-uroot", f"-p{password}", db_name],
                    input_bytes=f.read_bytes(),
                    check=False,
                )
                if res.returncode != 0:
                    raise RuntimeError(f"{db_name} failed on {f.name}: {res.stderr.decode('utf-8', 'ignore')}")
            print(f"[MIGRATED] {db_name} ({len(service_sqls.get(server, []))} service/extension files)")

        # 3. Assert critical extension tables exist
        for db_name, tables in EXPECTED_EXTENSION_TABLES.items():
            for tbl in tables:
                res = run([
                    "docker", "exec", container, "mysql", "-N", "-s", "-uroot", f"-p{password}",
                    db_name, "-e", f"SHOW TABLES LIKE '{tbl}';",
                ])
                if res.stdout.decode("utf-8", "ignore").strip() != tbl:
                    raise RuntimeError(f"Expected table {db_name}.{tbl} is missing after empty-DB migration")

        # 4. Assert concurrency guard columns & unique indexes exist across MySQL 8.4
        for db_name, tbl, col, idx in EXPECTED_CONCURRENCY_GUARDS:
            if col:
                res = run([
                    "docker", "exec", container, "mysql", "-N", "-s", "-uroot", f"-p{password}",
                    db_name, "-e",
                    f"SELECT COLUMN_NAME FROM information_schema.COLUMNS "
                    f"WHERE TABLE_SCHEMA='{db_name}' AND TABLE_NAME='{tbl}' AND COLUMN_NAME='{col}';",
                ])
                if res.stdout.decode("utf-8", "ignore").strip() != col:
                    raise RuntimeError(f"Expected concurrency guard column {db_name}.{tbl}.{col} missing")
            if idx:
                res = run([
                    "docker", "exec", container, "mysql", "-N", "-s", "-uroot", f"-p{password}",
                    db_name, "-e",
                    f"SELECT INDEX_NAME FROM information_schema.STATISTICS "
                    f"WHERE TABLE_SCHEMA='{db_name}' AND TABLE_NAME='{tbl}' AND INDEX_NAME='{idx}' LIMIT 1;",
                ])
                if res.stdout.decode("utf-8", "ignore").strip() != idx:
                    raise RuntimeError(f"Expected concurrency guard index {db_name}.{tbl}.{idx} missing")

        # 5. Assert payment_transaction.provider_merchant_id is NOT NULL (P0-8 V103)
        res = run([
            "docker", "exec", container, "mysql", "-N", "-s", "-uroot", f"-p{password}",
            "alop_payment", "-e",
            "SELECT IS_NULLABLE FROM information_schema.COLUMNS "
            "WHERE TABLE_SCHEMA='alop_payment' AND TABLE_NAME='payment_transaction' AND COLUMN_NAME='provider_merchant_id';",
        ])
        if res.stdout.decode("utf-8", "ignore").strip() != "NO":
            raise RuntimeError("Expected alop_payment.payment_transaction.provider_merchant_id IS_NULLABLE='NO'")

        print(f"[PASS] All {len(SERVICES_TO_VERIFY)} empty-DB schemas, extension tables & concurrency guards verified cleanly")
    finally:
        run(["docker", "rm", "-f", container], check=False)
        print(f"[CLEANUP] Removed {container}")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--static-only", action="store_true", help="Skip Docker empty-DB execution")
    args = parser.parse_args()
    service_sqls = check_unique_versions()
    if not args.static_only:
        run_docker_smoke(service_sqls)


if __name__ == "__main__":
    main()
