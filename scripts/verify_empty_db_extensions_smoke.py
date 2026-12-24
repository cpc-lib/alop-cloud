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
BACKEND_DIR = ROOT / "backend"
SPEC_FLYWAY_DIR = ROOT / "spec" / "alop-v7.0" / "03-database" / "flyway"
VERSION_RE = re.compile(r"^V(\d+)__.+\.sql$")

EXPECTED_EXTENSION_TABLES = {
    "alop_payment": ["withdraw_order"],
    "alop_operations": ["work_order_charge", "work_order_dispatch"],
    "alop_asset": ["resource_listing_profile", "asset_ownership_unit", "asset_certificate"],
    "alop_invoice": ["tenant_invoice_provider_config"],
}

SERVICES_TO_VERIFY = [
    ("asset", "alop-asset", "alop-asset-server", "alop_asset"),
    ("agreement", "alop-agreement", "alop-agreement-server", "alop_agreement"),
    ("ap", "alop-ap", "alop-ap-server", "alop_ap"),
    ("billing", "alop-billing", "alop-billing-server", "alop_billing"),
    ("finance", "alop-finance", "alop-finance-server", "alop_finance"),
    ("invoice", "alop-invoice", "alop-invoice-server", "alop_invoice"),
    ("operations", "alop-operations", "alop-operations-server", "alop_operations"),
    ("payment", "alop-payment", "alop-payment-server", "alop_payment"),
    ("tax", "alop-tax", "alop-tax-server", "alop_tax"),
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
            # 1. Frozen spec Flyway baseline (if present for domain)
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
            if int_sql.exists():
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
        print("[PASS] All empty-DB extension tables verified cleanly")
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
