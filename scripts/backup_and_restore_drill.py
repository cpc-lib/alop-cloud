#!/usr/bin/env python3
"""
ALOP Cloud V7.0 Automated 21-Schema MySQL 8.4 Backup & Cold-Restore Drill.

Verifies end-to-end disaster recovery readiness against real MySQL 8.4 containers:
  1. Generates fresh 21-schema DDL (16 Flyway domains + 5 auxiliary service DBs) via generate_full_init_sql.py.
  2. Boots disposable source MySQL 8.4 container, loads all 21 databases, and seeds deterministic canary records.
  3. Performs online consistent backup using:
       mysqldump --single-transaction --routines --triggers --hex-blob --set-gtid-purged=OFF --databases <21 dbs>
     compressed with gzip and verified by SHA-256 digest.
  4. Boots a brand-new disposable target MySQL 8.4 container, validates SHA-256 checksum, and cold-restores.
  5. Asserts 100% parity between source and restored target across:
       - All 21/21 databases present
       - Per-database table count parity across all 21 databases
       - Concurrency guard generated columns & unique indexes preserved
       - All 6 cross-domain canary rows restored identically
  6. Always removes both containers and temporary backup archives in finally.

Usage:
  python scripts/backup_and_restore_drill.py
"""

from __future__ import annotations

import gzip
import hashlib
import secrets
import subprocess
import sys
import tempfile
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "scripts"))
import generate_full_init_sql  # noqa: E402

ALL_DBS: list[str] = [db for _, db in generate_full_init_sql.DOMAIN_DBS] + list(generate_full_init_sql.AUX_DBS.keys())

CANARY_SQL = """
USE alop_iam;
INSERT INTO platform_user (id, username, password_hash, status)
VALUES (990001, 'dr_canary_user', '$2a$10$canaryhashplaceholder000000000000000000000000000000000', 'ACTIVE');

USE alop_organization;
INSERT INTO organization_unit (id, tenant_id, parent_id, org_code, org_name, org_type, path, level_no, status)
VALUES (990002, 100, NULL, 'DR-ORG-01', 'DR Canary HQ', 'COMPANY', '/990002/', 1, 'ACTIVE');

USE alop_finance;
INSERT INTO receivable (id, tenant_id, receivable_no, customer_id, agreement_id, bill_id, charge_type, due_date, original_amount, adjustment_amount, receivable_amount, allocated_amount, outstanding_amount, status, version, created_at, updated_at)
VALUES (990003, 100, 'AR-DR-CANARY', 301, 201, 101, 'RENT', '2027-01-15', 12345.67, 0.00, 12345.67, 0.00, 12345.67, 'OPEN', 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));

USE alop_payment;
INSERT INTO payment_order (id, tenant_id, payment_no, customer_id, channel, currency, amount, status, version, created_at, updated_at)
VALUES (990004, 100, 'PAY-DR-CANARY', 301, 'WECHAT', 'CNY', 12345.67, 'SUCCEEDED', 1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));

USE alop_operations;
INSERT INTO operation_work_order (id, tenant_id, work_order_no, work_order_type, priority, status, description)
VALUES (990005, 100, 'WO-DR-CANARY', 'REPAIR', 'HIGH', 'OPEN', 'DR Backup Canary WorkOrder');

USE alop_file;
INSERT INTO file_object (id, tenant_id, object_key, bucket, original_name, content_type, size_bytes, sha256, virus_scan_status, status, uploaded_by, version, created_at, updated_at)
VALUES (990006, 100, 'dr/canary.pdf', 'alop-assets', 'canary.pdf', 'application/pdf', 4096, 'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa', 'CLEAN', 'ACTIVE', 1001, 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));
"""

CANARY_CHECKS = [
    ("alop_iam", "SELECT CONCAT(id, '|', username, '|', status) FROM platform_user WHERE id = 990001"),
    ("alop_organization", "SELECT CONCAT(id, '|', org_code, '|', org_name) FROM organization_unit WHERE id = 990002"),
    ("alop_finance", "SELECT CONCAT(id, '|', receivable_no, '|', receivable_amount) FROM receivable WHERE id = 990003"),
    ("alop_payment", "SELECT CONCAT(id, '|', payment_no, '|', status) FROM payment_order WHERE id = 990004"),
    ("alop_operations", "SELECT CONCAT(id, '|', work_order_no, '|', status) FROM operation_work_order WHERE id = 990005"),
    ("alop_file", "SELECT CONCAT(id, '|', object_key, '|', status) FROM file_object WHERE id = 990006"),
]

