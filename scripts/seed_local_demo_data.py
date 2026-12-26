#!/usr/bin/env python3
"""Idempotent local demo seed script for alop-local-e2e (tenant 100).

Seeds:
1. alop_finance: 1 matched collection, 1 0.01 RMB mismatch collection + channel statement + reconciliation batch/exception
2. alop_payment: 1 PENDING_REVIEW withdraw_order (masked card) + 1 UNKNOWN withdraw_order
3. alop_operations: 1 PAID work_order_charge + 1 POOL work_order_dispatch for external technician grab pool
"""
from __future__ import annotations

import subprocess
import sys

CONTAINER = "alop-local-e2e-mysql-1"
PASSWORD = "root123456"

SQL_IAM = """
INSERT IGNORE INTO permission (id, permission_code, permission_name, module_code)
VALUES
  (4015, 'reconciliation:handle', 'Handle Reconciliation Center', 'finance'),
  (4016, 'payment:refund:approve', 'Approve Refunds and Withdraws', 'payment'),
  (4017, 'ap:supplier:manage', 'Manage Suppliers', 'ap'),
  (4018, 'ap:supplier:view', 'View Suppliers', 'ap'),
  (4019, 'ap:payable:view', 'View Payables', 'ap'),
  (4020, 'ap:payout:execute', 'Execute AP Payout Bridge', 'ap'),
  (4021, 'owner:manage', 'Manage Owners', 'owner'),
  (4022, 'owner:view', 'View Owners', 'owner'),
  (4023, 'owner:settlement:calculate', 'Calculate Owner Settlements', 'owner'),
  (4024, 'owner:settlement:approve', 'Approve Owner Settlements', 'owner');

INSERT IGNORE INTO role_permission (role_id, permission_id)
VALUES
  (3001, 4015),
  (3001, 4016),
  (3001, 4017),
  (3001, 4018),
  (3001, 4019),
  (3001, 4020),
  (3001, 4021),
  (3001, 4022),
  (3001, 4023),
  (3001, 4024);
"""

SQL_FINANCE = """
INSERT IGNORE INTO collection_record
  (id, tenant_id, collection_no, customer_id, collection_type, source_type, source_id, currency, amount, allocated_amount, unallocated_amount, collection_date, status, version)
VALUES
  (991001, 100, 'COL-DEMO-MATCH', 300, 'RECEIPT', 'PAYMENT', 881001, 'CNY', 3200.00, 3200.00, 0.00, '2026-12-23 10:00:00', 'ALLOCATED', 0),
  (991002, 100, 'COL-DEMO-DIFF',  300, 'RECEIPT', 'PAYMENT', 881002, 'CNY', 1000.00, 0.00, 1000.00, '2026-12-23 11:00:00', 'OPEN', 0);

INSERT IGNORE INTO channel_statement (id, tenant_id, channel, statement_date, status)
VALUES (992001, 100, 'WECHAT', '2026-12-23', 'IMPORTED');

INSERT IGNORE INTO channel_statement_item
  (id, tenant_id, statement_id, channel_trade_no, merchant_order_no, trade_type, amount, currency, status, occurred_at)
VALUES
  (992101, 100, 992001, 'WX-DEMO-OK',   'COL-DEMO-MATCH', 'PAYMENT', 3200.00, 'CNY', 'SUCCEEDED', '2026-12-23 10:00:00'),
  (992102, 100, 992001, 'WX-DEMO-DIFF', 'COL-DEMO-DIFF',  'PAYMENT', 1000.01, 'CNY', 'SUCCEEDED', '2026-12-23 11:00:00');

INSERT IGNORE INTO reconciliation_batch
  (id, tenant_id, batch_no, channel, statement_date, status, total_channel_count, total_local_count, matched_count, exception_count, started_at, finished_at)
VALUES
  (993001, 100, 'REC-WECHAT-2026-12-23-DEMO', 'WECHAT', '2026-12-23', 'EXCEPTION', 2, 2, 1, 1, '2026-12-24 09:30:00', '2026-12-24 09:30:05');

INSERT IGNORE INTO reconciliation_exception
  (id, tenant_id, exception_no, exception_type, severity, business_type, business_id, channel_payload, local_payload, status)
VALUES
  (993101, 100, 'REX-DEMO-DIFF-001', 'AMOUNT_MISMATCH', 'CRITICAL', 'COLLECTION', 991002,
   '{"channelTradeNo":"WX-DEMO-DIFF","amount":"1000.01"}',
   '{"collectionNo":"COL-DEMO-DIFF","amount":"1000.00"}',
   'OPEN');
"""

SQL_PAYMENT = """
INSERT IGNORE INTO withdraw_order
  (id, tenant_id, withdraw_no, applicant_user_id, source_type, source_id, channel, merchant_mode, credential_ref, amount, currency, payee_name, payee_account_masked, payee_bank_name, status, version, created_at, updated_at)
VALUES
  (994001, 100, 'WD-DEMO-REVIEW', 5001, 'DEPOSIT_REFUND', 700, 'BANK_FALLBACK', 'TENANT_DIRECT', 'secret://tenant/100/bank', 6000.00, 'CNY', 'Demo User', '****1234', 'ICBC', 'PENDING_REVIEW', 0, '2026-12-24 09:00:00', '2026-12-24 09:00:00'),
  (994002, 100, 'WD-DEMO-UNK',    5002, 'TECHNICIAN_COMMISSION', 995001, 'ALIPAY_TRANSFER', 'TENANT_DIRECT', 'secret://tenant/100/alipay', 320.00, 'CNY', 'Demo Tech', '****5678', NULL, 'UNKNOWN', 1, '2026-12-24 09:10:00', '2026-12-24 09:10:00');
"""

SQL_OPERATIONS = """
INSERT IGNORE INTO work_order_charge
  (id, tenant_id, work_order_id, charge_mode, payer_type, responsibility_reason, material_fee, labor_fee, total_amount, vendor_settle_amount, currency, payment_status, version, updated_at)
VALUES
  (995101, 100, 995001, 'PAID', 'TENANT', 'Door lock replacement', 150.00, 120.00, 270.00, 100.00, 'CNY', 'QUOTED', 0, '2026-12-24 08:30:00');

INSERT IGNORE INTO work_order_dispatch
  (id, tenant_id, work_order_id, dispatch_mode, assignee_type, status, respond_deadline_at, warranty_days, version, updated_at)
VALUES
  (995201, 100, 995001, 'POOL', 'EXTERNAL_FREELANCER', 'OFFERED', '2026-12-25 12:00:00', 30, 0, '2026-12-24 08:35:00');
"""


def exec_sql(db: str, sql: str) -> None:
    res = subprocess.run(
        ["docker", "exec", "-i", CONTAINER, "mysql", "-uroot", f"-p{PASSWORD}", db],
        input=sql.encode("utf-8"),
        capture_output=True,
    )
    if res.returncode != 0:
        print(f"[FAIL] {db}: {res.stderr.decode('utf-8', 'ignore')}", file=sys.stderr)
        sys.exit(1)
    print(f"[SEEDED] {db}")


def main() -> None:
    exec_sql("alop_iam", SQL_IAM)
    exec_sql("alop_finance", SQL_FINANCE)
    exec_sql("alop_payment", SQL_PAYMENT)
    exec_sql("alop_operations", SQL_OPERATIONS)
    print("[PASS] All local demo records seeded idempotently for tenant 100")


if __name__ == "__main__":
    main()