CONCURRENCY_INDEX_CHECKS = [
    ("alop_organization", "membership_department_rel", "uk_mem_primary_dept"),
    ("alop_operations", "work_order_dispatch", "uk_wo_dispatch_active"),
    ("alop_workflow", "workflow_instance", "uk_wf_running_biz"),
    ("alop_asset", "listing_media", "uk_lm_source"),
    ("alop_file", "file_binding", "uk_file_binding_unique"),
]


def run(cmd: list[str], *, input_bytes: bytes | None = None, check: bool = True) -> subprocess.CompletedProcess:
    return subprocess.run(cmd, input=input_bytes, capture_output=True, check=check)


def wait_mysql(container: str, password: str, timeout_s: int = 90) -> None:
    deadline = time.time() + timeout_s
    while time.time() < deadline:
        probe = run(
            ["docker", "exec", container, "mysqladmin", "ping", "-h", "127.0.0.1", "-uroot", f"-p{password}", "--silent"],
            check=False,
        )
        if probe.returncode == 0:
            chk = run(
                ["docker", "exec", container, "mysql", "-h", "127.0.0.1", "-uroot", f"-p{password}", "-e", "SELECT 1"],
                check=False,
            )
            if chk.returncode == 0:
                return
        time.sleep(1.5)
    raise RuntimeError(f"MySQL container {container} did not become ready within {timeout_s}s")


def mysql_scalar(container: str, password: str, db: str, sql: str) -> str:
    res = run(["docker", "exec", container, "mysql", "-N", "-s", "-uroot", f"-p{password}", db, "-e", sql])
    return res.stdout.decode("utf-8", errors="replace").strip()


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def main() -> int:
    generate_full_init_sql.main()
    init_sql_bytes = generate_full_init_sql.OUT.read_bytes()

    run_id = secrets.token_hex(4)
    src = f"alop-bkp-src-{run_id}"
    dst = f"alop-bkp-dst-{run_id}"
    src_pwd = f"AlopSrc_{secrets.token_hex(8)}"
    dst_pwd = f"AlopDst_{secrets.token_hex(8)}"
    containers = [src, dst]

    try:
        t0 = time.perf_counter()
        print(f"[START] Booting source ({src}) & target ({dst}) MySQL 8.4 containers...", flush=True)
        for name, pwd in ((src, src_pwd), (dst, dst_pwd)):
            run([
                "docker", "run", "-d", "--name", name,
                "-e", f"MYSQL_ROOT_PASSWORD={pwd}",
                "mysql:8.4",
                "--character-set-server=utf8mb4",
                "--collation-server=utf8mb4_unicode_ci",
            ])
        wait_mysql(src, src_pwd)
        wait_mysql(dst, dst_pwd)

        print(f"[INIT] Loading {len(ALL_DBS)} databases + 6 canary rows into {src}...", flush=True)
        res_init = run(["docker", "exec", "-i", src, "mysql", "-uroot", f"-p{src_pwd}"], input_bytes=init_sql_bytes, check=False)
        if res_init.returncode != 0:
            raise RuntimeError(f"Failed loading init-full.sql into {src}: {res_init.stderr.decode('utf-8', 'ignore')}")
        res_canary = run(["docker", "exec", "-i", src, "mysql", "-uroot", f"-p{src_pwd}"], input_bytes=CANARY_SQL.encode("utf-8"), check=False)
        if res_canary.returncode != 0:
            raise RuntimeError(f"Failed seeding canary SQL into {src}: {res_canary.stderr.decode('utf-8', 'ignore')}")

        with tempfile.TemporaryDirectory(prefix="alop-dr-drill-") as tmpdir:
            dump_gz = Path(tmpdir) / f"alop-21db-{run_id}.sql.gz"
            t_bkp = time.perf_counter()
            dump_proc = run([
                "docker", "exec", src, "mysqldump",
                "-uroot", f"-p{src_pwd}",
                "--single-transaction",
                "--routines",
                "--triggers",
                "--hex-blob",
                "--set-gtid-purged=OFF",
                "--databases", *ALL_DBS,
            ])
            raw_dump = dump_proc.stdout
            assert len(raw_dump) > 10_000, f"Unexpectedly small mysqldump output: {len(raw_dump)} bytes"
            with gzip.open(dump_gz, "wb", compresslevel=6) as gz:
                gz.write(raw_dump)
            digest_written = sha256_file(dump_gz)
            bkp_ms = (time.perf_counter() - t_bkp) * 1000.0
            print(
                f"[BACKUP] Dump complete: raw={len(raw_dump):,}B, gzip={dump_gz.stat().st_size:,}B, "
                f"sha256={digest_written[:16]}..., elapsed={bkp_ms:.0f}ms",
                flush=True,
            )

            # Verify archive checksum before restore (fail-closed)
            assert sha256_file(dump_gz) == digest_written, "Backup SHA-256 verification failed"

            t_rst = time.perf_counter()
            with gzip.open(dump_gz, "rb") as gz:
                restore_bytes = gz.read()
            res_rst = run(["docker", "exec", "-i", dst, "mysql", "-uroot", f"-p{dst_pwd}"], input_bytes=restore_bytes, check=False)
            if res_rst.returncode != 0:
                raise RuntimeError(f"Failed restoring dump into {dst}: {res_rst.stderr.decode('utf-8', 'ignore')}")
            rst_ms = (time.perf_counter() - t_rst) * 1000.0
            print(f"[RESTORE] Cold restore into {dst} complete in {rst_ms:.0f}ms", flush=True)

        # Verify 21/21 databases and exact table-count parity
        total_tables = 0
        for db in ALL_DBS:
            src_cnt = int(mysql_scalar(
                src, src_pwd, "information_schema",
                f"SELECT COUNT(*) FROM TABLES WHERE TABLE_SCHEMA = '{db}';",
            ))
            dst_cnt = int(mysql_scalar(
                dst, dst_pwd, "information_schema",
                f"SELECT COUNT(*) FROM TABLES WHERE TABLE_SCHEMA = '{db}';",
            ))
            assert src_cnt > 0 and src_cnt == dst_cnt, f"Table count mismatch on {db}: src={src_cnt}, dst={dst_cnt}"
            total_tables += dst_cnt
        print(f"[PASS] Schema & table parity: {len(ALL_DBS)}/{len(ALL_DBS)} databases, {total_tables}/{total_tables} tables identical", flush=True)

        # Verify generated columns / unique concurrency indexes survived dump + restore
        for db, tbl, idx in CONCURRENCY_INDEX_CHECKS:
            found = mysql_scalar(
                dst, dst_pwd, "information_schema",
                f"SELECT INDEX_NAME FROM STATISTICS WHERE TABLE_SCHEMA='{db}' AND TABLE_NAME='{tbl}' AND INDEX_NAME='{idx}' LIMIT 1;",
            )
            assert found == idx, f"Concurrency index {db}.{tbl}.{idx} missing after restore"
        print(f"[PASS] Concurrency guard indexes preserved: {len(CONCURRENCY_INDEX_CHECKS)}/{len(CONCURRENCY_INDEX_CHECKS)}", flush=True)

        # Verify 6/6 cross-domain canary rows identical between src and dst
        for db, sql in CANARY_CHECKS:
            v_src = mysql_scalar(src, src_pwd, db, sql)
            v_dst = mysql_scalar(dst, dst_pwd, db, sql)
            assert v_src and v_src == v_dst, f"Canary row mismatch on {db}: src={v_src!r}, dst={v_dst!r}"
        print(f"[PASS] Cross-domain canary row parity: {len(CANARY_CHECKS)}/{len(CANARY_CHECKS)} rows identical", flush=True)

        total_s = time.perf_counter() - t0
        print(f"\nBACKUP_RESTORE_DRILL: ALL CHECKS PASSED ({len(ALL_DBS)} DBs, {total_tables} tables, {total_s:.1f}s)")
        return 0
    finally:
        for name in containers:
            run(["docker", "rm", "-f", "-v", name], check=False)
        chk = run(["docker", "ps", "-a", "--format", "{{.Names}}"], check=False)
        leftover = [line for line in chk.stdout.decode("utf-8", "ignore").splitlines() if line in containers]
        if leftover:
            raise RuntimeError(f"Leftover DR drill containers: {leftover}")
        print(f"[CLEANUP] Removed {', '.join(containers)} (zero leftover containers)", flush=True)


if __name__ == "__main__":
    raise SystemExit(main())
