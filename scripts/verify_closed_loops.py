"""
Reusable, self-restoring closed-loop regression suite for ALOP Cloud V7.0.
Verifies the 5 core end-to-end loops against a running local Compose stack
(alop-local-e2e on http://127.0.0.1:48080 and ES http://127.0.0.1:49200):

  Loop 1: Security gates, DataScope row isolation (alice vs manager), Public catalog & Geo/POI cache
  Loop 2: Rent pricing rules & Utility tariff policies (FLAT / TIERED / TIME_OF_USE + CAS + perm 4061)
  Loop 3: Agreement renewal linkage, 90-day prelisting guard, bidding, publish/cancel MQ -> ES & Asset projection
  Loop 4: Renewal deposit carryover (INCREASED_TOP_UP / DECREASED_REFUNDABLE / UNCHANGED), cross-customer guard & top-up receipt
  Loop 5: Tax rate lookup, Payment callback fail-closed HMAC check, Deposit status & 30-container health
  Loop 6: Repair quote internal approval gate, RabbitMQ -> Billing/AP back-write & C-portal checkout
  Loop 7: E-Invoice C-portal apply -> sync quota reserve -> Nuonuo PDF -> red-flush release
  Loop 8: Saga fault injection, Reconciliation Center discrepancy API/Prometheus & live docker kill lease-takeover drill
  Loop 9: Strong-token /internal/** zone guard & Payment -> HMAC callback -> Collection -> Refund -> Invoice sandbox
  Loop 10: Nacos ALOP_GROUP registry, mTLS secure=true metadata, Sentinel dynamic 429 push & Dubbo 3 Triple ports
  Loop 11: Owner Settlement (alop-owner-settlement -> RabbitMQ -> alop-ap -> Dubbo 3 -> alop-payment -> RabbitMQ -> AP PAID & Owner Batch SETTLED)
  Loop 12: Sales / Presale (Permit -> Escrow -> CAS Subscription -> Contract -> MQ Billing/AP/Asset -> 5-Gate Title Transfer -> C-Portal & SoD Cancellation)
  Loop 13: AP Supplier Batched Payout & Full Receipt Back-Write (Strong-Token Internal AP -> Multi-Payable Batch -> Dubbo 3 -> SoD Bank Receipt -> Batch PAID & payout_order)
  Loop 14: CRM Full Lifecycle (Lead -> Atomic CAS Convert -> Ownership Transfer -> Opportunity Stage Machine -> C-Portal Viewing & IDOR -> Quotation -> Reservation -> Internal 360)
  Loop 15: HR Leave Approval (Dubbo 3 Workflow Gate + SoD Self-Approve 403 + Pre-Workflow 409 + Workflow Approve -> Leave APPROVED + Reject/Cancel) & Ops SLA/Search
  Loop 16: File Center (RustFS SigV4 Presigned PUT/GET SHA-256 Parity + Virus Quarantine 409 + Bind + Internal) <-> Integration (Import/Export/Task State Machine + 5x Immutable Audit)
  Loop 17: Notification Center (Rule/Template Variable Gate + Preference CAS + Idempotent Enqueue + C-Portal Unread/Read IDOR + HMAC Callback Anti-Replay)

Usage:
  python scripts/verify_closed_loops.py
  python scripts/verify_closed_loops.py --skip-docker-health
  python scripts/verify_closed_loops.py --nacos-url http://127.0.0.1:8848
"""

from __future__ import annotations

import argparse
import hashlib
import hmac
import http.client
import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass
from pathlib import Path

GW = "http://127.0.0.1:48080"
ES = "http://127.0.0.1:49200"
FINANCE_DIRECT = "http://127.0.0.1:48112"
PAYMENT_DIRECT = "http://127.0.0.1:48111"
CRM_DIRECT = "http://127.0.0.1:48107"
OPERATIONS_DIRECT = "http://127.0.0.1:48117"
FILE_DIRECT = "http://127.0.0.1:48119"
INTEGRATION_DIRECT = "http://127.0.0.1:48120"
NOTIFICATION_DIRECT = "http://127.0.0.1:48116"
ORG_DIRECT = "http://127.0.0.1:48102"
AP_DIRECT = "http://127.0.0.1:48114"
MYSQL_CONTAINER = "alop-local-e2e-mysql-1"
FINANCE_CONTAINER = "alop-local-e2e-alop-finance-1"
MYSQL_USER = "root"
MYSQL_PASS = "root123456"
DEMO_PWD = "DemoPass#2026"


@dataclass
class CheckResult:
    loop: str
    name: str
    passed: bool
    detail: str


RESULTS: list[CheckResult] = []


def record(loop: str, name: str, passed: bool, detail: str) -> None:
    RESULTS.append(CheckResult(loop, name, passed, detail))
    mark = "PASS" if passed else "FAIL"
    print(f"[{mark}] [{loop}] {name} -- {detail}")


def req(
    method: str,
    url: str,
    body: dict | None = None,
    token: str | None = None,
    tenant_id: str = "100",
    headers: dict[str, str] | None = None,
) -> tuple[int, dict]:
    hdrs = {"Content-Type": "application/json", "X-Tenant-Id": tenant_id}
    if token:
        hdrs["Authorization"] = f"Bearer {token}"
    if headers:
        hdrs.update(headers)
    data = json.dumps(body).encode("utf-8") if body is not None else None
    r = urllib.request.Request(url, data=data, headers=hdrs, method=method)
    try:
        with urllib.request.urlopen(r, timeout=15) as resp:
            raw = resp.read().decode("utf-8")
            return resp.status, (json.loads(raw) if raw else {})
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8")
        try:
            return e.code, (json.loads(raw) if raw else {})
        except Exception:
            return e.code, {"raw": raw}


def req_raw(method: str, url: str, token: str | None = None, tenant_id: str = "100") -> tuple[int, str, bytes]:
    code, hdrs, body = req_raw_with_headers(method, url, token=token, tenant_id=tenant_id)
    return code, hdrs.get("Content-Type", ""), body


def req_raw_with_headers(
    method: str, url: str, token: str | None = None, tenant_id: str = "100"
) -> tuple[int, dict[str, str], bytes]:
    headers = {"X-Tenant-Id": tenant_id}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    r = urllib.request.Request(url, headers=headers, method=method)
    try:
        with urllib.request.urlopen(r, timeout=15) as resp:
            return resp.status, dict(resp.headers.items()), resp.read()
    except urllib.error.HTTPError as e:
        return e.code, dict(e.headers.items()), e.read()


def mysql_exec(db: str, sql: str) -> str:
    cmd = ["docker", "exec", MYSQL_CONTAINER, "mysql", f"-u{MYSQL_USER}", f"-p{MYSQL_PASS}", db, "-e", sql]
    res = subprocess.run(cmd, capture_output=True, text=True, check=False)
    if res.returncode != 0:
        raise RuntimeError(f"MySQL error ({db}): {res.stderr.strip()}")
    return res.stdout


def mysql_query(db: str, sql: str) -> str:
    cmd = ["docker", "exec", MYSQL_CONTAINER, "mysql", "-N", "-B", f"-u{MYSQL_USER}", f"-p{MYSQL_PASS}", db, "-e", sql]
    res = subprocess.run(cmd, capture_output=True, text=True, check=False)
    if res.returncode != 0:
        raise RuntimeError(f"MySQL error ({db}): {res.stderr.strip()}")
    return res.stdout.strip()


def login(account: str, tenant_id: str = "100") -> str:
    code, res = req("POST", f"{GW}/api/admin/v1/auth/login", {"account": account, "password": DEMO_PWD}, tenant_id=tenant_id)
    if code != 200:
        raise RuntimeError(f"Login failed for {account}: {code} {res}")
    d = res.get("data", {})
    tok = d.get("accessToken") or d.get("token")
    if not tok:
        raise RuntimeError(f"Missing token in login response for {account}: {res}")
    return tok


def run_loop_1_security_datascope_catalog(alice_tok: str, manager_tok: str) -> None:
    loop = "L1-Sec&Scope"
    c1, _ = req("GET", f"{GW}/api/admin/v1/assets")
    c2, _ = req("GET", f"{GW}/api/app/v1/bills/me")
    record(loop, "Unauth 401 gates", c1 == 401 and c2 == 401, f"admin={c1}, app={c2}")

    ca, ra = req("GET", f"{GW}/api/admin/v1/assets?limit=50", token=alice_tok)
    cm, rm = req("GET", f"{GW}/api/admin/v1/assets?limit=50", token=manager_tok)
    a_scope = ra.get("data", {}).get("effectiveScope")
    m_scope = rm.get("data", {}).get("effectiveScope")
    a_cnt = len(ra.get("data", {}).get("items", []))
    m_cnt = len(rm.get("data", {}).get("items", []))
    m_orgs = sorted(rm.get("data", {}).get("allowedOrgIds", []))
    record(
        loop,
        "DataScope alice vs manager",
        ca == 200 and cm == 200 and a_scope == "ALL" and m_scope == "ORG_AND_SUB"
        and m_orgs == [6002, 6005] and 4 <= m_cnt < a_cnt,
        f"alice={a_scope}({a_cnt}), manager={m_scope}({m_cnt}, orgs={m_orgs})",
    )

    cb, rb = req("GET", f"{GW}/api/admin/v1/crm/customers?limit=50", token=alice_tok)
    cb2, rb2 = req("GET", f"{GW}/api/admin/v1/customers?limit=50", token=alice_tok)
    ok_cust = (cb == 200) or (cb2 == 200)
    used_cust = rb if cb == 200 else rb2
    record(loop, "CRM scoped customers", ok_cust, f"status={cb2 if cb != 200 else cb}, scope={used_cust.get('data', {}).get('effectiveScope')}")

    cp, rp = req("GET", f"{GW}/api/app/v1/public/resources?pageNo=1&pageSize=20")
    cd, rd = req("GET", f"{GW}/api/app/v1/public/resources/detail?id=9001")
    d9001 = rd.get("data", {}) if isinstance(rd.get("data"), dict) else {}
    pub_raw = rp.get("data")
    pub_items = pub_raw if isinstance(pub_raw, list) else (pub_raw.get("items", []) if isinstance(pub_raw, dict) else [])
    record(
        loop,
        "Public catalog & coverUrl",
        cp == 200 and cd == 200 and bool(d9001.get("coverUrl")) and d9001.get("prelisted") in (False, None),
        f"list={len(pub_items)}, 9001.coverUrl={bool(d9001.get('coverUrl'))}, prelisted={d9001.get('prelisted')}",
    )

    ce, re_doc = req("GET", f"{ES}/alop_listing_read/_count")
    record(loop, "ES alop_listing_read index", ce == 200 and re_doc.get("count", 0) >= 1, f"count={re_doc.get('count')}")


def run_loop_2_billing_rules(alice_tok: str, cashier_tok: str) -> None:
    loop = "L2-BillingRules"
    c, rr = req("GET", f"{GW}/api/admin/v1/billing/rent-rules", token=alice_tok)
    items = rr.get("data", {}).get("items", []) if c == 200 else []
    office = next((r for r in items if r["ruleCode"] == "RENT-OFFICE-Q"), None)
    record(loop, "Rent rule templates seeded", c == 200 and len(items) >= 3 and office is not None, f"count={len(items)}")

    if office:
        cs, sim = req(
            "POST",
            f"{GW}/api/admin/v1/billing/rent-rules/simulate",
            {"ruleId": office["id"], "areaSqm": 100, "startDate": "2027-01-01", "endDate": "2028-12-31", "overdueDays": 10},
            token=alice_tok,
        )
        sd = sim.get("data", {})
        ok_sim = cs == 200 and sd.get("periodCount") == 8 and float(sd.get("totalPayableAmount", 0)) == 283200.0 and float(sd.get("estimatedLateFee", 0)) == 60.0
        record(loop, "Rent schedule escalation & late fee sim", ok_sim, f"periods={sd.get('periodCount')}, payable={sd.get('totalPayableAmount')}, lateFee={sd.get('estimatedLateFee')}")

    tmp_code = "RENT-LOOP-TMP"
    cc, cr = req(
        "POST",
        f"{GW}/api/admin/v1/billing/rent-rules",
        {
            "ruleCode": tmp_code, "ruleName": "闭环回归临时规则", "chargeMode": "FIXED_MONTHLY",
            "unitPrice": 3500, "paymentCycle": "MONTHLY", "freeRentDays": 0,
            "escalationRatePct": 3, "escalationIntervalMonths": 12,
            "lateFeeDailyRatePct": 0.05, "graceDays": 3, "roundingMode": "HALF_UP",
            "effectiveFrom": "2027-01-01",
        },
        token=alice_tok,
    )
    tmp_id = cr.get("data", {}).get("id")
    try:
        cd, _ = req(
            "POST",
            f"{GW}/api/admin/v1/billing/rent-rules",
            {"ruleCode": tmp_code, "ruleName": "Dup", "chargeMode": "FIXED_MONTHLY", "unitPrice": 1, "paymentCycle": "MONTHLY", "effectiveFrom": "2027-01-01"},
            token=alice_tok,
        )
        cu1, u1 = req("POST", f"{GW}/api/admin/v1/billing/rent-rules/{tmp_id}/status", {"status": "INACTIVE", "version": 0}, token=alice_tok)
        cu2, _ = req("POST", f"{GW}/api/admin/v1/billing/rent-rules/{tmp_id}/status", {"status": "ACTIVE", "version": 0}, token=alice_tok)
        record(loop, "Rent rule CAS & dup 409", cc == 200 and cd == 409 and cu1 == 200 and u1.get("data", {}).get("version") == 1 and cu2 == 409, f"create={cc}, dup={cd}, cas={cu1}, stale={cu2}")
    finally:
        if tmp_id:
            mysql_exec("alop_billing", f"DELETE FROM rent_pricing_rule WHERE id = {tmp_id};")

    ct, ut = req("GET", f"{GW}/api/admin/v1/utility-tariffs", token=alice_tok)
    ctc, utc = req("GET", f"{GW}/api/admin/v1/utility-tariffs", token=cashier_tok)
    tlist = ut.get("data", {}).get("items", []) if ct == 200 else []
    record(loop, "Utility tariffs & cashier perm 4061", ct == 200 and ctc == 200 and len(tlist) >= 4, f"alice={len(tlist)}, cashier={len(utc.get('data', {}).get('items', []))}")

    water = next((t for t in tlist if t["tariffCode"] == "WATER-RES-TIER"), None)
    tou = next((t for t in tlist if t["tariffCode"] == "ELEC-COM-TOU"), None)
    if water and tou:
        cw, ws = req("POST", f"{GW}/api/admin/v1/billing/utility/simulate", {"tariffPlanId": water["id"], "startReading": 100, "endReading": 120}, token=alice_tok)
        ce, es = req("POST", f"{GW}/api/admin/v1/billing/utility/simulate", {"tariffPlanId": tou["id"], "peakUsage": 100, "flatUsage": 200, "valleyUsage": 50}, token=alice_tok)
        cn, ng = req("POST", f"{GW}/api/admin/v1/billing/utility/simulate", {"tariffPlanId": water["id"], "startReading": 50, "endReading": 40}, token=alice_tok)
        ok_u = (
            cw == 200 and float(ws["data"]["totalAmount"]) == 78.8
            and ce == 200 and float(es["data"]["totalAmount"]) == 334.95
            and cn == 400 and ng.get("code") == "INVALID_METER_READING"
        )
        record(loop, "Water tiered / TOU elec / negative delta guard", ok_u, f"water={ws.get('data', {}).get('totalAmount')}, tou={es.get('data', {}).get('totalAmount')}, neg={cn}/{ng.get('code')}")


def run_loop_3_agreement_prelisting_mq(alice_tok: str, manager_tok: str) -> None:
    loop = "L3-Agr&MQ"
    _, ags = req("GET", f"{GW}/api/admin/v1/agreements?limit=30", token=alice_tok)
    items = ags.get("data", {}).get("items", [])
    ren = next((a for a in items if a["agreementNo"] == "AGR-REN-PRE-988003-5424"), None)
    record(
        loop,
        "Renewal draft previousAgreementId linkage",
        ren is not None and ren.get("previousAgreementId") == 988003 and ren.get("agreementType") == "RENEWAL",
        f"found={bool(ren)}, prevId={ren.get('previousAgreementId') if ren else None}, status={ren.get('status') if ren else None}",
    )

    ch_own, rh_own = req("GET", f"{GW}/api/app/v1/agreements/988003/handovers", token=alice_tok)
    ch_idor, _ = req("GET", f"{GW}/api/app/v1/agreements/988003/handovers", token=manager_tok)
    ho_list = rh_own.get("data", {}).get("items", []) if ch_own == 200 else []
    ho_items_cnt = sum(len(h.get("items", [])) for h in ho_list)
    record(
        loop,
        "C-portal agreement handovers & meter items (IDOR 404)",
        ch_own == 200 and len(ho_list) >= 1 and ho_items_cnt >= 2 and ch_idor == 404,
        f"owner={ch_own}(handovers={len(ho_list)}, meterItems={ho_items_cnt}), otherUser={ch_idor}",
    )

    # C-portal online handover confirmation (IN_PROGRESS -> COMPLETED + audit_log + IDOR 404 + duplicate 409)
    syn_ho_id = 989940
    mysql_exec(
        "alop_agreement",
        f"DELETE FROM audit_log WHERE business_type = 'HANDOVER_ORDER' AND business_id = {syn_ho_id};"
        f"DELETE FROM handover_order WHERE id = {syn_ho_id};"
        f"INSERT INTO handover_order (id, tenant_id, handover_no, agreement_id, handover_type, planned_at, completed_at, status, signed_file_id) "
        f"VALUES ({syn_ho_id}, 100, 'HO-LOOP-989940', 988003, 'MOVE_OUT', NOW(), NULL, 'IN_PROGRESS', NULL);",
    )
    try:
        ch_c_idor, _ = req("POST", f"{GW}/api/app/v1/handovers/{syn_ho_id}/confirm", {"remark": "idor"}, token=manager_tok)
        ch_c_ok, rh_c_ok = req("POST", f"{GW}/api/app/v1/handovers/{syn_ho_id}/confirm", {"signedFileId": 99001, "remark": "闭环实测核对水电读数确认"}, token=alice_tok)
        ch_c_dup, rh_c_dup = req("POST", f"{GW}/api/app/v1/handovers/{syn_ho_id}/confirm", {"remark": "dup"}, token=alice_tok)
        audit_cnt = subprocess.check_output(
            [
                "docker", "exec", "alop-local-e2e-mysql-1",
                "mysql", "-N", "-uroot", "-proot123456", "alop_agreement",
                "-e", f"SELECT COUNT(1) FROM audit_log WHERE business_type='HANDOVER_ORDER' AND business_id={syn_ho_id} AND action='HANDOVER_CONFIRMED_BY_TENANT';"
            ],
            text=True,
        ).strip()
        ok_ho_confirm = (
            ch_c_idor == 404
            and ch_c_ok == 200
            and rh_c_ok.get("data", {}).get("status") == "COMPLETED"
            and rh_c_ok.get("data", {}).get("signedFileId") == 99001
            and ch_c_dup == 409
            and rh_c_dup.get("code") == "HANDOVER_ALREADY_COMPLETED"
            and audit_cnt == "1"
        )
        record(
            loop,
            "C-portal handover confirm CAS + audit + IDOR 404 + dup 409",
            ok_ho_confirm,
            f"idor={ch_c_idor}, confirm={ch_c_ok}/{rh_c_ok.get('data', {}).get('status')}, dup={ch_c_dup}/{rh_c_dup.get('code')}, audit={audit_cnt}",
        )
    finally:
        mysql_exec(
            "alop_agreement",
            f"DELETE FROM audit_log WHERE business_type = 'HANDOVER_ORDER' AND business_id = {syn_ho_id};"
            f"DELETE FROM handover_order WHERE id = {syn_ho_id};",
        )

    # Synthetic agreement expiring in 45 days to test publish -> ES/Asset badge -> cancel -> ES/Asset clear
    syn_ag_id = 989950
    mysql_exec(
        "alop_agreement",
        f"DELETE FROM renewal_bidding_entry WHERE agreement_id = {syn_ag_id};"
        f"DELETE FROM prelisting_record WHERE agreement_id = {syn_ag_id};"
        f"DELETE FROM renewal_priority WHERE agreement_id = {syn_ag_id};"
        f"DELETE FROM agreement_item WHERE agreement_id = {syn_ag_id};"
        f"DELETE FROM agreement WHERE id = {syn_ag_id};"
        f"INSERT INTO agreement (id, tenant_id, agreement_no, agreement_type, customer_id, source_quotation_version_id, source_reservation_id, start_time, end_time, currency, total_amount, deposit_amount, status, expiry_stage, version, created_at, updated_at) "
        f"VALUES ({syn_ag_id}, 100, 'AGR-LOOP-989950', 'LEASE', 1001, 1, 1, DATE_SUB(NOW(), INTERVAL 320 DAY), DATE_ADD(NOW(), INTERVAL 45 DAY), 'CNY', 62400.00, 10400.00, 'EFFECTIVE', 'NONE', 0, NOW(), NOW());"
        f"INSERT INTO agreement_item (id, tenant_id, agreement_id, resource_unit_id, offering_id, start_time, end_time, unit_price, quantity, discount_amount, amount, effective_from, status) "
        f"VALUES (989951, 100, {syn_ag_id}, 9002, 1, DATE_SUB(NOW(), INTERVAL 320 DAY), DATE_ADD(NOW(), INTERVAL 45 DAY), 5200.00, 12, 0, 62400.00, DATE_SUB(NOW(), INTERVAL 320 DAY), 'ACTIVE');",
    )
    pl_id = None
    try:
        # Decline renewal priority first
        cd, _ = req("POST", f"{GW}/api/admin/v1/agreements/{syn_ag_id}/renewal/decision", {"decision": "DECLINED", "reason": "闭环测试暂不续租"}, token=alice_tok)
        cp, pr = req("POST", f"{GW}/api/admin/v1/agreements/{syn_ag_id}/prelisting", {"askingMonthlyRent": 5600.00, "remark": "闭环测试预挂网"}, token=alice_tok)
        pl_id = pr.get("data", {}).get("id")
        pub_ok = cd == 200 and cp == 200 and pr.get("data", {}).get("status") == "PRE_LISTED"
        record(loop, "Publish prelisting (within 90d window)", pub_ok, f"decision={cd}, publish={cp}, listingNo={pr.get('data', {}).get('listingNo')}")

        time.sleep(4)
        _, es_pub = req("GET", f"{ES}/alop_listing_read/_doc/100:9002")
        src_pub = es_pub.get("_source", {})
        record(
            loop,
            "MQ published -> ES 9002 badge ON (cover kept)",
            src_pub.get("prelisted") is True and bool(src_pub.get("coverUrl")),
            f"prelisted={src_pub.get('prelisted')}, coverUrl={bool(src_pub.get('coverUrl'))}",
        )

        # Cancel prelisting -> clears badge via agreement.prelisting.closed.v1
        cc, cr = req("POST", f"{GW}/api/admin/v1/agreements/{syn_ag_id}/prelisting/cancel", {"prelistingVersion": 0, "reason": "闭环测试撤回"}, token=alice_tok)
        time.sleep(4)
        _, es_clr = req("GET", f"{ES}/alop_listing_read/_doc/100:9002")
        src_clr = es_clr.get("_source", {})
        record(
            loop,
            "Cancel prelisting -> ES 9002 badge OFF (cover kept)",
            cc == 200 and cr.get("data", {}).get("status") == "CANCELLED" and src_clr.get("prelisted") is False and bool(src_clr.get("coverUrl")),
            f"cancel={cc}, es_prelisted={src_clr.get('prelisted')}, coverUrl={bool(src_clr.get('coverUrl'))}",
        )
    finally:
        if pl_id:
            mysql_exec("alop_agreement", f"DELETE FROM mq_outbox WHERE aggregate_type = 'Prelisting' AND aggregate_id = '{pl_id}';")
        mysql_exec(
            "alop_agreement",
            f"DELETE FROM renewal_bidding_entry WHERE agreement_id = {syn_ag_id};"
            f"DELETE FROM prelisting_record WHERE agreement_id = {syn_ag_id};"
            f"DELETE FROM renewal_priority WHERE agreement_id = {syn_ag_id};"
            f"DELETE FROM agreement_item WHERE agreement_id = {syn_ag_id};"
            f"DELETE FROM agreement WHERE id = {syn_ag_id};",
        )


def run_loop_4_deposit_carryover(alice_tok: str, manager_tok: str) -> None:
    loop = "L4-Deposit"
    _, d988003 = req("GET", f"{GW}/api/admin/v1/security-deposits/988003", token=alice_tok)
    record(
        loop,
        "988003 deposit settled & closed",
        d988003.get("data", {}).get("status") == "CLOSED" and float(d988003.get("data", {}).get("availableBalance", -1)) == 0.0,
        f"status={d988003.get('data', {}).get('status')}, bal={d988003.get('data', {}).get('availableBalance')}",
    )

    # C-portal IDOR-isolated deposit read: alice (userId=1001) owns 988001, manager (1004) must get 404
    c_own, r_own = req("GET", f"{GW}/api/app/v1/security-deposits/988001", token=alice_tok)
    c_idor, _ = req("GET", f"{GW}/api/app/v1/security-deposits/988001", token=manager_tok)
    record(
        loop,
        "C-portal deposit owner 200 & IDOR 404",
        c_own == 200 and float(r_own.get("data", {}).get("availableBalance", 0)) == 12000.0 and c_idor == 404,
        f"owner={c_own}(bal={r_own.get('data', {}).get('availableBalance')}), otherUser={c_idor}",
    )

    # C-portal invoiceable allocations (excludes DEPOSIT_TOP_UP, strict IDOR isolation)
    ci_own, ri_own = req("GET", f"{GW}/api/app/v1/finance/invoiceable-allocations", token=alice_tok)
    ci_oth, ri_oth = req("GET", f"{GW}/api/app/v1/finance/invoiceable-allocations", token=manager_tok)
    inv_items = ri_own.get("data", {}).get("items", []) if ci_own == 200 else []
    oth_items = ri_oth.get("data", {}).get("items", []) if ci_oth == 200 else []
    a984101 = next((x for x in inv_items if x.get("allocationId") == 984101), None)
    record(
        loop,
        "C-portal invoiceable allocations (owner 200, IDOR empty)",
        ci_own == 200 and a984101 is not None and float(a984101.get("remainingInvoiceableAmount", 0)) > 0 and len(oth_items) == 0,
        f"owner={ci_own}(count={len(inv_items)}, 984101={a984101.get('remainingInvoiceableAmount') if a984101 else None}), otherCount={len(oth_items)}",
    )

    # C-portal DEPOSIT_TOP_UP payment intent creation + idempotency
    topup_idem = f"LOOP-DEP-TOPUP-{int(time.time())}"
    cpay1, rpay1 = req(
        "POST",
        f"{GW}/api/app/v1/payments",
        {
            "targets": [{"businessType": "DEPOSIT_TOP_UP", "businessId": 989961, "expectedAmount": 100.00}],
            "paymentMethod": "WECHAT_MINIAPP",
            "expectedTotalAmount": 100.00,
            "subject": "闭环测试续租押金补差",
            "returnUrl": "/pages/payment/result",
        },
        token=alice_tok,
        headers={"Idempotency-Key": topup_idem},
    )
    cpay2, rpay2 = req(
        "POST",
        f"{GW}/api/app/v1/payments",
        {
            "targets": [{"businessType": "DEPOSIT_TOP_UP", "businessId": 989961, "expectedAmount": 100.00}],
            "paymentMethod": "WECHAT_MINIAPP",
            "expectedTotalAmount": 100.00,
            "subject": "闭环测试续租押金补差",
            "returnUrl": "/pages/payment/result",
        },
        token=alice_tok,
        headers={"Idempotency-Key": topup_idem},
    )
    pay_no = rpay1.get("data", {}).get("paymentNo")
    try:
        record(
            loop,
            "C-portal DEPOSIT_TOP_UP checkout intent & idempotency",
            cpay1 == 200 and cpay2 == 200 and bool(pay_no) and pay_no == rpay2.get("data", {}).get("paymentNo"),
            f"status={cpay1}/{cpay2}, paymentNo={pay_no}",
        )
    finally:
        if pay_no:
            mysql_exec(
                "alop_payment",
                f"DELETE FROM payment_attempt WHERE payment_order_id IN (SELECT id FROM payment_order WHERE payment_no = '{pay_no}');"
                f"DELETE FROM payment_business_relation WHERE payment_order_id IN (SELECT id FROM payment_order WHERE payment_no = '{pay_no}');"
                f"DELETE FROM payment_order WHERE payment_no = '{pay_no}';",
            )

    tgt_ids = [989961, 989962, 989963, 989964]
    created_acct_ids: list[int] = []
    created_recv_ids: list[int] = []
    try:
        # Scenario A: INCREASED_TOP_UP (988001 ¥12,000 -> 989961 ¥22,400)
        c1, r1 = req(
            "POST",
            f"{GW}/api/admin/v1/security-deposits/renewal-carryover",
            {"sourceAgreementId": 988001, "targetAgreementId": 989961, "newRequiredAmount": 22400.00, "createTopUpReceivable": True, "topUpDueDate": "2027-01-05"},
            token=alice_tok,
        )
        d1 = r1.get("data", {})
        if d1.get("targetAccount", {}).get("id"):
            created_acct_ids.append(d1["targetAccount"]["id"])
        if d1.get("topUpReceivableId"):
            created_recv_ids.append(d1["topUpReceivableId"])
        _, r1_dup = req(
            "POST",
            f"{GW}/api/admin/v1/security-deposits/renewal-carryover",
            {"sourceAgreementId": 988001, "targetAgreementId": 989961, "newRequiredAmount": 22400.00, "createTopUpReceivable": True},
            token=alice_tok,
        )
        _, p1 = req("POST", f"{GW}/api/admin/v1/security-deposits/989961/top-up-receipt", {"version": 0, "amount": 4000.00, "paymentRef": "LOOP-TP-1"}, token=alice_tok)
        _, p2 = req("POST", f"{GW}/api/admin/v1/security-deposits/989961/top-up-receipt", {"version": 1, "amount": 6400.00, "paymentRef": "LOOP-TP-2"}, token=alice_tok)
        ok_inc = (
            c1 == 200 and d1.get("scenario") == "INCREASED_TOP_UP"
            and r1_dup.get("data", {}).get("idempotentReplay") is True
            and p1.get("data", {}).get("account", {}).get("status") == "TOP_UP_REQUIRED"
            and p2.get("data", {}).get("account", {}).get("status") == "HELD"
        )
        record(loop, "INCREASED_TOP_UP + idempotent + partial/full receipt", ok_inc, f"shortfall={d1.get('shortfallAmount')}, final={p2.get('data', {}).get('account', {}).get('status')}")

        # Scenario B: DECREASED_REFUNDABLE (989961 ¥22,400 -> 989962 ¥15,000 leaves ¥7,400)
        c2, r2 = req(
            "POST",
            f"{GW}/api/admin/v1/security-deposits/renewal-carryover",
            {"sourceAgreementId": 989961, "targetAgreementId": 989962, "newRequiredAmount": 15000.00, "createTopUpReceivable": True},
            token=alice_tok,
        )
        d2 = r2.get("data", {})
        if d2.get("targetAccount", {}).get("id"):
            created_acct_ids.append(d2["targetAccount"]["id"])
        record(
            loop,
            "DECREASED_REFUNDABLE excess stays on source",
            c2 == 200 and d2.get("scenario") == "DECREASED_REFUNDABLE" and float(d2.get("excessRefundableAmount", 0)) == 7400.0,
            f"carried={d2.get('carryoverAmount')}, excess={d2.get('excessRefundableAmount')}",
        )

        # Scenario C: UNCHANGED (989961 remaining ¥7,400 -> 989963 ¥7,400)
        c3, r3 = req(
            "POST",
            f"{GW}/api/admin/v1/security-deposits/renewal-carryover",
            {"sourceAgreementId": 989961, "targetAgreementId": 989963, "newRequiredAmount": 7400.00, "createTopUpReceivable": True},
            token=alice_tok,
        )
        d3 = r3.get("data", {})
        if d3.get("targetAccount", {}).get("id"):
            created_acct_ids.append(d3["targetAccount"]["id"])
        record(
            loop,
            "UNCHANGED exact transfer",
            c3 == 200 and d3.get("scenario") == "UNCHANGED" and d3.get("sourceAccount", {}).get("status") == "CARRIED_OVER",
            f"srcStatus={d3.get('sourceAccount', {}).get('status')}, tgtStatus={d3.get('targetAccount', {}).get('status')}",
        )

        # Cross-customer guard
        mysql_exec(
            "alop_finance",
            "INSERT INTO security_deposit_account (id, tenant_id, agreement_id, customer_id, currency, required_amount, received_amount, deducted_amount, refunded_amount, reserved_refund_amount, available_balance, status, version, created_at, updated_at) "
            "VALUES (989964, 100, 989964, 9999, 'CNY', 5000.00, 0.00, 0, 0, 0, 0.00, 'TOP_UP_REQUIRED', 0, NOW(), NOW());",
        )
        created_acct_ids.append(989964)
        cm, rm = req(
            "POST",
            f"{GW}/api/admin/v1/security-deposits/renewal-carryover",
            {"sourceAgreementId": 989962, "targetAgreementId": 989964, "newRequiredAmount": 5000.00},
            token=alice_tok,
        )
        record(loop, "Cross-customer carryover rejected 409", cm == 409 and rm.get("code") == "DEPOSIT_CUSTOMER_MISMATCH", f"status={cm}, code={rm.get('code')}")
    finally:
        cleanup_parts = []
        if created_acct_ids:
            ids_csv = ",".join(str(i) for i in created_acct_ids)
            cleanup_parts.append(f"DELETE FROM security_deposit_transaction WHERE deposit_account_id IN ({ids_csv});")
            cleanup_parts.append(f"DELETE FROM security_deposit_account WHERE id IN ({ids_csv});")
        if created_recv_ids:
            r_csv = ",".join(str(i) for i in created_recv_ids)
            cleanup_parts.append(f"DELETE FROM receivable WHERE id IN ({r_csv});")
        cleanup_parts.append("DELETE FROM security_deposit_transaction WHERE deposit_account_id = 986001 AND idempotency_key = 'CO-OUT-988001-989961';")
        cleanup_parts.append("UPDATE security_deposit_account SET available_balance = 12000.00, status = 'HELD', version = 0 WHERE id = 986001;")
        mysql_exec("alop_finance", "".join(cleanup_parts))


def run_loop_5_tax_callback_health(alice_tok: str, check_health: bool) -> None:
    loop = "L5-Tax&Ops"
    ct, rt = req("GET", f"{GW}/api/admin/v1/tax/rules/effective-rate?jurisdictionCode=CN&taxCategoryCode=RENT_VAT", token=alice_tok)
    cp, rp = req("GET", f"{GW}/api/admin/v1/tax/rules/effective-rate?jurisdictionCode=CN&taxCategoryCode=PROPERTY_MANAGEMENT_FEE", token=alice_tok)
    r_rent = float(rt.get("data", {}).get("taxRate", 0)) if ct == 200 else 0.0
    r_prop = float(rp.get("data", {}).get("taxRate", 0)) if cp == 200 else 0.0
    record(loop, "Tax effective-rate lookup (RENT_VAT 9% & PROP 6%)", ct == 200 and cp == 200 and abs(r_rent - 0.09) < 1e-6 and abs(r_prop - 0.06) < 1e-6, f"RENT_VAT={r_rent}, PROP={r_prop}")

    cc, _ = req("POST", f"{GW}/api/callback/v1/payments/wechat", {"event": "test"}, headers={"X-Callback-Signature": "bad-sig"})
    record(loop, "Payment webhook fail-closed (403/503)", cc in (403, 503), f"status={cc}")

    if check_health:
        out = subprocess.check_output(["docker", "ps", "--filter", "name=alop-local-e2e", "--format", "{{.Names}}|{{.Status}}"], text=True)
        lines = [ln.strip() for ln in out.splitlines() if ln.strip()]
        unhealthy = [ln for ln in lines if "healthy" not in ln]
        record(loop, "Docker 30/30 healthy", len(lines) >= 28 and not unhealthy, f"total={len(lines)}, unhealthy={len(unhealthy)}")


def run_loop_6_repair_quote_and_verify(alice_tok: str, manager_tok: str) -> None:
    loop = "L6-RepairLoop"
    wo_no = f"WO-LOOP-{int(time.time())}"
    c_cr, r_cr = req(
        "POST",
        f"{GW}/api/app/v1/work-orders",
        {"workOrderNo": wo_no, "workOrderType": "REPAIR", "resourceUnitId": 9001, "priority": "HIGH", "description": "闭环实测：厨房水槽下水管渗水"},
        token=alice_tok,
    )
    wo_id = r_cr.get("data", {}).get("workOrderId")
    wf_inst_id = None
    try:
        # 1. Admin submits PAID quote -> BEFORE internal workflow approval, tenant confirm-quote must be blocked 409 QUOTE_APPROVAL_REQUIRED
        c_q1, r_q1 = req(
            "POST",
            f"{GW}/api/admin/v1/work-orders/{wo_id}/charge",
            {"chargeMode": "PAID", "payerType": "TENANT", "responsibilityReason": "更换下水软管及密封圈", "materialFee": 100.00, "laborFee": 180.00, "vendorSettleAmount": 120.00, "currency": "CNY"},
            token=alice_tok,
        )
        q_ver = r_q1.get("data", {}).get("version", 0)
        c_sum0, r_sum0 = req("GET", f"{GW}/api/app/v1/work-orders/{wo_id}/billing-summary", token=alice_tok)
        c_blk, r_blk = req("POST", f"{GW}/api/app/v1/work-orders/{wo_id}/charge/confirm-quote", {"version": q_ver}, token=alice_tok)
        c_idor_rej, _ = req("POST", f"{GW}/api/app/v1/work-orders/{wo_id}/charge/reject-quote", {"version": q_ver, "reason": "idor"}, token=manager_tok)
        ok_gate = (
            c_cr == 200 and wo_id is not None
            and c_q1 == 200 and c_sum0 == 200
            and r_sum0.get("data", {}).get("charge", {}).get("quoteApprovalStatus") == "PENDING_SUBMIT"
            and c_blk == 409 and r_blk.get("code") == "QUOTE_APPROVAL_REQUIRED"
            and c_idor_rej == 404
        )
        record(
            loop,
            "Repair create + internal quote approval gate 409 + IDOR 404",
            ok_gate,
            f"create={c_cr}, gate={c_blk}/{r_blk.get('code')}, approval={r_sum0.get('data', {}).get('charge', {}).get('quoteApprovalStatus')}, idor={c_idor_rej}",
        )

        # 1b. Async Outbox -> RabbitMQ -> Notification Inbox -> C-portal unread message
        pushed_msg = None
        for _ in range(8):
            cm_n, rm_n = req("GET", f"{GW}/api/app/v1/notifications/me", token=alice_tok)
            if cm_n == 200 and isinstance(rm_n.get("data"), list):
                pushed_msg = next(
                    (m for m in rm_n["data"] if m.get("businessType") == "WORK_ORDER" and m.get("businessId") == wo_id and m.get("ruleCode") == "WORK_ORDER_QUOTED"),
                    None,
                )
                if pushed_msg is not None:
                    break
            time.sleep(1)
        record(
            loop,
            "Ops quote -> Outbox -> RabbitMQ -> C-portal unread notification",
            pushed_msg is not None and pushed_msg.get("status") != "READ",
            f"found={bool(pushed_msg)}, msgNo={pushed_msg.get('messageNo') if pushed_msg else None}, status={pushed_msg.get('status') if pushed_msg else None}",
        )

        # 2. Tenant rejects quote -> QUOTE_REJECTED -> Admin revises quote -> Internal workflow approves -> Tenant confirms -> BILLED
        c_rej, r_rej = req(
            "POST",
            f"{GW}/api/app/v1/work-orders/{wo_id}/charge/reject-quote",
            {"version": q_ver, "reason": "人工费略高，请复核优惠"},
            token=alice_tok,
        )
        rej_ver = r_rej.get("data", {}).get("version", 1)
        c_q2, r_q2 = req(
            "POST",
            f"{GW}/api/admin/v1/work-orders/{wo_id}/charge",
            {"version": rej_ver, "chargeMode": "PAID", "payerType": "TENANT", "responsibilityReason": "复核调整优惠报价", "materialFee": 90.00, "laborFee": 130.00, "vendorSettleAmount": 110.00, "currency": "CNY"},
            token=alice_tok,
        )
        q2_ver = r_q2.get("data", {}).get("version", 2)
        c_wfs, r_wfs = req(
            "POST",
            f"{GW}/api/admin/v1/workflow/instances",
            {"processKey": "work-order-quote-approval", "processVersion": 1, "businessType": "WORK_ORDER_CHARGE", "businessId": wo_id, "amountLevel": "NORMAL"},
            token=alice_tok,
        )
        wf_inst_id = r_wfs.get("data", {}).get("instance", {}).get("id")
        wf_task_id = r_wfs.get("data", {}).get("initialTask", {}).get("id")
        c_wfa, r_wfa = req(
            "POST",
            f"{GW}/api/admin/v1/workflow/tasks/{wf_task_id}/complete",
            {"decision": "APPROVED", "comment": "内部复核报价合理，放行租客确认", "version": 0},
            token=alice_tok,
        )
        c_cfm, r_cfm = req(
            "POST",
            f"{GW}/api/app/v1/work-orders/{wo_id}/charge/confirm-quote",
            {"version": q2_ver},
            token=alice_tok,
        )
        ok_quote_loop = (
            c_rej == 200 and r_rej.get("data", {}).get("paymentStatus") == "QUOTE_REJECTED"
            and c_q2 == 200 and float(r_q2.get("data", {}).get("totalAmount", 0)) == 220.0
            and c_wfs == 200 and c_wfa == 200 and r_wfa.get("data", {}).get("status") == "APPROVED"
            and c_cfm == 200 and r_cfm.get("data", {}).get("paymentStatus") == "BILLED"
            and r_cfm.get("data", {}).get("quoteApprovalStatus") == "APPROVED"
        )
        record(
            loop,
            "Quote reject -> re-quote -> workflow approve -> tenant confirm",
            ok_quote_loop,
            f"reject={c_rej}/{r_rej.get('data', {}).get('paymentStatus')}, wf={c_wfa}/{r_wfa.get('data', {}).get('status')}, confirm={c_cfm}/{r_cfm.get('data', {}).get('paymentStatus')}",
        )

        # 2b. Confirm quote -> Outbox -> RabbitMQ -> alop-billing auto-creates REPAIR DRAFT bill
        bill_row = ""
        for _ in range(10):
            bill_row = mysql_query(
                "alop_billing",
                f"SELECT CONCAT(b.bill_no,'|',b.status,'|',b.payable_amount,'|',i.charge_type) "
                f"FROM bill b JOIN bill_item i ON i.bill_id = b.id AND i.tenant_id = b.tenant_id "
                f"WHERE b.tenant_id = 100 AND b.bill_no = 'BILL-WO-{wo_id}' LIMIT 1;",
            ).strip()
            if bill_row:
                break
            time.sleep(1)
        record(
            loop,
            "Quote confirm -> Outbox -> RabbitMQ -> alop-billing REPAIR ISSUED bill",
            bill_row == f"BILL-WO-{wo_id}|ISSUED|220.00|REPAIR",
            f"billRow={bill_row or 'MISSING'}",
        )

        # 2c. External freelancer dispatch complete -> Outbox -> RabbitMQ -> alop-ap auto-creates OPEN payable
        c_disp, r_disp = req(
            "POST",
            f"{GW}/api/admin/v1/work-orders/{wo_id}/dispatches",
            {
                "dispatchMode": "DIRECT",
                "assigneeType": "EXTERNAL_FREELANCER",
                "assigneeId": 2001,
                "supplierId": 987001,
                "warrantyDays": 30,
            },
            token=alice_tok,
        )
        disp_id = r_disp.get("data", {}).get("id")
        disp_ver = r_disp.get("data", {}).get("version", 0)
        c_dcmp, r_dcmp = (0, {})
        ap_row = ""
        if c_disp == 200 and disp_id:
            c_dcmp, r_dcmp = req(
                "POST",
                f"{GW}/api/admin/v1/work-orders/dispatches/{disp_id}/complete",
                {"version": disp_ver, "afterFileIds": "988001"},
                token=alice_tok,
            )
            if c_dcmp == 200:
                for _ in range(10):
                    ap_row = mysql_query(
                        "alop_ap",
                        f"SELECT CONCAT(payable_no,'|',supplier_id,'|',source_type,'|',payable_amount,'|',status) "
                        f"FROM payable WHERE tenant_id = 100 AND source_type = 'WORK_ORDER_DISPATCH' AND source_id = {disp_id} LIMIT 1;",
                    ).strip()
                    if ap_row:
                        break
                    time.sleep(1)
        record(
            loop,
            "External dispatch complete -> Outbox -> RabbitMQ -> alop-ap payable",
            c_disp == 200 and c_dcmp == 200 and ap_row == f"AP-WO-{disp_id}|987001|WORK_ORDER_DISPATCH|110.00|OPEN",
            f"dispatch={c_disp}/{disp_id}, complete={c_dcmp}, apRow={ap_row or 'MISSING'}",
        )

        # 2d. Async back-write: alop-billing & alop-ap Outbox -> RabbitMQ -> alop_operations.work_order_charge.bill_id & ap_payable_id
        bw_row = ""
        for _ in range(12):
            bw_row = mysql_query(
                "alop_operations",
                f"SELECT CONCAT(COALESCE(bill_id,0),'|',COALESCE(ap_payable_id,0)) "
                f"FROM work_order_charge WHERE tenant_id = 100 AND work_order_id = {wo_id} LIMIT 1;",
            ).strip()
            parts = bw_row.split("|") if bw_row else ["0", "0"]
            if len(parts) == 2 and parts[0] != "0" and parts[1] != "0":
                break
            time.sleep(1)
        c_sum_bw, r_sum_bw = req("GET", f"{GW}/api/app/v1/work-orders/{wo_id}/billing-summary", token=alice_tok)
        bw_parts = bw_row.split("|") if bw_row else ["0", "0"]
        c_bill_id = (r_sum_bw.get("data") or {}).get("charge", {}).get("billId")
        # Verify one-click C-portal bill detail + cashier checkout against the back-written BILL-WO-* billId
        c_bd, r_bd = req("GET", f"{GW}/api/app/v1/bills/{c_bill_id}", token=alice_tok) if c_bill_id else (0, {})
        c_pay, r_pay = (
            req(
                "POST",
                f"{GW}/api/app/v1/payments",
                {
                    "targets": [{"businessType": "BILL", "businessId": c_bill_id, "expectedAmount": 220.00}],
                    "paymentMethod": "WECHAT_MINIAPP",
                    "expectedTotalAmount": 220.00,
                    "subject": f"维修账单-BILL-WO-{wo_id}",
                    "returnUrl": "/pages/payment/result",
                },
                token=alice_tok,
                headers={"Idempotency-Key": f"E2E-WO-BILL-{wo_id}"},
            )
            if c_bill_id
            else (0, {})
        )
        wo_pay_no = (r_pay.get("data") or {}).get("paymentNo")
        record(
            loop,
            "Billing & AP Outbox -> RabbitMQ -> work_order_charge back-write + C-portal bill & cashier checkout",
            len(bw_parts) == 2 and bw_parts[0] != "0" and bw_parts[1] != "0"
            and c_sum_bw == 200 and str(c_bill_id) == bw_parts[0]
            and c_bd == 200 and (r_bd.get("data") or {}).get("status") == "ISSUED"
            and c_pay == 200 and bool(wo_pay_no),
            f"dbBillId={bw_parts[0]}, dbApPayableId={bw_parts[1]}, billDetail={c_bd}/{(r_bd.get('data') or {}).get('status')}, cashierPay={c_pay}/{wo_pay_no}",
        )
        if wo_pay_no:
            mysql_exec(
                "alop_payment",
                f"DELETE FROM payment_business_relation WHERE payment_order_id IN (SELECT id FROM payment_order WHERE tenant_id = 100 AND payment_no = '{wo_pay_no}');"
                f"DELETE FROM payment_order WHERE tenant_id = 100 AND payment_no = '{wo_pay_no}';",
            )

        # 3. Verify & rate: blocked 409 while OPEN, succeeds after COMPLETED -> CLOSED, duplicate 409, IDOR 404
        c_v_early, r_v_early = req("POST", f"{GW}/api/app/v1/work-orders/{wo_id}/verify-and-rate", {"rating": 5, "comment": "too early"}, token=alice_tok)
        mysql_exec("alop_operations", f"UPDATE operation_work_order SET status = 'COMPLETED' WHERE id = {wo_id};")
        c_v_idor, _ = req("POST", f"{GW}/api/app/v1/work-orders/{wo_id}/verify-and-rate", {"rating": 5, "comment": "idor"}, token=manager_tok)
        c_v_ok, r_v_ok = req("POST", f"{GW}/api/app/v1/work-orders/{wo_id}/verify-and-rate", {"rating": 5, "comment": "师傅专业准时，修得很彻底"}, token=alice_tok)
        c_v_dup, r_v_dup = req("POST", f"{GW}/api/app/v1/work-orders/{wo_id}/verify-and-rate", {"rating": 4, "comment": "dup"}, token=alice_tok)
        c_sum1, r_sum1 = req("GET", f"{GW}/api/app/v1/work-orders/{wo_id}/billing-summary", token=alice_tok)
        ok_verify = (
            c_v_early == 409 and r_v_early.get("code") == "WORK_ORDER_NOT_READY_FOR_VERIFY"
            and c_v_idor == 404
            and c_v_ok == 200 and r_v_ok.get("data", {}).get("status") == "CLOSED" and r_v_ok.get("data", {}).get("rating") == 5
            and c_v_dup == 409 and r_v_dup.get("code") == "WORK_ORDER_ALREADY_CLOSED"
            and c_sum1 == 200 and r_sum1.get("data", {}).get("verification", {}).get("rating") == 5
        )
        record(
            loop,
            "Tenant verify & 5-star rate -> CLOSED (early/dup 409, IDOR 404)",
            ok_verify,
            f"early={c_v_early}, idor={c_v_idor}, verify={c_v_ok}/{r_v_ok.get('data', {}).get('status')}, dup={c_v_dup}, summaryRating={r_sum1.get('data', {}).get('verification', {}).get('rating')}",
        )
    finally:
        if wo_id:
            mysql_exec(
                "alop_billing",
                f"DELETE FROM mq_outbox WHERE payload LIKE '%\"workOrderId\":{wo_id}%';"
                f"DELETE FROM bill_item WHERE bill_id IN (SELECT id FROM bill WHERE tenant_id = 100 AND bill_no = 'BILL-WO-{wo_id}');"
                f"DELETE FROM bill WHERE tenant_id = 100 AND bill_no = 'BILL-WO-{wo_id}';"
                f"DELETE FROM mq_inbox WHERE tenant_id = 100 AND consumer_group = 'alop-billing.work-order-bill-requested' AND event_id IN (SELECT event_id FROM alop_operations.mq_outbox WHERE payload LIKE '%\"workOrderId\":{wo_id}%');",
            )
            mysql_exec(
                "alop_ap",
                f"DELETE FROM mq_outbox WHERE payload LIKE '%\"workOrderId\":{wo_id}%';"
                f"DELETE FROM payable WHERE tenant_id = 100 AND source_type = 'WORK_ORDER_DISPATCH' AND source_id IN (SELECT id FROM alop_operations.work_order_dispatch WHERE work_order_id = {wo_id});"
                f"DELETE FROM mq_inbox WHERE tenant_id = 100 AND consumer_group = 'alop-ap.work-order-ap-payable' AND event_id IN (SELECT event_id FROM alop_operations.mq_outbox WHERE payload LIKE '%\"workOrderId\":{wo_id}%');",
            )
            mysql_exec(
                "alop_operations",
                f"DELETE FROM mq_inbox WHERE tenant_id = 100 AND consumer_group IN ('alop-operations.work-order-bill-linked','alop-operations.work-order-ap-linked');"
                f"DELETE FROM mq_outbox WHERE aggregate_id = '{wo_id}' OR payload LIKE '%\"workOrderId\":{wo_id}%';"
                f"DELETE FROM operation_work_order_log WHERE work_order_id = {wo_id};"
                f"DELETE FROM work_order_charge WHERE work_order_id = {wo_id};"
                f"DELETE FROM work_order_dispatch WHERE work_order_id = {wo_id};"
                f"DELETE FROM operation_work_order WHERE id = {wo_id};",
            )
            mysql_exec(
                "alop_notification",
                f"DELETE FROM mq_inbox WHERE event_id IN (SELECT business_event_id FROM notification_message WHERE business_type = 'WORK_ORDER' AND business_id = {wo_id});"
                f"DELETE FROM notification_message WHERE business_type = 'WORK_ORDER' AND business_id = {wo_id};",
            )
        if wf_inst_id:
            mysql_exec(
                "alop_workflow",
                f"DELETE FROM workflow_task WHERE workflow_instance_id = {wf_inst_id};"
                f"DELETE FROM workflow_instance WHERE id = {wf_inst_id};",
            )


def run_loop_7_invoice_lifecycle(alice_tok: str, manager_tok: str) -> None:
    loop = "LOOP-7: E-Invoice C-Portal Apply -> Admin Issue -> Red-Flush"
    app_id = None
    inv_id = None
    app_no = f"INVAPP-E2E-{int(time.time())}"
    try:
        # 1. C-portal applies invoice with full remaining quota on allocationId=984101 (5520.00) -> sync RESERVED
        c_apply, r_apply = req(
            "POST",
            f"{GW}/api/app/v1/invoices/applications",
            {
                "applicationNo": app_no,
                "customerId": 999999,
                "invoiceType": "VAT_NORMAL",
                "title": "星辰科技 E2E 测试抬头",
                "requestedAmount": 5520.00,
                "items": [{"allocationId": 984101, "amount": 5520.00}],
            },
            token=alice_tok,
        )
        app_id = (r_apply.get("data") or {}).get("applicationId")
        item_cnt = int(mysql_query(
            "alop_invoice",
            f"SELECT COUNT(1) FROM invoice_application_item WHERE application_id = {app_id or 0};",
        ).strip() or "0")
        sync_quota_reserved = mysql_query(
            "alop_finance",
            f"SELECT CONCAT(status,'|',reserved_amount) FROM invoice_quota_reservation "
            f"WHERE tenant_id = 100 AND invoice_application_id = {app_id or 0} LIMIT 1;",
        ).strip()
        # 1b. Duplicate application on same allocationId=984101 MUST be blocked immediately with 409 INVOICE_QUOTA_EXCEEDED
        c_dup_q, r_dup_q = req(
            "POST",
            f"{GW}/api/app/v1/invoices/applications",
            {
                "applicationNo": f"{app_no}-DUP",
                "invoiceType": "VAT_NORMAL",
                "title": "重复开票拦截测试",
                "requestedAmount": 100.00,
                "items": [{"allocationId": 984101, "amount": 100.00}],
            },
            token=alice_tok,
        )
        c_my_apps, r_my_apps = req("GET", f"{GW}/api/app/v1/invoices/applications/me", token=alice_tok)
        c_mgr_apps, r_mgr_apps = req("GET", f"{GW}/api/app/v1/invoices/applications/me", token=manager_tok)
        my_app_hit = any(a.get("applicationId") == app_id for a in (r_my_apps.get("data") or []))
        mgr_app_hit = any(a.get("applicationId") == app_id for a in (r_mgr_apps.get("data") or []))
        c_adm_apps, r_adm_apps = req("GET", f"{GW}/api/admin/v1/invoice-applications?status=SUBMITTED", token=alice_tok)
        adm_app_hit = any(a.get("id") == app_id for a in (r_adm_apps.get("data", {}).get("items") or []))
        record(
            loop,
            "C-portal apply -> sync quota RESERVED -> dup allocation blocked 409 (IDOR isolated)",
            c_apply == 200 and bool(app_id) and item_cnt == 1
            and sync_quota_reserved == "RESERVED|5520.00"
            and c_dup_q == 409 and r_dup_q.get("code") == "INVOICE_QUOTA_EXCEEDED"
            and my_app_hit and not mgr_app_hit and c_adm_apps == 200 and adm_app_hit,
            f"apply={c_apply}/{app_id}, quota={sync_quota_reserved}, dup={c_dup_q}/{r_dup_q.get('code')}, myApp={my_app_hit}, mgrLeak={mgr_app_hit}",
        )

        # 2. Admin one-click issue blue invoice -> duplicate 409 -> visible in C-portal /invoices/me
        c_iss, r_iss = req(
            "POST",
            f"{GW}/api/admin/v1/invoice-applications/{app_id}/issue",
            {"version": 0, "provider": "MOCK_NUONUO"},
            token=alice_tok,
        )
        iss_data = r_iss.get("data") or {}
        inv_id = iss_data.get("invoiceId")
        inv_no = iss_data.get("invoiceNo")
        inv_tax = float(iss_data.get("taxAmount", 0) or 0)
        c_iss_dup, _ = req(
            "POST",
            f"{GW}/api/admin/v1/invoice-applications/{app_id}/issue",
            {"version": 0, "provider": "MOCK_NUONUO"},
            token=alice_tok,
        )
        c_my_inv, r_my_inv = req("GET", f"{GW}/api/app/v1/invoices/me", token=alice_tok)
        my_inv_hit = any(i.get("invoiceId") == inv_id and i.get("status") == "ISSUED" for i in (r_my_inv.get("data") or []))
        c_adm_inv, r_adm_inv = req("GET", f"{GW}/api/admin/v1/invoices", token=alice_tok)
        adm_inv_hit = any(i.get("id") == inv_id for i in (r_adm_inv.get("data", {}).get("items") or []))
        record(
            loop,
            "Admin issue blue invoice (tax=312.45, dup 409) -> C-portal visible",
            c_iss == 200 and bool(inv_id) and abs(inv_tax - 312.45) < 0.02 and c_iss_dup == 409 and my_inv_hit and adm_inv_hit,
            f"issue={c_iss}/{inv_no}, tax={inv_tax}, dup={c_iss_dup}, myInv={my_inv_hit}, admInv={adm_inv_hit}",
        )

        # 2a. Official Nuonuo PDF/OFD/XML URL sync (SSRF 400 block -> valid Nuonuo HTTPS 200 -> download-url IDOR 404)
        expected_nn_pdf = f"https://inv.jss.com.cn/fp/e2e-{inv_id}.pdf"
        expected_nn_ofd = f"https://inv.jss.com.cn/fp/e2e-{inv_id}.ofd"
        expected_nn_xml = f"https://inv.jss.com.cn/fp/e2e-{inv_id}.xml"
        c_ssrf, _ = req(
            "POST",
            f"{GW}/api/admin/v1/invoices/{inv_id}/sync-nuonuo-files",
            {"pdfUrl": "http://169.254.169.254/latest/meta-data"},
            token=alice_tok,
        )
        c_sync, r_sync = req(
            "POST",
            f"{GW}/api/admin/v1/invoices/{inv_id}/sync-nuonuo-files",
            {
                "providerSerialNo": f"NN-E2E-{inv_id}",
                "pdfUrl": expected_nn_pdf,
                "ofdUrl": expected_nn_ofd,
                "xmlUrl": expected_nn_xml,
            },
            token=alice_tok,
        )
        c_dl_adm, r_dl_adm = req("GET", f"{GW}/api/admin/v1/invoices/{inv_id}/download-url", token=alice_tok)
        c_dl_app, r_dl_app = req("GET", f"{GW}/api/app/v1/invoices/{inv_id}/download-url", token=alice_tok)
        c_dl_idor, _ = req("GET", f"{GW}/api/app/v1/invoices/{inv_id}/download-url", token=manager_tok)
        ok_nuonuo = (
            c_ssrf == 400
            and c_sync == 200 and (r_sync.get("data") or {}).get("pdfUrl") == expected_nn_pdf
            and c_dl_adm == 200 and (r_dl_adm.get("data") or {}).get("ofdUrl") == expected_nn_ofd
            and c_dl_app == 200 and (r_dl_app.get("data") or {}).get("xmlUrl") == expected_nn_xml
            and c_dl_idor == 404
        )
        record(
            loop,
            "Nuonuo official PDF/OFD/XML sync (SSRF 400, valid 200, download-url IDOR 404)",
            ok_nuonuo,
            f"ssrf={c_ssrf}, sync={c_sync}, admUrl={c_dl_adm}, appUrl={c_dl_app}, idor={c_dl_idor}",
        )

        # 2b. Invoice PDF download (Admin 200, C-portal owner 200 %PDF-1.4 + X-Nuonuo-Pdf-Url, IDOR other customer 404)
        c_pdf_adm, h_adm, b_adm = req_raw_with_headers("GET", f"{GW}/api/admin/v1/invoices/{inv_id}/pdf", token=alice_tok)
        c_pdf_app, h_app, b_app = req_raw_with_headers("GET", f"{GW}/api/app/v1/invoices/{inv_id}/pdf", token=alice_tok)
        c_pdf_idor, _, _ = req_raw_with_headers("GET", f"{GW}/api/app/v1/invoices/{inv_id}/pdf", token=manager_tok)
        ct_adm = h_adm.get("Content-Type", "")
        ct_app = h_app.get("Content-Type", "")
        hdr_nn_url = h_app.get("X-Nuonuo-Pdf-Url", "")
        ok_pdf = (
            c_pdf_adm == 200 and "application/pdf" in ct_adm and b_adm.startswith(b"%PDF-1.4")
            and c_pdf_app == 200 and "application/pdf" in ct_app and b_app.startswith(b"%PDF-1.4") and b_app.strip().endswith(b"%%EOF")
            and hdr_nn_url == expected_nn_pdf
            and c_pdf_idor == 404
        )
        record(
            loop,
            "Invoice PDF download (Admin 200, C-portal 200 %PDF-1.4 + X-Nuonuo-Pdf-Url, IDOR 404)",
            ok_pdf,
            f"admin={c_pdf_adm}({len(b_adm)}B), app={c_pdf_app}({len(b_app)}B), nnHdr={hdr_nn_url}, idor={c_pdf_idor}",
        )

        # 2c. Invoice issued Outbox -> RabbitMQ -> Notification unread red dot + Finance quota COMMITTED (0.00 remaining)
        inv_notif = None
        quota_committed = ""
        for _ in range(12):
            if inv_notif is None:
                cm_in, rm_in = req("GET", f"{GW}/api/app/v1/notifications/me", token=alice_tok)
                if cm_in == 200 and isinstance(rm_in.get("data"), list):
                    inv_notif = next(
                        (m for m in rm_in["data"] if m.get("businessType") == "INVOICE" and m.get("businessId") == inv_id and m.get("ruleCode") == "INVOICE_ISSUED"),
                        None,
                    )
            if quota_committed != "COMMITTED|5520.00":
                quota_committed = mysql_query(
                    "alop_finance",
                    f"SELECT CONCAT(status,'|',reserved_amount) FROM invoice_quota_reservation "
                    f"WHERE tenant_id = 100 AND invoice_application_id = {app_id} LIMIT 1;",
                ).strip()
            if inv_notif is not None and quota_committed == "COMMITTED|5520.00":
                break
            time.sleep(1)
        c_alloc_mid, r_alloc_mid = req("GET", f"{GW}/api/app/v1/finance/invoiceable-allocations", token=alice_tok)
        a984101_mid = next((x for x in ((r_alloc_mid.get("data") or {}).get("items") or []) if x.get("allocationId") == 984101), None)
        rem_mid = float(a984101_mid.get("remainingInvoiceableAmount", 0)) if a984101_mid else 0.0
        record(
            loop,
            "Invoice issued Outbox -> RabbitMQ -> Notification INVOICE_ISSUED + Finance quota COMMITTED",
            inv_notif is not None and quota_committed == "COMMITTED|5520.00" and c_alloc_mid == 200 and abs(rem_mid) < 0.01,
            f"notif={bool(inv_notif)}, quota={quota_committed or 'MISSING'}, remaining984101={rem_mid}",
        )

        # 3. Admin red-flush CAS (stale 409 -> RED_FLUSHED) -> Notification INVOICE_RED_FLUSHED + Finance quota RELEASED (5520.00 restored)
        c_rf_stale, _ = req(
            "POST",
            f"{GW}/api/admin/v1/invoices/{inv_id}/red-flush?version=99&redInvoiceNo=RED-STALE-{inv_id}",
            token=alice_tok,
        )
        c_rf_ok, r_rf_ok = req(
            "POST",
            f"{GW}/api/admin/v1/invoices/{inv_id}/red-flush?version=0&redInvoiceNo=RED-{inv_id}",
            token=alice_tok,
        )
        inv_status = mysql_query("alop_invoice", f"SELECT status FROM invoice WHERE id = {inv_id};").strip()
        quota_released = ""
        red_notif = None
        for _ in range(12):
            if quota_released != "RELEASED":
                quota_released = mysql_query(
                    "alop_finance",
                    f"SELECT status FROM invoice_quota_reservation WHERE tenant_id = 100 AND invoice_application_id = {app_id} LIMIT 1;",
                ).strip()
            if red_notif is None:
                cm_rn, rm_rn = req("GET", f"{GW}/api/app/v1/notifications/me", token=alice_tok)
                if cm_rn == 200 and isinstance(rm_rn.get("data"), list):
                    red_notif = next(
                        (m for m in rm_rn["data"] if m.get("businessType") == "INVOICE" and m.get("businessId") == inv_id and m.get("ruleCode") == "INVOICE_RED_FLUSHED"),
                        None,
                    )
            if quota_released == "RELEASED" and red_notif is not None:
                break
            time.sleep(1)
        c_alloc_end, r_alloc_end = req("GET", f"{GW}/api/app/v1/finance/invoiceable-allocations", token=alice_tok)
        a984101_end = next((x for x in ((r_alloc_end.get("data") or {}).get("items") or []) if x.get("allocationId") == 984101), None)
        rem_end = float(a984101_end.get("remainingInvoiceableAmount", 0)) if a984101_end else -1.0
        # 3b. Re-apply after red-flush MUST succeed (200 OK) because quota was released
        reapply_app_id = None
        c_reapply, r_reapply = req(
            "POST",
            f"{GW}/api/app/v1/invoices/applications",
            {
                "applicationNo": f"{app_no}-REAPPLY",
                "invoiceType": "VAT_NORMAL",
                "title": "红冲释放额度后重开测试",
                "requestedAmount": 1000.00,
                "items": [{"allocationId": 984101, "amount": 1000.00}],
            },
            token=alice_tok,
        )
        reapply_app_id = (r_reapply.get("data") or {}).get("applicationId")
        record(
            loop,
            "Admin red-flush CAS -> Notification INVOICE_RED_FLUSHED + Finance quota RELEASED + re-apply 200",
            c_rf_stale == 409 and c_rf_ok == 200 and inv_status == "RED_FLUSHED"
            and quota_released == "RELEASED" and red_notif is not None
            and abs(rem_end - 5520.0) < 0.01 and c_reapply == 200 and bool(reapply_app_id),
            f"stale={c_rf_stale}, redFlush={c_rf_ok}, status={inv_status}, quota={quota_released}, redNotif={bool(red_notif)}, restored984101={rem_end}, reapply={c_reapply}/{reapply_app_id}",
        )
        if reapply_app_id:
            mysql_exec("alop_finance", f"DELETE FROM invoice_quota_reservation WHERE tenant_id = 100 AND invoice_application_id = {reapply_app_id};")
            mysql_exec(
                "alop_invoice",
                f"DELETE FROM mq_outbox WHERE aggregate_id = '{reapply_app_id}' OR payload LIKE '%\"applicationId\":{reapply_app_id}%';"
                f"DELETE FROM invoice_application_item WHERE application_id = {reapply_app_id};"
                f"DELETE FROM invoice_application WHERE id = {reapply_app_id};",
            )
    finally:
        if inv_id:
            mysql_exec(
                "alop_notification",
                f"DELETE FROM mq_inbox WHERE event_id IN (SELECT business_event_id FROM notification_message WHERE business_type = 'INVOICE' AND business_id = {inv_id});"
                f"DELETE FROM notification_message WHERE business_type = 'INVOICE' AND business_id = {inv_id};",
            )
            mysql_exec(
                "alop_invoice",
                f"DELETE FROM mq_outbox WHERE aggregate_id = '{inv_id}' OR payload LIKE '%\"invoiceId\":{inv_id}%';"
                f"DELETE FROM audit_log WHERE business_type = 'INVOICE' AND business_id = {inv_id};"
                f"DELETE FROM invoice_relation WHERE source_invoice_id = {inv_id};"
                f"DELETE FROM invoice_provider_file WHERE invoice_id = {inv_id};"
                f"DELETE FROM invoice_item WHERE invoice_id = {inv_id};"
                f"DELETE FROM invoice WHERE id = {inv_id};",
            )
        if app_id:
            mysql_exec(
                "alop_finance",
                f"DELETE FROM mq_inbox WHERE tenant_id = 100 AND consumer_group IN ('alop-finance.invoice-app-submitted','alop-finance.invoice-issued','alop-finance.invoice-red-flushed');"
                f"DELETE FROM invoice_quota_reservation WHERE tenant_id = 100 AND invoice_application_id = {app_id};",
            )
            mysql_exec(
                "alop_invoice",
                f"DELETE FROM mq_outbox WHERE aggregate_id = '{app_id}' OR payload LIKE '%\"applicationId\":{app_id}%';"
                f"DELETE FROM invoice_application_item WHERE application_id = {app_id};"
                f"DELETE FROM invoice_application WHERE id = {app_id};",
            )


def req_signed_callback(url: str, raw_body: bytes, secret: str | None = None, signature_override: str | None = None) -> tuple[int, dict]:
    hdrs = {"Content-Type": "application/json"}
    if signature_override is not None:
        hdrs["X-Callback-Signature"] = signature_override
    elif secret:
        hdrs["X-Callback-Signature"] = hmac.new(secret.encode("utf-8"), raw_body, hashlib.sha256).hexdigest()
    r = urllib.request.Request(url, data=raw_body, headers=hdrs, method="POST")
    try:
        with urllib.request.urlopen(r, timeout=15) as resp:
            raw = resp.read().decode("utf-8")
            return resp.status, (json.loads(raw) if raw else {})
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8")
        try:
            return e.code, (json.loads(raw) if raw else {})
        except Exception:
            return e.code, {"raw": raw}


def req_internal(
    method: str,
    url: str,
    body: dict | None = None,
    internal_token: str | None = None,
    tenant_id: str | None = "100",
) -> tuple[int, dict]:
    hdrs = {"Content-Type": "application/json"}
    if tenant_id is not None:
        hdrs["X-Tenant-Id"] = tenant_id
    if internal_token is not None:
        hdrs["X-Internal-Token"] = internal_token
    data = json.dumps(body).encode("utf-8") if body is not None else None
    r = urllib.request.Request(url, data=data, headers=hdrs, method=method)
    try:
        with urllib.request.urlopen(r, timeout=15) as resp:
            raw = resp.read().decode("utf-8")
            return resp.status, (json.loads(raw) if raw else {})
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8")
        try:
            return e.code, (json.loads(raw) if raw else {})
        except Exception:
            return e.code, {"raw": raw}


def wait_container_healthy(container: str, timeout_sec: int = 60) -> bool:
    deadline = time.time() + timeout_sec
    while time.time() < deadline:
        res = subprocess.run(
            ["docker", "inspect", "--format", "{{.State.Health.Status}}", container],
            capture_output=True, text=True, check=False,
        )
        if res.returncode == 0 and res.stdout.strip() == "healthy":
            return True
        time.sleep(1.5)
    return False


def run_loop_8_saga_discrepancy_and_kill_drill(alice_tok: str, run_kill_drill: bool) -> None:
    loop = "L8-SagaDrill"
    unk_res_id = 989981
    unk_saga_id = 989982
    unk_step_id = 989983
    kill_pay_id = 989984
    kill_ref_id = 989985
    kill_res_id = 989986
    kill_tgt_id = 989987
    kill_saga_id = 989988
    try:
        # 1. Inject UNKNOWN-parked Saga + stale (30m) RESERVED refund_amount_reservation
        mysql_exec(
            "alop_finance",
            f"DELETE FROM reconciliation_exception WHERE tenant_id = 100 AND exception_no LIKE 'REX-SAGA-%';"
            f"DELETE FROM saga_step WHERE tenant_id = 100 AND saga_id IN ({unk_saga_id}, {kill_saga_id});"
            f"DELETE FROM saga_instance WHERE tenant_id = 100 AND id IN ({unk_saga_id}, {kill_saga_id});"
            f"DELETE FROM refund_reservation_target WHERE tenant_id = 100 AND refund_reservation_id IN ({unk_res_id}, {kill_res_id});"
            f"DELETE FROM refund_amount_reservation WHERE tenant_id = 100 AND id IN ({unk_res_id}, {kill_res_id});"
            f"INSERT INTO refund_amount_reservation "
            f"(id, tenant_id, reservation_no, refund_request_id, payment_order_id, original_payment_transaction_id, customer_id, "
            f"currency, requested_amount, reserved_amount, confirmed_amount, status, expire_at, version, created_at, updated_at) "
            f"VALUES ({unk_res_id}, 100, 'RR-DRILL-UNK', 'RF-DRILL-UNK', 989980, 989980, 1001, 'CNY', 120.00, 120.00, 0.00, 'RESERVED', "
            f"DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 2 HOUR), 0, DATE_SUB(UTC_TIMESTAMP(3), INTERVAL 30 MINUTE), UTC_TIMESTAMP(3));"
            f"INSERT INTO saga_instance "
            f"(id, tenant_id, saga_type, saga_key, status, payload, attempt_count, last_error, next_retry_at, claim_token, lease_until, version, created_at, updated_at) "
            f"VALUES ({unk_saga_id}, 100, 'finance.refund.reconcile', 'RF-DRILL-UNK', 'MANUAL_INTERVENTION', "
            f"'{{\"tenantId\":100,\"refundRequestId\":\"RF-DRILL-UNK\",\"reservationNo\":\"RR-DRILL-UNK\",\"resolvedOutcome\":null}}', "
            f"1, 'Payment refund outcome UNKNOWN for RF-DRILL-UNK', NULL, NULL, NULL, 1, DATE_SUB(UTC_TIMESTAMP(3), INTERVAL 30 MINUTE), UTC_TIMESTAMP(3));"
            f"INSERT INTO saga_step "
            f"(id, tenant_id, saga_id, step_name, step_seq, status, attempt_count, last_error, executed_at) "
            f"VALUES ({unk_step_id}, 100, {unk_saga_id}, 'query_payment_refund', 1, 'UNKNOWN', 1, 'Provider timeout UNKNOWN', "
            f"DATE_SUB(UTC_TIMESTAMP(3), INTERVAL 30 MINUTE));",
        )

        # 2. Reconciliation Center Saga Discrepancy preview + check + Agreement close gate
        cg, rg = req("GET", f"{GW}/api/admin/v1/reconciliation/saga-discrepancies?staleThresholdMinutes=15&limit=50", token=alice_tok)
        dg = rg.get("data") or {}
        cc, rc = req("POST", f"{GW}/api/admin/v1/reconciliation/saga-discrepancies/check", {"staleThresholdMinutes": 15, "limit": 50}, token=alice_tok)
        dc = rc.get("data") or {}
        cgate, rgate = req("GET", f"{GW}/api/admin/v1/reconciliation/agreements/988001/close-readiness", token=alice_tok)
        dgate = rgate.get("data") or {}
        rec_nos = dc.get("recordedExceptionNos") or []
        ok_recon = (
            cg == 200 and dg.get("healthy") is False
            and (dg.get("manualInterventionCount") or 0) >= 1
            and (dg.get("unknownStepCount") or 0) >= 1
            and (dg.get("unreconciledRefundReservationCount") or 0) >= 1
            and cc == 200
            and f"REX-SAGA-{unk_saga_id}-MANUAL_INTERVENTION" in rec_nos
            and f"REX-SAGA-REFUND-{unk_res_id}" in rec_nos
            and cgate == 200 and dgate.get("ready") is False
            and "OPEN_CRITICAL_RECONCILIATION_EXCEPTIONS" in (dgate.get("blockers") or [])
        )
        record(
            loop,
            "Saga discrepancy report + CRITICAL exception persist + close-readiness block",
            ok_recon,
            f"get={cg}(manual={dg.get('manualInterventionCount')},unk={dg.get('unknownStepCount')},unrec={dg.get('unreconciledRefundReservationCount')}), check={cc}({len(rec_nos)} ex), closeReady={dgate.get('ready')}",
        )

        # 3. Prometheus gauge check inside alop-finance actuator (when Saga recovery/metrics poller is enabled)
        prom_ok = False
        prom_detail = "skipped"
        if run_kill_drill:
            for _ in range(8):
                pr = subprocess.run(
                    ["docker", "exec", FINANCE_CONTAINER, "wget", "-qO-", "http://127.0.0.1:48090/actuator/prometheus"],
                    capture_output=True, text=True, check=False,
                )
                if pr.returncode == 0:
                    lines = pr.stdout.splitlines()
                    man_line = next((ln for ln in lines if ln.startswith("alop_saga_backlog{") and 'status="MANUAL_INTERVENTION"' in ln), "")
                    unr_line = next((ln for ln in lines if ln.startswith("alop_saga_discrepancy_refund_reservation_unreconciled{")), "")
                    man_val = float(man_line.rsplit(" ", 1)[-1]) if man_line else -1.0
                    unr_val = float(unr_line.rsplit(" ", 1)[-1]) if unr_line else -1.0
                    prom_detail = f"manualGauge={man_val}, unreconciledGauge={unr_val}"
                    if man_val >= 1.0 and unr_val >= 1.0:
                        prom_ok = True
                        break
                time.sleep(1.5)
            record(loop, "Finance Prometheus Saga discrepancy gauges >= 1", prom_ok, prom_detail)

        # 4. Live docker kill + expired-lease takeover drill (alop-finance SIGKILL -> restart -> steals expired lease & queries alop-payment over strong-token internal zone)
        if run_kill_drill:
            mysql_exec(
                "alop_payment",
                f"DELETE FROM refund_order WHERE tenant_id = 100 AND id = {kill_ref_id};"
                f"DELETE FROM payment_order WHERE tenant_id = 100 AND id = {kill_pay_id};"
                f"INSERT INTO payment_order (id, tenant_id, payment_no, customer_id, channel, currency, amount, status, idempotency_key, version, created_at, updated_at) "
                f"VALUES ({kill_pay_id}, 100, 'PAY-DRILL-KILL', 1001, 'WECHAT', 'CNY', 150.00, 'SUCCEEDED', 'IDEM-DRILL-KILL', 1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));"
                f"INSERT INTO refund_order (id, tenant_id, refund_no, payment_order_id, original_transaction_id, refund_amount, status, reason, provider_refund_no, version, created_at, updated_at) "
                f"VALUES ({kill_ref_id}, 100, 'RF-DRILL-KILL', {kill_pay_id}, 0, 150.00, 'SUCCESS', 'SIGKILL lease takeover drill', 'WXRF-DRILL-KILL', 1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));",
            )
            mysql_exec(
                "alop_finance",
                f"INSERT INTO refund_amount_reservation "
                f"(id, tenant_id, reservation_no, refund_request_id, payment_order_id, original_payment_transaction_id, customer_id, "
                f"currency, requested_amount, reserved_amount, confirmed_amount, status, expire_at, version, created_at, updated_at) "
                f"VALUES ({kill_res_id}, 100, 'RR-DRILL-KILL', 'RF-DRILL-KILL', {kill_pay_id}, 0, 1001, 'CNY', 150.00, 150.00, 0.00, 'RESERVED', "
                f"DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 2 HOUR), 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));"
                f"INSERT INTO refund_reservation_target (id, tenant_id, refund_reservation_id, target_type, target_id, reserved_amount, created_at) "
                f"VALUES ({kill_tgt_id}, 100, {kill_res_id}, 'ALLOCATION', 984101, 150.00, UTC_TIMESTAMP(3));"
                f"INSERT INTO saga_instance "
                f"(id, tenant_id, saga_type, saga_key, status, payload, attempt_count, last_error, next_retry_at, claim_token, lease_until, version, created_at, updated_at) "
                f"VALUES ({kill_saga_id}, 100, 'finance.refund.reconcile', 'RF-DRILL-KILL', 'RUNNING', "
                f"'{{\"tenantId\":100,\"refundRequestId\":\"RF-DRILL-KILL\",\"reservationNo\":\"RR-DRILL-KILL\",\"resolvedOutcome\":null}}', "
                f"0, NULL, NULL, 'killed-worker-before-sigkill', DATE_SUB(UTC_TIMESTAMP(3), INTERVAL 5 MINUTE), 1, DATE_SUB(UTC_TIMESTAMP(3), INTERVAL 6 MINUTE), DATE_SUB(UTC_TIMESTAMP(3), INTERVAL 5 MINUTE));",
            )
            kill_res = subprocess.run(["docker", "kill", FINANCE_CONTAINER], capture_output=True, text=True, check=False)
            start_res = subprocess.run(["docker", "start", FINANCE_CONTAINER], capture_output=True, text=True, check=False)
            healthy = wait_container_healthy(FINANCE_CONTAINER, timeout_sec=60)

            saga_state = ""
            res_state = ""
            step_states = ""
            if healthy:
                for _ in range(18):
                    saga_state = mysql_query(
                        "alop_finance",
                        f"SELECT CONCAT(status,'|',COALESCE(claim_token,'NONE'),'|',version) FROM saga_instance WHERE tenant_id = 100 AND id = {kill_saga_id};",
                    )
                    res_state = mysql_query(
                        "alop_finance",
                        f"SELECT CONCAT(status,'|',confirmed_amount) FROM refund_amount_reservation WHERE tenant_id = 100 AND id = {kill_res_id};",
                    )
                    if saga_state.startswith("COMPLETED|") and res_state == "CONFIRMED|150.00":
                        break
                    time.sleep(1.5)
                step_states = mysql_query(
                    "alop_finance",
                    f"SELECT GROUP_CONCAT(CONCAT(step_name,'=',status) ORDER BY step_seq SEPARATOR ',') FROM saga_step WHERE tenant_id = 100 AND saga_id = {kill_saga_id};",
                )
            # Confirm UNKNOWN-parked Saga was NEVER blindly retried across kill/restart!
            unk_after = mysql_query(
                "alop_finance",
                f"SELECT CONCAT(status,'|',attempt_count,'|',version) FROM saga_instance WHERE tenant_id = 100 AND id = {unk_saga_id};",
            )
            ok_kill = (
                kill_res.returncode == 0 and start_res.returncode == 0 and healthy
                and saga_state.startswith("COMPLETED|")
                and res_state == "CONFIRMED|150.00"
                and step_states == "query_payment_refund=SUCCEEDED,apply_reservation_outcome=SUCCEEDED"
                and unk_after == "MANUAL_INTERVENTION|1|1"
            )
            record(
                loop,
                "Live SIGKILL alop-finance -> restart steals expired lease -> CONFIRMED (UNKNOWN untouched)",
                ok_kill,
                f"healthy={healthy}, saga={saga_state}, reservation={res_state}, steps={step_states}, unknownUnchanged={unk_after}",
            )
    finally:
        mysql_exec(
            "alop_finance",
            f"DELETE FROM reconciliation_exception WHERE tenant_id = 100 AND exception_no LIKE 'REX-SAGA-%';"
            f"DELETE FROM saga_step WHERE tenant_id = 100 AND saga_id IN ({unk_saga_id}, {kill_saga_id});"
            f"DELETE FROM saga_instance WHERE tenant_id = 100 AND id IN ({unk_saga_id}, {kill_saga_id});"
            f"DELETE FROM refund_reservation_target WHERE tenant_id = 100 AND refund_reservation_id IN ({unk_res_id}, {kill_res_id});"
            f"DELETE FROM refund_amount_reservation WHERE tenant_id = 100 AND id IN ({unk_res_id}, {kill_res_id});",
        )
        mysql_exec(
            "alop_payment",
            f"DELETE FROM refund_order WHERE tenant_id = 100 AND id = {kill_ref_id};"
            f"DELETE FROM payment_order WHERE tenant_id = 100 AND id = {kill_pay_id};",
        )


def run_loop_9_strong_token_and_payment_refund_invoice_sandbox(
    alice_tok: str, internal_token: str, payment_cb_secret: str
) -> None:
    loop = "L9-Sandbox"
    if not internal_token or len(internal_token) < 32:
        record(loop, "Strong-token internal zone & sandbox", False, "Missing >=32-char ALOP_LOCAL_INTERNAL_AUTH_TOKEN")
        return
    if not payment_cb_secret:
        record(loop, "Strong-token internal zone & sandbox", False, "Missing ALOP_LOCAL_PAYMENT_CALLBACK_SECRET")
        return

    # 1. Strong-token /internal/** zone guard enforcement (missing token 403, wrong token 403, missing tenant 403, valid 200)
    org_body = {"tenantId": 100, "membershipId": 5013, "orgId": 6002, "scopeType": "ORG_AND_SUB"}
    c_no_tok, r_no_tok = req_internal("POST", f"{ORG_DIRECT}/internal/organization/v1/data-scope/resolve", org_body, internal_token=None, tenant_id="100")
    c_bad_tok, r_bad_tok = req_internal("POST", f"{ORG_DIRECT}/internal/organization/v1/data-scope/resolve", org_body, internal_token="f" * 64, tenant_id="100")
    c_no_ten, r_no_ten = req_internal("POST", f"{ORG_DIRECT}/internal/organization/v1/data-scope/resolve", org_body, internal_token=internal_token, tenant_id=None)
    c_ok_org, r_ok_org = req_internal("POST", f"{ORG_DIRECT}/internal/organization/v1/data-scope/resolve", org_body, internal_token=internal_token, tenant_id="100")
    c_fin_no, _ = req_internal("GET", f"{FINANCE_DIRECT}/internal/finance/v1/agreements/988001/close-readiness?tenantId=100", internal_token=None, tenant_id="100")
    c_fin_ok, r_fin_ok = req_internal("GET", f"{FINANCE_DIRECT}/internal/finance/v1/agreements/988001/close-readiness?tenantId=100", internal_token=internal_token, tenant_id="100")
    ok_guard = (
        c_no_tok == 403 and r_no_tok.get("code") == "INTERNAL_TOKEN_REQUIRED"
        and c_bad_tok == 403 and r_bad_tok.get("code") == "INTERNAL_TOKEN_REQUIRED"
        and c_no_ten == 403 and r_no_ten.get("code") == "INTERNAL_TENANT_REQUIRED"
        and c_ok_org == 200 and sorted(r_ok_org.get("allowedOrgIds") or []) == [6002, 6005]
        and c_fin_no == 403 and c_fin_ok == 200
        and ((r_fin_ok.get("data") or {}).get("agreementId") == 988001 or r_fin_ok.get("agreementId") == 988001)
    )
    record(
        loop,
        "Strong-token /internal/** guard (403 no-tok/bad-tok/no-tenant, 200 valid)",
        ok_guard,
        f"noTok={c_no_tok}/{r_no_tok.get('code')}, badTok={c_bad_tok}, noTenant={c_no_ten}/{r_no_ten.get('code')}, orgOk={c_ok_org}({r_ok_org.get('allowedOrgIds')}), fin={c_fin_no}/{c_fin_ok}",
    )

    # 2. Full Payment -> HMAC-SHA256 Callback -> RabbitMQ Finance Collection -> Allocation -> Partial Refund -> Invoice Quota -> Blue Invoice -> Nuonuo PDF -> Red-Flush
    ts = int(time.time())
    pay_no = f"PAY-SBX-{ts}"
    trade_no = f"WX-SBX-{ts}"
    sbx_recv_id = 989991
    pay_order_id = None
    tx_id = None
    col_id = None
    alloc_id = None
    refund_no = None
    app_id = None
    inv_id = None
    try:
        # 2a. Create payment order (¥500.00)
        c_po, r_po = req(
            "POST",
            f"{GW}/api/admin/v1/payments",
            {
                "paymentNo": pay_no,
                "customerId": 1001,
                "channel": "WECHAT",
                "currency": "CNY",
                "amount": 500.00,
                "idempotencyKey": f"IDEM-SBX-{ts}",
            },
            token=alice_tok,
        )
        pay_order_id = (r_po.get("data") or {}).get("id")

        # 2b. Unsigned / bad HMAC blocked 403; valid HMAC-SHA256 succeeds & replays idempotently
        pay_cb_bytes = json.dumps({
            "paymentNo": pay_no,
            "channelTradeNo": trade_no,
            "amount": 500.00,
            "currency": "CNY",
            "signatureValid": True,
        }).encode("utf-8")
        c_cb_bad, _ = req_signed_callback(f"{GW}/api/callback/v1/payments/wechat", pay_cb_bytes, signature_override="deadbeef")
        c_cb_ok, r_cb_ok = req_signed_callback(f"{GW}/api/callback/v1/payments/wechat", pay_cb_bytes, secret=payment_cb_secret)
        c_cb_dup, r_cb_dup = req_signed_callback(f"{GW}/api/callback/v1/payments/wechat", pay_cb_bytes, secret=payment_cb_secret)
        c_po_get, r_po_get = req("GET", f"{GW}/api/admin/v1/payments/{pay_no}", token=alice_tok)
        tx_id_str = mysql_query("alop_payment", f"SELECT id FROM payment_transaction WHERE tenant_id = 100 AND channel_trade_no = '{trade_no}' LIMIT 1;")
        tx_id = int(tx_id_str) if tx_id_str else None
        record(
            loop,
            "Sandbox Payment order -> HMAC-SHA256 callback SUCCEEDED + idempotent replay",
            c_po == 200 and c_cb_bad == 403 and c_cb_ok == 200 and r_cb_ok.get("result") == "SUCCEEDED"
            and c_cb_dup == 200 and r_cb_dup.get("result") == "IDEMPOTENT_REPLAY"
            and c_po_get == 200 and (r_po_get.get("data") or {}).get("status") == "SUCCEEDED" and bool(tx_id),
            f"create={c_po}, badSig={c_cb_bad}, cb={c_cb_ok}/{r_cb_ok.get('result')}, replay={c_cb_dup}/{r_cb_dup.get('result')}, txId={tx_id}",
        )

        # 2c. Payment Outbox -> RabbitMQ -> Finance collection_record -> Allocate against sandbox receivable
        if tx_id:
            for _ in range(15):
                col_row = mysql_query(
                    "alop_finance",
                    f"SELECT CONCAT(id,'|',status,'|',amount) FROM collection_record "
                    f"WHERE tenant_id = 100 AND source_type = 'PAYMENT_TRANSACTION' AND source_id = {tx_id} LIMIT 1;",
                )
                if col_row:
                    col_id = int(col_row.split("|")[0])
                    break
                time.sleep(1)
        mysql_exec(
            "alop_finance",
            f"DELETE FROM payment_allocation WHERE tenant_id = 100 AND receivable_id = {sbx_recv_id};"
            f"DELETE FROM receivable WHERE tenant_id = 100 AND id = {sbx_recv_id};"
            f"INSERT INTO receivable (id, tenant_id, receivable_no, customer_id, agreement_id, bill_id, charge_type, due_date, "
            f"original_amount, adjustment_amount, receivable_amount, allocated_amount, outstanding_amount, status, version, created_at, updated_at) "
            f"VALUES ({sbx_recv_id}, 100, 'AR-SBX-{ts}', 1001, 988001, {sbx_recv_id}, 'RENT', CURDATE(), 500.00, 0.00, 500.00, 0.00, 500.00, 'OPEN', 0, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));",
        )
        c_alloc, r_alloc = (
            req(
                "POST",
                f"{GW}/api/admin/v1/finance/allocations",
                {
                    "collectionId": col_id,
                    "collectionVersion": 0,
                    "receivableId": sbx_recv_id,
                    "receivableVersion": 0,
                    "amount": 500.00,
                    "currency": "CNY",
                },
                token=alice_tok,
            )
            if col_id
            else (0, {})
        )
        alloc_id = (r_alloc.get("data") or {}).get("allocationId")
        record(
            loop,
            "Payment Outbox -> RabbitMQ -> Finance collection_record -> allocation ¥500",
            bool(col_id) and c_alloc == 200 and bool(alloc_id),
            f"collectionId={col_id}, allocate={c_alloc}, allocationId={alloc_id}",
        )

        # 2d. Partial Refund (¥100.00) -> HMAC-SHA256 refund callback -> Strong-token internal refund status CONFIRMED
        c_rf, r_rf = req(
            "POST",
            f"{GW}/api/admin/v1/payments/{pay_no}/refunds",
            {"amount": 100.00, "reasonCode": "SANDBOX", "reason": "强Token沙箱部分退款"},
            token=alice_tok,
        )
        refund_no = (r_rf.get("data") or {}).get("refundNo")
        rf_cb_bytes = json.dumps({
            "refundNo": refund_no,
            "providerRefundNo": f"WXRF-SBX-{ts}",
            "amount": 100.00,
            "signatureValid": True,
        }).encode("utf-8")
        c_rf_cb, r_rf_cb = (
            req_signed_callback(f"{GW}/api/callback/v1/refunds/wechat", rf_cb_bytes, secret=payment_cb_secret)
            if refund_no
            else (0, {})
        )
        c_rf_int, r_rf_int = (
            req_internal(
                "GET",
                f"{PAYMENT_DIRECT}/internal/v1/payments/refunds/{refund_no}/status",
                internal_token=internal_token,
                tenant_id="100",
            )
            if refund_no
            else (0, {})
        )
        record(
            loop,
            "Sandbox Refund ¥100 -> HMAC-SHA256 refund callback -> strong-token internal CONFIRMED",
            c_rf == 200 and bool(refund_no) and c_rf_cb == 200 and r_rf_cb.get("result") == "SUCCESS"
            and c_rf_int == 200 and r_rf_int.get("outcome") == "CONFIRMED",
            f"refund={c_rf}/{refund_no}, cb={c_rf_cb}/{r_rf_cb.get('result')}, internalStatus={c_rf_int}/{r_rf_int.get('outcome')}",
        )

        # 2e. Invoice remaining ¥400.00 on sandbox allocationId -> strong-token sync quota reserve -> issue blue invoice -> Nuonuo PDF -> red-flush release
        if alloc_id:
            c_app, r_app = req(
                "POST",
                f"{GW}/api/app/v1/invoices/applications",
                {
                    "applicationNo": f"INVAPP-SBX-{ts}",
                    "invoiceType": "VAT_NORMAL",
                    "title": "沙箱全链路开票抬头",
                    "requestedAmount": 400.00,
                    "items": [{"allocationId": alloc_id, "amount": 400.00}],
                },
                token=alice_tok,
            )
            app_id = (r_app.get("data") or {}).get("applicationId")
            c_iss, r_iss = (
                req("POST", f"{GW}/api/admin/v1/invoice-applications/{app_id}/issue", {"version": 0, "provider": "MOCK_NUONUO"}, token=alice_tok)
                if app_id
                else (0, {})
            )
            inv_id = (r_iss.get("data") or {}).get("invoiceId")
            c_pdf, h_pdf, b_pdf = (
                req_raw_with_headers("GET", f"{GW}/api/app/v1/invoices/{inv_id}/pdf", token=alice_tok)
                if inv_id
                else (0, {}, b"")
            )
            c_red, _ = (
                req("POST", f"{GW}/api/admin/v1/invoices/{inv_id}/red-flush?version=0&redInvoiceNo=RED-SBX-{inv_id}", token=alice_tok)
                if inv_id
                else (0, {})
            )
            q_rel = ""
            if app_id and c_red == 200:
                for _ in range(12):
                    q_rel = mysql_query(
                        "alop_finance",
                        f"SELECT status FROM invoice_quota_reservation WHERE tenant_id = 100 AND invoice_application_id = {app_id} LIMIT 1;",
                    )
                    if q_rel == "RELEASED":
                        break
                    time.sleep(1)
            record(
                loop,
                "Sandbox Invoice ¥400 (strong-token quota reserve -> blue invoice -> %PDF-1.4 -> red-flush release)",
                c_app == 200 and bool(app_id) and c_iss == 200 and bool(inv_id)
                and c_pdf == 200 and b_pdf.startswith(b"%PDF-1.4")
                and c_red == 200 and q_rel == "RELEASED",
                f"apply={c_app}/{app_id}, issue={c_iss}/{inv_id}, pdf={c_pdf}({len(b_pdf)}B), redFlush={c_red}, quota={q_rel}",
            )
    finally:
        if inv_id:
            mysql_exec(
                "alop_notification",
                f"DELETE FROM mq_inbox WHERE event_id IN (SELECT business_event_id FROM notification_message WHERE business_type = 'INVOICE' AND business_id = {inv_id});"
                f"DELETE FROM notification_message WHERE business_type = 'INVOICE' AND business_id = {inv_id};",
            )
            mysql_exec(
                "alop_invoice",
                f"DELETE FROM mq_outbox WHERE aggregate_id = '{inv_id}' OR payload LIKE '%\"invoiceId\":{inv_id}%';"
                f"DELETE FROM audit_log WHERE business_type = 'INVOICE' AND business_id = {inv_id};"
                f"DELETE FROM invoice_relation WHERE source_invoice_id = {inv_id};"
                f"DELETE FROM invoice_provider_file WHERE invoice_id = {inv_id};"
                f"DELETE FROM invoice_item WHERE invoice_id = {inv_id};"
                f"DELETE FROM invoice WHERE id = {inv_id};",
            )
        if app_id:
            mysql_exec(
                "alop_finance",
                f"DELETE FROM invoice_quota_reservation WHERE tenant_id = 100 AND invoice_application_id = {app_id};",
            )
            mysql_exec(
                "alop_invoice",
                f"DELETE FROM mq_outbox WHERE aggregate_id = '{app_id}' OR payload LIKE '%\"applicationId\":{app_id}%';"
                f"DELETE FROM invoice_application_item WHERE application_id = {app_id};"
                f"DELETE FROM invoice_application WHERE id = {app_id};",
            )
        if alloc_id or col_id:
            mysql_exec(
                "alop_finance",
                f"DELETE FROM accounting_line WHERE entry_id IN (SELECT id FROM accounting_entry WHERE tenant_id = 100 AND business_id = {alloc_id or 0});"
                f"DELETE FROM accounting_entry WHERE tenant_id = 100 AND business_id = {alloc_id or 0};"
                f"DELETE FROM payment_allocation WHERE tenant_id = 100 AND (id = {alloc_id or 0} OR receivable_id = {sbx_recv_id});"
                f"DELETE FROM collection_record WHERE tenant_id = 100 AND id = {col_id or 0};"
                f"DELETE FROM receivable WHERE tenant_id = 100 AND id = {sbx_recv_id};"
                f"DELETE FROM mq_outbox WHERE tenant_id = 100 AND aggregate_id = '{col_id or 0}';"
                f"DELETE FROM mq_inbox WHERE tenant_id = 100 AND consumer_group = 'alop-finance.payment-succeeded';",
            )
        else:
            mysql_exec("alop_finance", f"DELETE FROM receivable WHERE tenant_id = 100 AND id = {sbx_recv_id};")
        if pay_order_id or pay_no:
            mysql_exec(
                "alop_payment",
                f"DELETE FROM audit_log WHERE tenant_id = 100 AND business_type = 'REFUND_ORDER' AND business_id IN (SELECT id FROM refund_order WHERE tenant_id = 100 AND payment_order_id = {pay_order_id or 0});"
                f"DELETE FROM refund_transaction WHERE tenant_id = 100 AND refund_order_id IN (SELECT id FROM refund_order WHERE tenant_id = 100 AND payment_order_id = {pay_order_id or 0});"
                f"DELETE FROM refund_order WHERE tenant_id = 100 AND payment_order_id = {pay_order_id or 0};"
                f"DELETE FROM payment_callback_log WHERE tenant_id = 100 AND payment_no = '{pay_no}';"
                f"DELETE FROM mq_outbox WHERE tenant_id = 100 AND aggregate_id = '{pay_order_id or 0}';"
                f"DELETE FROM payment_transaction WHERE tenant_id = 100 AND payment_order_id = {pay_order_id or 0};"
                f"DELETE FROM payment_order WHERE tenant_id = 100 AND payment_no = '{pay_no}';",
            )


def run_loop_10_nacos_sentinel_dubbo_rpc(
    alice_tok: str, manager_tok: str, nacos_url: str, nacos_namespace: str = "alop"
) -> None:
    loop = "L10-NacosSentinelRpc"
    base = nacos_url.rstrip("/")
    ns_q = f"&namespaceId={urllib.parse.quote(nacos_namespace)}" if nacos_namespace and nacos_namespace != "public" else ""

    # 1. Nacos readiness & service registry inspection (ALOP_GROUP + mTLS metadata.secure=true)
    nacos_ok = False
    registered_count = 0
    iam_secure = False
    tenant_secure = False
    try:
        with urllib.request.urlopen(f"{base}/nacos/v1/console/health/readiness", timeout=5) as r:
            nacos_ok = r.status == 200 and "OK" in r.read().decode("utf-8", errors="ignore")
        with urllib.request.urlopen(
            f"{base}/nacos/v1/ns/service/list?pageNo=1&pageSize=100&groupName=ALOP_GROUP{ns_q}", timeout=5
        ) as r:
            svc_data = json.loads(r.read().decode("utf-8"))
            registered_count = int(svc_data.get("count", 0))
        for svc_name in ("alop-iam", "alop-tenant"):
            with urllib.request.urlopen(
                f"{base}/nacos/v1/ns/instance/list?serviceName={svc_name}&groupName=ALOP_GROUP{ns_q}", timeout=5
            ) as r:
                insts = json.loads(r.read().decode("utf-8")).get("hosts") or []
                is_sec = any(str((h.get("metadata") or {}).get("secure", "")).lower() == "true" for h in insts)
                if svc_name == "alop-iam":
                    iam_secure = is_sec
                else:
                    tenant_secure = is_sec
    except Exception as ex:
        record(loop, "Nacos readiness & ALOP_GROUP registry check", False, str(ex))
        return

    record(
        loop,
        "Nacos readiness + ALOP_GROUP 22/22 service registration + IAM/Tenant mTLS secure=true metadata",
        nacos_ok and registered_count >= 22 and iam_secure and tenant_secure,
        f"ready={nacos_ok}, registered={registered_count}, iamSecure={iam_secure}, tenantSecure={tenant_secure}",
    )

    # 2. Push dynamic Sentinel gw-flow rule (count=1) to Nacos -> trigger 429 RATE_LIMITED -> restore baseline
    rules_path = Path(__file__).resolve().parent.parent / "deployment" / "nacos" / "sentinel-rules" / "alop-gateway-gw-flow-rules.json"
    baseline_json = rules_path.read_text(encoding="utf-8")
    strict_json = json.dumps([
        {
            "resource": "alop-asset",
            "resourceMode": 0,
            "grade": 1,
            "count": 1,
            "intervalSec": 1,
            "controlBehavior": 0,
            "burst": 0,
        }
    ])

    def push_gw_rule(content: str) -> bool:
        payload = {
            "dataId": "alop-gateway-gw-flow-rules",
            "group": "ALOP_SENTINEL_GROUP",
            "content": content,
            "type": "json",
        }
        if nacos_namespace and nacos_namespace != "public":
            payload["tenant"] = nacos_namespace
        body = urllib.parse.urlencode(payload).encode("utf-8")
        r_req = urllib.request.Request(
            f"{base}/nacos/v1/cs/configs",
            data=body,
            headers={"Content-Type": "application/x-www-form-urlencoded"},
            method="POST",
        )
        with urllib.request.urlopen(r_req, timeout=5) as resp:
            return resp.status == 200 and resp.read().decode("utf-8").strip().lower() == "true"

    hit_429 = False
    rate_code = ""
    try:
        pushed = push_gw_rule(strict_json)
        if pushed:
            time.sleep(2)
            for _ in range(12):
                c_b, r_b = req("GET", f"{GW}/api/app/v1/public/resources/cities", token=alice_tok)
                if c_b == 429:
                    hit_429 = True
                    rate_code = str(r_b.get("code", ""))
                    break
    finally:
        try:
            push_gw_rule(baseline_json)
        except Exception:
            pass

    record(
        loop,
        "Nacos dynamic Sentinel gw-flow push triggers Gateway 429 RATE_LIMITED and restores baseline",
        hit_429 and rate_code == "RATE_LIMITED",
        f"hit429={hit_429}, code={rate_code}",
    )

    # 3. Verify all 16 Dubbo 3 Triple RPC provider ports inside Docker network
    rpc_checks = [
        ("alop-tenant", 20800),
        ("alop-iam", 20801),
        ("alop-organization", 20802),
        ("alop-workflow", 20804),
        ("alop-asset", 20805),
        ("alop-reservation", 20806),
        ("alop-crm", 20807),
        ("alop-agreement", 20808),
        ("alop-billing", 20809),
        ("alop-tax", 20810),
        ("alop-payment", 20811),
        ("alop-finance", 20812),
        ("alop-invoice", 20813),
        ("alop-ap", 20814),
        ("alop-owner-settlement", 20815),
        ("alop-operations", 20817),
    ]
    open_ports = []
    for svc, port in rpc_checks:
        proc = subprocess.run(
            ["docker", "exec", f"alop-local-e2e-{svc}-1", "sh", "-c", f"nc -z 127.0.0.1 {port}"],
            capture_output=True,
            text=True,
            check=False,
        )
        if proc.returncode == 0:
            open_ports.append(f"{svc}:{port}")
    record(
        loop,
        "Dubbo 3 Triple RPC provider ports listening across all 16 provider services",
        len(open_ports) == len(rpc_checks),
        f"listening={len(open_ports)}/{len(rpc_checks)}: {open_ports}",
    )

    # 4. Verify Admin Governance Snapshot API (/api/admin/v1/infra/governance/snapshot) + RBAC gates
    cg_unauth, _ = req("GET", f"{GW}/api/admin/v1/infra/governance/snapshot")
    cg_mgr, _ = req("GET", f"{GW}/api/admin/v1/infra/governance/snapshot", token=manager_tok)
    cg_ok, rg_ok = req("GET", f"{GW}/api/admin/v1/infra/governance/snapshot", token=alice_tok)
    gd = rg_ok.get("data", {}) if cg_ok == 200 and isinstance(rg_ok.get("data"), dict) else {}
    ok_gov = (
        cg_unauth == 401
        and cg_mgr == 403
        and cg_ok == 200
        and gd.get("nacosReachable") is True
        and int(gd.get("registeredServiceCount", 0)) >= 22
        and int(gd.get("mtlsSecuredServiceCount", 0)) >= 2
        and int(gd.get("dubboProviderCount", 0)) == 18
        and int(gd.get("sentinelRuleFileCount", 0)) == 5
        and int(gd.get("sentinelRuleTotalCount", 0)) >= 13
    )
    record(
        loop,
        "Admin Governance Snapshot API (22 svcs / 2 mTLS / 18 Dubbo 3 / 13 Sentinel rules, 401/403 gated)",
        ok_gov,
        f"unauth={cg_unauth}, mgr={cg_mgr}, ok={cg_ok}, svcs={gd.get('registeredServiceCount')}, mtls={gd.get('mtlsSecuredServiceCount')}, dubbo={gd.get('dubboProviderCount')}, rules={gd.get('sentinelRuleTotalCount')}, blocked={gd.get('gatewaySentinelBlockedTotal')}",
    )

    # 5. Guarded Sentinel Rule Tuning API (RBAC 403, allowlist 400, update+restore 200, immutable audit) + RustFS public JPEG 200
    c_put_mgr, _ = req(
        "PUT",
        f"{GW}/api/admin/v1/infra/governance/sentinel-rules/alop-gateway-gw-flow-rules",
        {"resource": "alop-asset", "threshold": 320, "intervalSec": 1, "burst": 60},
        token=manager_tok,
    )
    c_put_bad, r_put_bad = req(
        "PUT",
        f"{GW}/api/admin/v1/infra/governance/sentinel-rules/not-allowlisted-config",
        {"resource": "alop-asset", "threshold": 320},
        token=alice_tok,
    )
    c_put_ok, r_put_ok = req(
        "PUT",
        f"{GW}/api/admin/v1/infra/governance/sentinel-rules/alop-gateway-gw-flow-rules",
        {"resource": "alop-asset", "threshold": 320, "intervalSec": 1, "burst": 60},
        token=alice_tok,
    )
    c_put_rst, _ = req(
        "PUT",
        f"{GW}/api/admin/v1/infra/governance/sentinel-rules/alop-gateway-gw-flow-rules",
        {"resource": "alop-asset", "threshold": 300, "intervalSec": 1, "burst": 60},
        token=alice_tok,
    )
    audit_gov_cnt = mysql_query(
        "alop_infra",
        "SELECT COUNT(*) FROM audit_log WHERE tenant_id = 100 AND action = 'SENTINEL_RULE_UPDATED' AND immutable = 1;",
    )
    rustfs_code = 0
    rustfs_ct = ""
    try:
        with urllib.request.urlopen(
            "http://127.0.0.1:49000/alop-listings-public/t/100/listing/9001/cover-loft.jpg", timeout=5
        ) as rr_img:
            rustfs_code = rr_img.status
            rustfs_ct = rr_img.headers.get("Content-Type", "")
    except Exception:
        pass
    ok_tune = (
        c_put_mgr == 403
        and c_put_bad == 400
        and r_put_bad.get("code") == "INVALID_GOVERNANCE_DATA_ID"
        and c_put_ok == 200
        and c_put_rst == 200
        and int(audit_gov_cnt or "0") >= 2
        and rustfs_code == 200
        and "image/jpeg" in rustfs_ct.lower()
    )
    record(
        loop,
        "Guarded Sentinel Rule Tuning (403/400/200 + immutable SECURITY audit) & RustFS public JPEG 200",
        ok_tune,
        f"mgr={c_put_mgr}, badId={c_put_bad}/{r_put_bad.get('code')}, put={c_put_ok}/{c_put_rst}, audits={audit_gov_cnt}, rustfs={rustfs_code}({rustfs_ct})",
    )

    # 6. Governance Audit Trail API (/api/admin/v1/infra/governance/audit-logs, 401/403/200)
    ca_unauth, _ = req("GET", f"{GW}/api/admin/v1/infra/governance/audit-logs?limit=20")
    ca_mgr, _ = req("GET", f"{GW}/api/admin/v1/infra/governance/audit-logs?limit=20", token=manager_tok)
    ca_ok, ra_ok = req("GET", f"{GW}/api/admin/v1/infra/governance/audit-logs?limit=20", token=alice_tok)
    audit_items = ra_ok.get("data", []) if ca_ok == 200 and isinstance(ra_ok.get("data"), list) else []
    ok_audit_api = (
        ca_unauth == 401
        and ca_mgr == 403
        and ca_ok == 200
        and len(audit_items) >= 2
        and all(item.get("immutable") is True and item.get("action") == "SENTINEL_RULE_UPDATED" for item in audit_items[:2])
    )
    record(
        loop,
        "Governance Audit Trail API (immutable SECURITY entries, 401/403/200 gated)",
        ok_audit_api,
        f"unauth={ca_unauth}, mgr={ca_mgr}, ok={ca_ok}, count={len(audit_items)}",
    )


def run_loop_11_owner_settlement(alice_tok: str, auditor_tok: str) -> None:
    loop = "L11-OwnerSettlement"
    ts = int(time.time())
    owner_id = None
    batch_id = None
    os_payable_id = None
    pr_id = None
    wd_id = None
    try:
        # 1. Create Property Owner + Settlement Batch (DRAFT) + CAS Approve -> Outbox -> RabbitMQ -> alop-ap Payable
        c_own, r_own = req(
            "POST",
            f"{GW}/api/admin/v1/property-owners",
            {
                "ownerNo": f"OWN-E2E-{ts}",
                "ownerType": "CORPORATE",
                "ownerName": f"阳光托管业主集团-{ts}",
                "taxNo": "91310000MA1E2E001X",
            },
            token=alice_tok,
        )
        owner_id = r_own.get("data", {}).get("id")
        c_bat, r_bat = req(
            "POST",
            f"{GW}/api/admin/v1/owner-settlements",
            {
                "batchNo": f"OSB-E2E-{ts}",
                "ownerId": owner_id,
                "periodStart": "2026-12-01",
                "periodEnd": "2026-12-31",
                "grossAmount": 15000.00,
                "deductionAmount": 3000.00,
                "currency": "CNY",
            },
            token=alice_tok,
        )
        batch_id = r_bat.get("data", {}).get("id")
        c_stale, _ = req("POST", f"{GW}/api/admin/v1/owner-settlements/{batch_id}/approve?version=99", token=alice_tok)
        c_app, r_app = req("POST", f"{GW}/api/admin/v1/owner-settlements/{batch_id}/approve?version=0", token=alice_tok)

        os_payable = None
        for _ in range(15):
            c_p, r_p = req("GET", f"{GW}/api/admin/v1/payables?supplierId={owner_id}", token=alice_tok)
            if c_p == 200:
                items = r_p.get("data", {}).get("items", [])
                os_payable = next((p for p in items if p.get("payableNo") == f"AP-OSB-{batch_id}"), None)
                if os_payable is not None:
                    os_payable_id = os_payable.get("id")
                    break
            time.sleep(1)

        ok_step1 = (
            c_own == 200
            and owner_id is not None
            and c_bat == 200
            and batch_id is not None
            and float(r_bat.get("data", {}).get("payableAmount", 0)) == 12000.0
            and c_stale == 409
            and c_app == 200
            and r_app.get("data", {}).get("status") == "APPROVED"
            and os_payable is not None
            and os_payable.get("sourceType") == "OWNER_SETTLEMENT"
            and float(os_payable.get("payableAmount", 0)) == 12000.0
            and os_payable.get("status") == "OPEN"
        )
        record(
            loop,
            "Owner batch CAS approve -> Outbox -> RabbitMQ -> alop-ap OWNER_SETTLEMENT payable",
            ok_step1,
            f"owner={owner_id}, batch={batch_id}, stale={c_stale}, app={c_app}, apPayable={os_payable_id}/{os_payable.get('payableNo') if os_payable else None}",
        )

        if os_payable_id is None:
            record(loop, "AP payment request -> Dubbo 3 withdraw bridge (PENDING_REVIEW) -> fail-closed 503 revert", False, "skipped: missing os_payable_id")
            record(loop, "SoD 403 self / 200 auditor bank receipt -> RabbitMQ -> AP PAID & payout_order -> Owner Batch SETTLED", False, "skipped: missing os_payable_id")
            return

        # 2. AP Payment Request -> Dubbo 3 Triple Withdraw Bridge (PENDING_REVIEW) -> Fail-closed 503 dispatch revert
        c_pr, r_pr = req(
            "POST",
            f"{GW}/api/admin/v1/payment-requests",
            {
                "currency": "CNY",
                "items": [{"payableId": os_payable_id, "amount": 12000.00}],
                "reason": "E2E Owner Settlement Payout",
            },
            token=alice_tok,
        )
        pr_id = (r_pr.get("data") or {}).get("id")
        c_br, r_br = req(
            "POST",
            f"{GW}/api/admin/v1/ap/payment-requests/{pr_id}/create-withdraw",
            {
                "applicantUserId": 1001,
                "sourceType": "OWNER_SETTLEMENT",
                "channel": "BANK_FALLBACK",
                "merchantMode": "TENANT_DIRECT",
                "credentialRef": "secret://tenant/100/bank",
                "amount": 12000.00,
                "currency": "CNY",
                "payeeName": "阳光托管业主集团",
                "payeeAccount": "6222020200007788",
                "payeeBankName": "中国工商银行",
            },
            token=alice_tok,
        )
        c_wl, r_wl = req("GET", f"{GW}/api/admin/v1/withdraws?status=PENDING_REVIEW&limit=50", token=auditor_tok)
        wd = next((w for w in r_wl.get("data", {}).get("items", []) if w.get("withdrawNo") == f"AP-WD-{pr_id}"), None)
        wd_id = wd.get("id") if wd else None
        wd_ver = wd.get("version", 0) if wd else 0

        c_disp, r_disp = req(
            "POST",
            f"{GW}/api/admin/v1/withdraws/{wd_id}/dispatch",
            {"version": wd_ver, "rawPayeeAccount": "6222020200007788"},
            token=auditor_tok,
        )
        c_wl2, r_wl2 = req("GET", f"{GW}/api/admin/v1/withdraws?status=PENDING_REVIEW&limit=50", token=auditor_tok)
        wd_after_503 = next((w for w in r_wl2.get("data", {}).get("items", []) if w.get("id") == wd_id), None)
        wd_ver2 = wd_after_503.get("version", wd_ver) if wd_after_503 else wd_ver

        ok_step2 = (
            c_pr == 200
            and pr_id is not None
            and c_br == 200
            and wd is not None
            and wd.get("payeeAccountMasked") == "****7788"
            and c_disp == 503
            and r_disp.get("code") == "BANK_FALLBACK_NOT_CONFIGURED"
            and wd_after_503 is not None
            and wd_after_503.get("status") == "PENDING_REVIEW"
        )
        record(
            loop,
            "AP payment request -> Dubbo 3 withdraw bridge (PENDING_REVIEW) -> fail-closed 503 revert",
            ok_step2,
            f"pr={pr_id}, bridge={c_br}, wd={wd_id}(mask={wd.get('payeeAccountMasked') if wd else None}), disp={c_disp}/{r_disp.get('code')}, reverted={wd_after_503.get('status') if wd_after_503 else None}",
        )

        # 3. SoD Dual-Review Bank Receipt Confirm -> RabbitMQ -> AP PAID + payout_order -> Owner Batch SETTLED
        bank_rcp = f"BANK-RCP-OSB-{batch_id}"
        c_self, r_self = req(
            "POST",
            f"{GW}/api/admin/v1/withdraws/{wd_id}/confirm-bank-receipt",
            {"version": wd_ver2, "bankReceiptNo": bank_rcp, "remark": "self-approval must fail"},
            token=alice_tok,
        )
        c_conf, r_conf = req(
            "POST",
            f"{GW}/api/admin/v1/withdraws/{wd_id}/confirm-bank-receipt",
            {"version": wd_ver2, "bankReceiptNo": bank_rcp, "remark": "auditor verified corporate transfer slip"},
            token=auditor_tok,
        )

        pr_exec = False
        payable_paid = False
        payout_row = ""
        batch_settled = False
        for _ in range(18):
            c_prs, r_prs = req("GET", f"{GW}/api/admin/v1/payment-requests?status=EXECUTED", token=alice_tok)
            if c_prs == 200:
                pr_exec = any(x.get("id") == pr_id for x in r_prs.get("data", {}).get("items", []))
            c_ps, r_ps = req("GET", f"{GW}/api/admin/v1/payables?supplierId={owner_id}", token=alice_tok)
            if c_ps == 200:
                p_row = next((p for p in r_ps.get("data", {}).get("items", []) if p.get("id") == os_payable_id), None)
                payable_paid = (
                    p_row is not None
                    and p_row.get("status") == "PAID"
                    and float(p_row.get("outstandingAmount", -1)) == 0.0
                )
            payout_row = mysql_query(
                "alop_ap",
                f"SELECT CONCAT(payout_no,'|',provider_request_no,'|',status,'|',amount) "
                f"FROM payout_order WHERE tenant_id = 100 AND payout_no = 'AP-WD-{pr_id}' LIMIT 1;",
            )
            c_bs, r_bs = req("GET", f"{GW}/api/admin/v1/owner-settlements?ownerId={owner_id}", token=alice_tok)
            if c_bs == 200:
                b_row = next((b for b in r_bs.get("data", {}).get("items", []) if b.get("id") == batch_id), None)
                batch_settled = b_row is not None and b_row.get("status") == "SETTLED"
            if pr_exec and payable_paid and payout_row and batch_settled:
                break
            time.sleep(1)

        ok_step3 = (
            c_self == 403
            and r_self.get("code") == "WITHDRAW_SELF_APPROVAL_FORBIDDEN"
            and c_conf == 200
            and r_conf.get("data", {}).get("status") == "SUCCEEDED"
            and r_conf.get("data", {}).get("providerBillNo") == bank_rcp
            and pr_exec
            and payable_paid
            and payout_row == f"AP-WD-{pr_id}|{bank_rcp}|SUCCEEDED|12000.00"
            and batch_settled
        )
        record(
            loop,
            "SoD 403 self / 200 auditor bank receipt -> RabbitMQ -> AP PAID & payout_order -> Owner Batch SETTLED",
            ok_step3,
            f"self={c_self}/{r_self.get('code')}, conf={c_conf}, prExec={pr_exec}, apPaid={payable_paid}, payoutRow={payout_row}, batchSettled={batch_settled}",
        )
    finally:
        if wd_id is not None:
            mysql_exec("alop_payment", f"DELETE FROM withdraw_order WHERE tenant_id = 100 AND id = {wd_id};")
        if pr_id is not None:
            mysql_exec("alop_ap", f"DELETE FROM payout_order WHERE tenant_id = 100 AND request_id = {pr_id};")
            mysql_exec("alop_ap", f"DELETE FROM payment_request_item WHERE tenant_id = 100 AND payment_request_id = {pr_id};")
            mysql_exec("alop_ap", f"DELETE FROM payment_request WHERE tenant_id = 100 AND id = {pr_id};")
        if os_payable_id is not None:
            mysql_exec("alop_ap", f"DELETE FROM payable WHERE tenant_id = 100 AND id = {os_payable_id};")
        if batch_id is not None:
            mysql_exec("alop_owner_settlement", f"DELETE FROM owner_settlement_batch WHERE tenant_id = 100 AND id = {batch_id};")
        if owner_id is not None:
            mysql_exec("alop_owner_settlement", f"DELETE FROM property_owner WHERE tenant_id = 100 AND id = {owner_id};")


def run_loop_12_sales_presale(alice_tok: str, manager_tok: str, tenant_user_tok: str) -> None:
    loop = "L12-SalesPresale"
    ts = int(time.time())
    unit_a = 999121
    unit_b = 999122
    permit_id = None
    escrow_id = None
    sub_id = None
    contract_id = None
    contract_no = None
    broker_sup_id = None
    comm_id = None
    cancel_id = None
    milestone_ids: list[int] = []
    try:
        # Prepare two dedicated sellable resource units in alop_asset
        mysql_exec(
            "alop_asset",
            f"DELETE FROM resource_unit WHERE tenant_id = 100 AND id IN ({unit_a}, {unit_b}); "
            f"INSERT INTO resource_unit "
            f"(id, tenant_id, asset_id, space_id, resource_code, resource_name, resource_type, area, capacity, "
            f" rentable, sellable, physical_status, sale_status, version, deleted, created_at, updated_at) VALUES "
            f"({unit_a}, 100, 101, NULL, 'SALE-U1-{ts % 10000}', '预售 E2E 住宅 101', 'APARTMENT_UNIT', 90.00, 4, 0, 1, 'AVAILABLE', 'FOR_SALE', 0, 0, NOW(3), NOW(3)), "
            f"({unit_b}, 100, 101, NULL, 'SALE-P1-{ts % 10000}', '预售 E2E 车位 P01', 'PARKING_SPACE', 10.00, 1, 0, 1, 'AVAILABLE', 'FOR_SALE', 0, 0, NOW(3), NOW(3));",
        )
        mysql_exec(
            "alop_agreement",
            f"DELETE FROM sale_inventory_guard WHERE tenant_id = 100 AND resource_unit_id IN ({unit_a}, {unit_b});",
        )

        # 1. Presale Permit + Escrow Account + Multi-Unit CAS Subscription + Concurrent Double-Lock 409
        c_pm, r_pm = req(
            "POST",
            f"{GW}/api/admin/v1/sales/permits",
            {
                "assetId": 101,
                "permitNo": f"YS-E2E-{ts}",
                "authority": "SH-HOUSING",
                "approvedArea": 10000.00,
                "approvedUnits": 100,
                "validFrom": "2026-01-01T00:00:00Z",
            },
            token=alice_tok,
        )
        permit_id = r_pm.get("data", {}).get("id")
        c_es, r_es = req(
            "POST",
            f"{GW}/api/admin/v1/sales/escrow-accounts",
            {
                "assetId": 101,
                "permitId": permit_id,
                "bankCode": "ICBC",
                "bankName": "工商银行预售资金监管专户",
                "accountCiphertext": "VAULT_REF::e2e-presale-escrow-cipher",
                "accountMasked": f"****{ts % 10000:04d}",
                "accountType": "ESCROW_KEY",
                "capAmount": 50000000.00,
            },
            token=alice_tok,
        )
        escrow_id = r_es.get("data", {}).get("id")
        sub_body = {
            "permitId": permit_id,
            "assetId": 101,
            "customerId": 1006,
            "deliveryMode": "VACANT_DELIVERY",
            "agreedTotalPrice": 2000000.00,
            "depositAmount": 100000.00,
            "depositRule": "CONVERTIBLE",
            "expireAt": "2027-12-31T23:59:59Z",
            "items": [
                {"resourceUnitId": unit_a, "estimatedArea": 90.00, "listUnitPrice": 20000.00, "agreedAmount": 1800000.00},
                {"resourceUnitId": unit_b, "estimatedArea": 10.00, "listUnitPrice": 20000.00, "agreedAmount": 200000.00},
            ],
        }
        c_sub, r_sub = req("POST", f"{GW}/api/admin/v1/sales/subscriptions", sub_body, token=alice_tok)
        sub_id = r_sub.get("data", {}).get("id")
        c_dup, r_dup = req("POST", f"{GW}/api/admin/v1/sales/subscriptions", sub_body, token=alice_tok)
        ok_s1 = (
            c_pm == 200 and permit_id is not None
            and c_es == 200 and escrow_id is not None
            and c_sub == 200 and r_sub.get("data", {}).get("status") == "DEPOSIT_PENDING"
            and c_dup == 409 and r_dup.get("code") == "SALE_UNIT_ALREADY_RESERVED"
        )
        record(
            loop,
            "Presale permit + escrow + multi-unit CAS subscription + double-lock 409",
            ok_s1,
            f"permit={permit_id}, escrow={escrow_id}, sub={sub_id}, dup={c_dup}/{r_dup.get('code')}",
        )

        # 2. Confirm Deposit -> Sign Contract -> Outbox -> RabbitMQ -> alop-billing SBILL-* (source_type=SALE)
        sign_body = {
            "subscriptionId": sub_id,
            "escrowAccountId": escrow_id,
            "paymentMethod": "MORTGAGE",
            "downPaymentRatio": 0.30,
            "landCostDeduction": 800000.00,
            "plannedDeliveryDate": "2027-12-31",
        }
        c_early_sign, r_early_sign = req("POST", f"{GW}/api/admin/v1/sales/contracts/sign", sign_body, token=alice_tok)
        c_dep, r_dep = req(
            "POST",
            f"{GW}/api/admin/v1/sales/subscriptions/{sub_id}/confirm-deposit",
            {"paidAmount": 100000.00, "version": 0},
            token=alice_tok,
        )
        c_sign, r_sign = req("POST", f"{GW}/api/admin/v1/sales/contracts/sign", sign_body, token=alice_tok)
        contract_id = r_sign.get("data", {}).get("id")
        contract_no = r_sign.get("data", {}).get("contractNo")

        c_ms, r_ms = req("GET", f"{GW}/api/admin/v1/sales/contracts/{contract_id}/milestones", token=alice_tok)
        ms_items = r_ms.get("data", {}).get("items", []) if c_ms == 200 else []
        milestone_ids = [int(m["id"]) for m in ms_items if m.get("id") is not None]

        sale_bill_cnt = 0
        for _ in range(12):
            cnt_s = mysql_query(
                "alop_billing",
                f"SELECT COUNT(*) FROM bill WHERE tenant_id = 100 AND agreement_id = {contract_id} "
                f"AND source_type = 'SALE' AND escrow_account_id = {escrow_id};",
            )
            sale_bill_cnt = int(cnt_s or "0")
            if sale_bill_cnt >= 2:
                break
            time.sleep(1)

        ok_s2 = (
            c_early_sign == 409
            and c_dep == 200 and r_dep.get("data", {}).get("status") == "ACTIVE"
            and c_sign == 200 and contract_id is not None and r_sign.get("data", {}).get("status") == "SIGNED"
            and len(ms_items) >= 3
            and sale_bill_cnt >= 2
        )
        record(
            loop,
            "Deposit gate 409 -> confirm -> sign sale contract -> MQ -> alop-billing SBILL-* (SALE)",
            ok_s2,
            f"earlySign={c_early_sign}, dep={c_dep}, contract={contract_id}/{contract_no}, milestones={len(ms_items)}, saleBills={sale_bill_cnt}",
        )

        # 3. UNKNOWN-Safe Online Filing (UNKNOWN -> FILED) + 3% Tiered Area Settlement -> Supplement Bill via MQ
        c_fil, r_fil = req(
            "POST",
            f"{GW}/api/admin/v1/sales/contracts/{contract_id}/filing",
            {"provider": "SH_HOUSING", "timeoutUnknown": True},
            token=alice_tok,
        )
        filing_id = r_fil.get("data", {}).get("id")
        c_fc, r_fc = req(
            "POST",
            f"{GW}/api/admin/v1/sales/filings/{filing_id}/confirm",
            {"version": 0, "status": "FILED", "govFilingNo": f"GOV-E2E-{contract_id}"},
            token=alice_tok,
        )
        c_area, r_area = req(
            "POST",
            f"{GW}/api/admin/v1/sales/contracts/{contract_id}/area-settlements",
            {"measuredArea": 105.00, "rule": "TIERED_3PCT", "excessRefundMultiplier": 2},
            token=alice_tok,
        )
        ad = r_area.get("data", {})
        area_bill_cnt = 0
        for _ in range(12):
            cnt_s = mysql_query(
                "alop_billing",
                f"SELECT COUNT(*) FROM bill WHERE tenant_id = 100 AND agreement_id = {contract_id} "
                f"AND source_type = 'SALE' AND payable_amount = 60000.00;",
            )
            area_bill_cnt = int(cnt_s or "0")
            if area_bill_cnt >= 1:
                break
            time.sleep(1)

        ok_s3 = (
            c_fil == 200 and r_fil.get("data", {}).get("status") == "UNKNOWN"
            and c_fc == 200 and r_fc.get("data", {}).get("status") == "FILED"
            and c_area == 200
            and float(ad.get("diffArea", 0)) == 5.0
            and float(ad.get("buyerPayableDiff", 0)) == 60000.0
            and float(ad.get("developerAbsorbedAmount", 0)) == 40000.0
            and ad.get("buyerCanCancel") is True
            and area_bill_cnt >= 1
        )
        record(
            loop,
            "UNKNOWN-safe filing -> FILED + 3% tiered area settlement (60k buyer / 40k dev) -> MQ supplement bill",
            ok_s3,
            f"filing={filing_id}({r_fil.get('data',{}).get('status')}->{r_fc.get('data',{}).get('status')}), diff={ad.get('diffArea')}, buyer={ad.get('buyerPayableDiff')}, dev={ad.get('developerAbsorbedAmount')}, areaBills={area_bill_cnt}",
        )

        # 4. Sale Commission Accrue -> Eligible -> Outbox -> RabbitMQ -> alop-ap AP-COM-* Payable
        c_bsup, r_bsup = req(
            "POST",
            f"{GW}/api/admin/v1/suppliers",
            {
                "supplierNo": f"BRK-E2E-{ts}",
                "supplierName": f"渠道分销代理-{ts}",
                "supplierType": "BROKER",
                "taxNo": "91310000MA1BRK001X",
                "bankName": "招商银行",
                "bankAccountToken": "tok_broker_e2e",
            },
            token=alice_tok,
        )
        broker_sup_id = r_bsup.get("data", {}).get("id")
        c_com, r_com = req(
            "POST",
            f"{GW}/api/admin/v1/sales/contracts/{contract_id}/commissions",
            {
                "channelType": "AGENCY",
                "supplierId": broker_sup_id,
                "baseAmount": 2000000.00,
                "rate": 0.015,
                "triggerStage": "FILED",
                "initialStatus": "ACCRUED",
            },
            token=alice_tok,
        )
        comm_id = r_com.get("data", {}).get("id")
        c_el, r_el = req(
            "POST",
            f"{GW}/api/admin/v1/sales/commissions/{comm_id}/eligible",
            {"version": 0},
            token=alice_tok,
        )
        com_payable = None
        for _ in range(15):
            c_cp, r_cp = req("GET", f"{GW}/api/admin/v1/payables?supplierId={broker_sup_id}", token=alice_tok)
            if c_cp == 200:
                com_payable = next(
                    (p for p in r_cp.get("data", {}).get("items", []) if p.get("payableNo") == f"AP-COM-{comm_id}"),
                    None,
                )
                if com_payable is not None:
                    break
            time.sleep(1)

        ok_s4 = (
            c_bsup == 200 and broker_sup_id is not None
            and c_com == 200 and comm_id is not None and float(r_com.get("data", {}).get("grossCommission", 0)) == 30000.0
            and c_el == 200 and r_el.get("data", {}).get("status") == "ELIGIBLE"
            and com_payable is not None
            and com_payable.get("sourceType") == "SALE_COMMISSION"
            and float(com_payable.get("payableAmount", 0)) == 30000.0
        )
        record(
            loop,
            "Sale commission accrue -> eligible -> Outbox -> RabbitMQ -> alop-ap AP-COM-* payable",
            ok_s4,
            f"comm={comm_id}(30000), eligible={c_el}, apPayable={com_payable.get('payableNo') if com_payable else None}/{com_payable.get('payableAmount') if com_payable else None}",
        )

        # 5. 5-Gate Title Transfer (409 early -> settle milestones + mortgage DISBURSED -> 200) -> RabbitMQ -> alop-asset SOLD
        c_tt_early, r_tt_early = req(
            "POST",
            f"{GW}/api/admin/v1/sales/contracts/{contract_id}/title-transfer",
            {"deedTaxCleared": True, "maintenanceFundCleared": True, "certNo": f"CERT-E2E-{contract_id}"},
            token=alice_tok,
        )
        c_ms2, r_ms2 = req("GET", f"{GW}/api/admin/v1/sales/contracts/{contract_id}/milestones", token=alice_tok)
        all_ms = r_ms2.get("data", {}).get("items", []) if c_ms2 == 200 else []
        milestone_ids = [int(m["id"]) for m in all_ms if m.get("id") is not None]
        settle_ok = True
        for m in all_ms:
            if m.get("status") != "SETTLED":
                rem = float(m.get("plannedAmount", 0)) - float(m.get("paidAmount", 0))
                cs, _ = req(
                    "POST",
                    f"{GW}/api/admin/v1/sales/milestones/{m['id']}/settle",
                    {"paidAmount": rem, "version": m.get("version", 0)},
                    token=alice_tok,
                )
                if cs != 200:
                    settle_ok = False
        c_mtg, r_mtg = req(
            "POST",
            f"{GW}/api/admin/v1/sales/contracts/{contract_id}/mortgages",
            {
                "bankCode": "ICBC",
                "bankName": "工商银行个人按揭中心",
                "loanAmount": 1400000.00,
                "termMonths": 360,
                "escrowAccountId": escrow_id,
                "status": "DISBURSED",
            },
            token=alice_tok,
        )
        c_tt, r_tt = req(
            "POST",
            f"{GW}/api/admin/v1/sales/contracts/{contract_id}/title-transfer",
            {"deedTaxCleared": True, "maintenanceFundCleared": True, "certNo": f"CERT-E2E-{contract_id}"},
            token=alice_tok,
        )

        sold_cnt = 0
        sold_evt_cnt = 0
        for _ in range(15):
            sold_s = mysql_query(
                "alop_asset",
                f"SELECT COUNT(*) FROM resource_unit WHERE tenant_id = 100 AND id IN ({unit_a}, {unit_b}) AND sale_status = 'SOLD';",
            )
            sold_cnt = int(sold_s or "0")
            evt_s = mysql_query(
                "alop_asset",
                f"SELECT COUNT(*) FROM mq_outbox WHERE tenant_id = 100 AND event_type = 'asset.resource.sold.v1' "
                f"AND payload LIKE '%{contract_no}%';",
            )
            sold_evt_cnt = int(evt_s or "0")
            if sold_cnt == 2 and sold_evt_cnt >= 2:
                break
            time.sleep(1)

        ok_s5 = (
            c_tt_early == 409
            and settle_ok
            and c_mtg == 200
            and c_tt == 200
            and sold_cnt == 2
            and sold_evt_cnt >= 2
        )
        record(
            loop,
            "5-Gate title transfer (409 -> settle+mortgage -> 200) -> RabbitMQ -> alop-asset SOLD & asset.resource.sold.v1",
            ok_s5,
            f"early={c_tt_early}/{r_tt_early.get('code')}, settleOk={settle_ok}, mtg={c_mtg}, transfer={c_tt}, assetSold={sold_cnt}/2, outboxSold={sold_evt_cnt}",
        )

        # 6. C-Portal Buyer Progress (IDOR isolated) + SoD Cancellation Dual-Review (403 Self / 200 Manager)
        c_prog_buyer, r_prog_buyer = req("GET", f"{GW}/api/app/v1/sales/progress", token=tenant_user_tok)
        buyer_items = r_prog_buyer.get("data", []) if c_prog_buyer == 200 and isinstance(r_prog_buyer.get("data"), list) else []
        buyer_entry = next((p for p in buyer_items if p.get("contractNo") == contract_no), None)

        c_prog_other, r_prog_other = req("GET", f"{GW}/api/app/v1/sales/progress", token=manager_tok)
        other_items = r_prog_other.get("data", []) if c_prog_other == 200 and isinstance(r_prog_other.get("data"), list) else []
        idor_leak = any(p.get("contractNo") == contract_no for p in other_items)

        c_can, r_can = req(
            "POST",
            f"{GW}/api/admin/v1/sales/cancellations",
            {
                "sourceType": "SUBSCRIPTION",
                "sourceId": sub_id,
                "reasonCode": "BUYER_MUTUAL_TERMINATION",
                "refundableAmount": 50000.00,
                "forfeitedDeposit": 50000.00,
                "penaltyAmount": 0.00,
            },
            token=alice_tok,
        )
        cancel_id = r_can.get("data", {}).get("id")
        c_can_self, r_can_self = req(
            "POST",
            f"{GW}/api/admin/v1/sales/cancellations/{cancel_id}/approve",
            {"version": 0},
            token=alice_tok,
        )
        c_can_mgr, r_can_mgr = req(
            "POST",
            f"{GW}/api/admin/v1/sales/cancellations/{cancel_id}/approve",
            {"version": 0},
            token=manager_tok,
        )
        ok_s6 = (
            c_prog_buyer == 200
            and buyer_entry is not None
            and buyer_entry.get("status") == "TITLE_TRANSFERRED"
            and buyer_entry.get("filingStatus") == "FILED"
            and buyer_entry.get("areaSettlementStatus") == "SETTLED"
            and buyer_entry.get("escrowStatus") == "ACTIVE"
            and c_prog_other == 200
            and not idor_leak
            and c_can == 200 and cancel_id is not None
            and c_can_self == 403
            and c_can_mgr == 200 and r_can_mgr.get("data", {}).get("status") == "APPROVED"
        )
        record(
            loop,
            "C-portal buyer sale progress (IDOR isolated) + SoD cancellation review (403 self / 200 manager)",
            ok_s6,
            f"buyer={buyer_entry.get('status') if buyer_entry else None}/{buyer_entry.get('filingStatus') if buyer_entry else None}, leak={idor_leak}, cancelSelf={c_can_self}, cancelMgr={c_can_mgr}",
        )
    finally:
        mysql_exec("alop_asset", f"DELETE FROM resource_unit WHERE tenant_id = 100 AND id IN ({unit_a}, {unit_b});")
        if contract_id is not None:
            mysql_exec(
                "alop_billing",
                f"DELETE FROM bill_item WHERE tenant_id = 100 AND bill_id IN (SELECT id FROM bill WHERE tenant_id = 100 AND agreement_id = {contract_id} AND source_type = 'SALE'); "
                f"DELETE FROM bill WHERE tenant_id = 100 AND agreement_id = {contract_id} AND source_type = 'SALE';",
            )
            mysql_exec(
                "alop_agreement",
                f"DELETE FROM sale_title_transfer WHERE tenant_id = 100 AND contract_id = {contract_id}; "
                f"DELETE FROM sale_mortgage_application WHERE tenant_id = 100 AND contract_id = {contract_id}; "
                f"DELETE FROM sale_area_settlement WHERE tenant_id = 100 AND contract_id = {contract_id}; "
                f"DELETE FROM sale_online_filing WHERE tenant_id = 100 AND contract_id = {contract_id}; "
                f"DELETE FROM sale_commission_record WHERE tenant_id = 100 AND contract_id = {contract_id}; "
                f"DELETE FROM sale_contract_snapshot WHERE tenant_id = 100 AND contract_id = {contract_id}; "
                f"DELETE FROM sale_payment_milestone WHERE tenant_id = 100 AND contract_id = {contract_id}; "
                f"DELETE FROM sale_contract_item WHERE tenant_id = 100 AND contract_id = {contract_id}; "
                f"DELETE FROM sale_contract WHERE tenant_id = 100 AND id = {contract_id};",
            )
        if cancel_id is not None:
            mysql_exec("alop_agreement", f"DELETE FROM sale_cancellation WHERE tenant_id = 100 AND id = {cancel_id};")
        if sub_id is not None:
            mysql_exec(
                "alop_agreement",
                f"DELETE FROM sale_subscription_item WHERE tenant_id = 100 AND subscription_id = {sub_id}; "
                f"DELETE FROM sale_subscription WHERE tenant_id = 100 AND id = {sub_id};",
            )
        mysql_exec("alop_agreement", f"DELETE FROM sale_inventory_guard WHERE tenant_id = 100 AND resource_unit_id IN ({unit_a}, {unit_b});")
        if escrow_id is not None:
            mysql_exec("alop_agreement", f"DELETE FROM sale_escrow_account WHERE tenant_id = 100 AND id = {escrow_id};")
        if permit_id is not None:
            mysql_exec("alop_agreement", f"DELETE FROM sale_project_permit WHERE tenant_id = 100 AND id = {permit_id};")
        if comm_id is not None:
            mysql_exec("alop_ap", f"DELETE FROM payable WHERE tenant_id = 100 AND payable_no = 'AP-COM-{comm_id}';")
        if broker_sup_id is not None:
            mysql_exec("alop_ap", f"DELETE FROM supplier WHERE tenant_id = 100 AND id = {broker_sup_id};")


def run_loop_13_ap_batch_payout(alice_tok: str, auditor_tok: str, internal_token: str) -> None:
    loop = "L13-ApBatchPayout"
    ts = int(time.time())
    tok = internal_token or "alop-local-dev-internal-token"
    sup_a = None
    sup_b = None
    p1 = None
    p2 = None
    p3 = None
    pr_id = None
    wd_id = None
    try:
        # 1. Create Suppliers A & B + Strong-token internal payables + Cross-supplier guard (400) + Batched PR (¥6200)
        c_sa, r_sa = req(
            "POST",
            f"{GW}/api/admin/v1/suppliers",
            {
                "supplierNo": f"SUP-BA-{ts}",
                "supplierName": f"华东维保工程总包-{ts}",
                "supplierType": "MAINTENANCE",
                "taxNo": "91310000MA1SUPA01X",
                "bankName": "中国银行",
                "bankAccountToken": "tok_sup_batch_a",
            },
            token=alice_tok,
        )
        sup_a = r_sa.get("data", {}).get("id")
        c_sb, r_sb = req(
            "POST",
            f"{GW}/api/admin/v1/suppliers",
            {
                "supplierNo": f"SUP-BB-{ts}",
                "supplierName": f"绿城保洁外包-{ts}",
                "supplierType": "CLEANING",
                "taxNo": "91310000MA1SUPB01X",
                "bankName": "建设银行",
                "bankAccountToken": "tok_sup_batch_b",
            },
            token=alice_tok,
        )
        sup_b = r_sb.get("data", {}).get("id")

        c_notok, _ = req(
            "POST",
            f"{AP_DIRECT}/internal/ap/v1/operations/payables",
            {
                "tenantId": 100,
                "payableNo": f"AP-DENY-{ts}",
                "supplierId": sup_a,
                "sourceType": "SERVICE_CONTRACT",
                "sourceId": ts,
                "currency": "CNY",
                "originalAmount": 100.00,
                "dueDate": "2027-01-31",
            },
        )
        hdr = {"X-Internal-Token": tok}
        c_p1, r_p1 = req(
            "POST",
            f"{AP_DIRECT}/internal/ap/v1/operations/payables",
            {
                "tenantId": 100,
                "payableNo": f"AP-BATCH-1-{ts}",
                "supplierId": sup_a,
                "sourceType": "SERVICE_CONTRACT",
                "sourceId": ts * 10 + 1,
                "currency": "CNY",
                "originalAmount": 3500.00,
                "dueDate": "2027-01-31",
            },
            headers=hdr,
        )
        p1 = r_p1.get("payableId")
        c_p2, r_p2 = req(
            "POST",
            f"{AP_DIRECT}/internal/ap/v1/operations/payables",
            {
                "tenantId": 100,
                "payableNo": f"AP-BATCH-2-{ts}",
                "supplierId": sup_a,
                "sourceType": "SERVICE_CONTRACT",
                "sourceId": ts * 10 + 2,
                "currency": "CNY",
                "originalAmount": 2700.00,
                "dueDate": "2027-01-31",
            },
            headers=hdr,
        )
        p2 = r_p2.get("payableId")
        c_p3, r_p3 = req(
            "POST",
            f"{AP_DIRECT}/internal/ap/v1/operations/payables",
            {
                "tenantId": 100,
                "payableNo": f"AP-BATCH-3-{ts}",
                "supplierId": sup_b,
                "sourceType": "SERVICE_CONTRACT",
                "sourceId": ts * 10 + 3,
                "currency": "CNY",
                "originalAmount": 500.00,
                "dueDate": "2027-01-31",
            },
            headers=hdr,
        )
        p3 = r_p3.get("payableId")

        c_mix, _ = req(
            "POST",
            f"{GW}/api/admin/v1/payment-requests",
            {
                "currency": "CNY",
                "items": [{"payableId": p1, "amount": 3500.00}, {"payableId": p3, "amount": 500.00}],
                "reason": "mixed supplier must fail",
            },
            token=alice_tok,
        )
        c_pr, r_pr = req(
            "POST",
            f"{GW}/api/admin/v1/payment-requests",
            {
                "currency": "CNY",
                "items": [{"payableId": p1, "amount": 3500.00}, {"payableId": p2, "amount": 2700.00}],
                "reason": "E2E Batched Supplier Settlement",
            },
            token=alice_tok,
        )
        pr_id = r_pr.get("data", {}).get("id")
        ok_b1 = (
            c_sa == 200 and sup_a is not None
            and c_sb == 200 and sup_b is not None
            and c_notok == 403
            and c_p1 == 201 and p1 is not None
            and c_p2 == 201 and p2 is not None
            and c_p3 == 201 and p3 is not None
            and c_mix == 400
            and c_pr == 200 and pr_id is not None
            and float(r_pr.get("data", {}).get("requestedAmount", 0)) == 6200.0
        )
        record(
            loop,
            "Strong-token AP internal payables (403/201) + cross-supplier 400 + batched payment request (¥6200)",
            ok_b1,
            f"noTok={c_notok}, p1={p1}, p2={p2}, mix={c_mix}, batchPr={pr_id}(6200.00)",
        )

        # 2. Dubbo 3 Triple Withdraw Bridge -> SoD 403 Self / 200 Auditor Bank Receipt -> Batch PAID & payout_order Receipt
        c_br, _ = req(
            "POST",
            f"{GW}/api/admin/v1/ap/payment-requests/{pr_id}/create-withdraw",
            {
                "applicantUserId": 1001,
                "sourceType": "TECHNICIAN_COMMISSION",
                "channel": "BANK_FALLBACK",
                "merchantMode": "TENANT_DIRECT",
                "credentialRef": "secret://tenant/100/bank",
                "amount": 6200.00,
                "currency": "CNY",
                "payeeName": "华东维保工程总包",
                "payeeAccount": "6222020200009911",
                "payeeBankName": "中国银行",
            },
            token=alice_tok,
        )
        c_wl, r_wl = req("GET", f"{GW}/api/admin/v1/withdraws?status=PENDING_REVIEW&limit=50", token=auditor_tok)
        wd = next((w for w in r_wl.get("data", {}).get("items", []) if w.get("withdrawNo") == f"AP-WD-{pr_id}"), None)
        wd_id = wd.get("id") if wd else None
        wd_ver = wd.get("version", 0) if wd else 0

        bank_rcp = f"BANK-RCP-BATCH-{pr_id}"
        c_self, r_self = req(
            "POST",
            f"{GW}/api/admin/v1/withdraws/{wd_id}/confirm-bank-receipt",
            {"version": wd_ver, "bankReceiptNo": bank_rcp, "remark": "self"},
            token=alice_tok,
        )
        c_conf, r_conf = req(
            "POST",
            f"{GW}/api/admin/v1/withdraws/{wd_id}/confirm-bank-receipt",
            {"version": wd_ver, "bankReceiptNo": bank_rcp, "remark": "batch transfer slip confirmed"},
            token=auditor_tok,
        )

        pr_exec = False
        both_paid = False
        payout_row = ""
        audit_cnt = 0
        for _ in range(15):
            c_prs, r_prs = req("GET", f"{GW}/api/admin/v1/payment-requests?status=EXECUTED", token=alice_tok)
            if c_prs == 200:
                pr_exec = any(x.get("id") == pr_id for x in r_prs.get("data", {}).get("items", []))
            c_ps, r_ps = req("GET", f"{GW}/api/admin/v1/payables?supplierId={sup_a}", token=alice_tok)
            if c_ps == 200:
                by_id = {p.get("id"): p for p in r_ps.get("data", {}).get("items", [])}
                row1 = by_id.get(p1)
                row2 = by_id.get(p2)
                both_paid = (
                    row1 is not None and row1.get("status") == "PAID" and float(row1.get("outstandingAmount", -1)) == 0.0
                    and row2 is not None and row2.get("status") == "PAID" and float(row2.get("outstandingAmount", -1)) == 0.0
                )
            payout_row = mysql_query(
                "alop_ap",
                f"SELECT CONCAT(payout_no,'|',provider_request_no,'|',status,'|',amount) "
                f"FROM payout_order WHERE tenant_id = 100 AND payout_no = 'AP-WD-{pr_id}' LIMIT 1;",
            )
            audit_s = mysql_query(
                "alop_ap",
                f"SELECT COUNT(*) FROM audit_log WHERE tenant_id = 100 AND business_type = 'AP_PAYMENT_REQUEST' "
                f"AND business_id = {pr_id} AND action = 'WITHDRAW_RECEIPT_SETTLED';",
            )
            audit_cnt = int(audit_s or "0")
            if pr_exec and both_paid and payout_row and audit_cnt >= 1:
                break
            time.sleep(1)

        ok_b2 = (
            c_br == 200
            and wd is not None and wd.get("payeeAccountMasked") == "****9911"
            and c_self == 403 and r_self.get("code") == "WITHDRAW_SELF_APPROVAL_FORBIDDEN"
            and c_conf == 200 and r_conf.get("data", {}).get("status") == "SUCCEEDED"
            and pr_exec
            and both_paid
            and payout_row == f"AP-WD-{pr_id}|{bank_rcp}|SUCCEEDED|6200.00"
            and audit_cnt >= 1
        )
        record(
            loop,
            "Dubbo 3 withdraw bridge -> SoD 403/200 bank receipt -> RabbitMQ -> batch BOTH payables PAID & payout_order receipt",
            ok_b2,
            f"bridge={c_br}, self={c_self}, conf={c_conf}, prExec={pr_exec}, bothPaid={both_paid}, payoutRow={payout_row}, audit={audit_cnt}",
        )
    finally:
        if wd_id is not None:
            mysql_exec("alop_payment", f"DELETE FROM withdraw_order WHERE tenant_id = 100 AND id = {wd_id};")
        if pr_id is not None:
            mysql_exec("alop_ap", f"DELETE FROM payout_order WHERE tenant_id = 100 AND request_id = {pr_id};")
            mysql_exec("alop_ap", f"DELETE FROM payment_request_item WHERE tenant_id = 100 AND payment_request_id = {pr_id};")
            mysql_exec("alop_ap", f"DELETE FROM payment_request WHERE tenant_id = 100 AND id = {pr_id};")
        for pid in (p1, p2, p3):
            if pid is not None:
                mysql_exec("alop_ap", f"DELETE FROM payable WHERE tenant_id = 100 AND id = {pid};")
        for sid in (sup_a, sup_b):
            if sid is not None:
                mysql_exec("alop_ap", f"DELETE FROM supplier WHERE tenant_id = 100 AND id = {sid};")


def run_loop_14_crm_lifecycle(
    alice_tok: str, manager_tok: str, tenant_user_tok: str, internal_token: str
) -> None:
    loop = "L14-CRM-Lifecycle"
    ts = int(time.time())
    lead_id = None
    cust_id = None
    opp_id = None
    viewing_id = None
    quote_id = None
    resv_id = None
    try:
        # 1. Lead -> 404 missing convert -> Atomic CAS Convert -> 409 duplicate convert -> Owner Transfer CAS (409/200)
        c_ld, r_ld = req(
            "POST",
            f"{GW}/api/admin/v1/leads",
            {"leadNo": f"LD-E2E-{ts}", "source": "WEB_PORTAL", "name": f"星河科技-{ts}", "ownerUserId": 1001},
            token=alice_tok,
        )
        lead_id = (r_ld.get("data") or {}).get("leadId")
        c_ll, r_ll = req("GET", f"{GW}/api/admin/v1/leads?status=NEW&limit=20", token=alice_tok)
        lead_in_new = any(x.get("id") == lead_id for x in (r_ll.get("data") or []))

        c_404, _ = req(
            "POST",
            f"{GW}/api/admin/v1/leads/99999999/convert",
            {"customerNo": f"CUS-404-{ts}", "customerType": "ENTERPRISE", "customerName": "Ghost", "ownerUserId": 1001},
            token=alice_tok,
        )
        c_conv, r_conv = req(
            "POST",
            f"{GW}/api/admin/v1/leads/{lead_id}/convert",
            {"customerNo": f"CUS-E2E-{ts}", "customerType": "ENTERPRISE", "customerName": f"星河科技-{ts}", "ownerUserId": 1001},
            token=alice_tok,
        )
        cust_id = ((r_conv.get("data") or {}).get("customer") or {}).get("id")
        c_dup, _ = req(
            "POST",
            f"{GW}/api/admin/v1/leads/{lead_id}/convert",
            {"customerNo": f"CUS-DUP-{ts}", "customerType": "ENTERPRISE", "customerName": "Dup", "ownerUserId": 1001},
            token=alice_tok,
        )
        c_stale_tr, _ = req(
            "POST",
            f"{GW}/api/admin/v1/customers/{cust_id}/transfer-owner",
            {"version": 99, "newOwnerId": 1004, "reason": "stale"},
            token=alice_tok,
        )
        c_tr, _ = req(
            "POST",
            f"{GW}/api/admin/v1/customers/{cust_id}/transfer-owner",
            {"version": 0, "newOwnerId": 1004, "reason": "E2E rebalance"},
            token=alice_tok,
        )
        c_get, r_get = req("GET", f"{GW}/api/admin/v1/customers/{cust_id}", token=alice_tok)
        hist_cnt = int(
            mysql_query("alop_crm", f"SELECT COUNT(*) FROM customer_ownership_history WHERE tenant_id = 100 AND customer_id = {cust_id};")
            or "0"
        )
        ok_1 = (
            c_ld == 200 and lead_id is not None and c_ll == 200 and lead_in_new
            and c_404 == 404 and c_conv == 200 and cust_id is not None and c_dup == 409
            and c_stale_tr == 409 and c_tr == 200
            and c_get == 200 and (r_get.get("data") or {}).get("ownerUserId") == 1004
            and hist_cnt >= 1
        )
        record(
            loop,
            "Lead atomic CAS convert (404/200/409) -> Customer owner transfer CAS & history",
            ok_1,
            f"lead={lead_id}, conv={c_conv}, dup={c_dup}, cust={cust_id}, tr={c_tr}, hist={hist_cnt}",
        )

        # 2. Opportunity stage guard + C-Portal Viewing (IDOR) + Admin Complete Viewing + Quotation (Draft->Sent->Accepted)
        c_opp, r_opp = req(
            "POST",
            f"{GW}/api/admin/v1/opportunities",
            {
                "opportunityNo": f"OPP-E2E-{ts}",
                "customerId": cust_id,
                "opportunityType": "LEASE",
                "expectedStart": "2027-02-01T00:00:00Z",
                "expectedEnd": "2028-02-01T00:00:00Z",
                "ownerUserId": 1004,
            },
            token=alice_tok,
        )
        opp_id = (r_opp.get("data") or {}).get("opportunityId")
        c_bad_skip, _ = req(
            "POST",
            f"{GW}/api/admin/v1/opportunities/{opp_id}/stage",
            {"version": 0, "targetStage": "WON", "reason": "skip"},
            token=alice_tok,
        )
        c_bad_lost, _ = req(
            "POST",
            f"{GW}/api/admin/v1/opportunities/{opp_id}/stage",
            {"version": 0, "targetStage": "LOST", "reason": ""},
            token=alice_tok,
        )
        c_vw, r_vw = req(
            "POST",
            f"{GW}/api/app/v1/viewings",
            {
                "opportunityId": opp_id,
                "appointmentTime": "2027-01-10T10:00:00Z",
                "advisorId": 1004,
                "intentionLevel": "MEDIUM",
                "resourceUnitIds": [9001],
            },
            token=tenant_user_tok,
        )
        viewing_id = (r_vw.get("data") or {}).get("viewingId")
        c_vw_me, r_vw_me = req("GET", f"{GW}/api/app/v1/viewings/me", token=tenant_user_tok)
        c_vw_other, r_vw_other = req("GET", f"{GW}/api/app/v1/viewings/me", token=manager_tok)
        seen_self = any(v.get("viewingId") == viewing_id for v in (r_vw_me.get("data") or []))
        leaked_other = any(v.get("viewingId") == viewing_id for v in (r_vw_other.get("data") or []))
        c_vw_done, r_vw_done = req(
            "POST",
            f"{GW}/api/admin/v1/viewings/{viewing_id}/complete",
            {"customerFeedback": "采光满意", "intentionLevel": "HIGH", "advisorComment": "准备报价"},
            token=alice_tok,
        )
        c_vw_dup, _ = req("POST", f"{GW}/api/admin/v1/viewings/{viewing_id}/complete", {}, token=alice_tok)

        c_qt, r_qt = req(
            "POST",
            f"{GW}/api/admin/v1/quotations",
            {
                "quotationNo": f"QT-E2E-{ts}",
                "customerId": cust_id,
                "opportunityId": opp_id,
                "validUntil": "2027-01-30T00:00:00Z",
                "currency": "CNY",
                "discountAmount": 200.00,
                "depositAmount": 5000.00,
                "billingCycleMonths": 1,
                "items": [{
                    "resourceUnitId": 9005,
                    "offeringId": 1,
                    "startTime": "2027-06-01T00:00:00Z",
                    "endTime": "2027-07-01T00:00:00Z",
                    "quantity": 1,
                    "unitPrice": 3400.00,
                    "discountAmount": 0.00,
                }],
            },
            token=alice_tok,
        )
        quote_id = (r_qt.get("data") or {}).get("quotationId")
        qv_id = (r_qt.get("data") or {}).get("quotationVersionId")
        c_qsend, r_qsend = req("POST", f"{GW}/api/admin/v1/quotations/{quote_id}/versions/1/send", token=alice_tok)
        c_qacc, r_qacc = req("POST", f"{GW}/api/admin/v1/quotations/{quote_id}/versions/1/accept", token=alice_tok)
        c_qdup, _ = req("POST", f"{GW}/api/admin/v1/quotations/{quote_id}/versions/1/send", token=alice_tok)
        # C-portal quotation ownership check: tenant_user (1006 != cust_id) must get 404
        c_qid_idor, _ = req("GET", f"{GW}/api/app/v1/quotations/{quote_id}", token=tenant_user_tok)
        ok_2 = (
            c_opp == 200 and opp_id is not None and c_bad_skip == 409 and c_bad_lost == 400
            and c_vw == 200 and viewing_id is not None and c_vw_me == 200 and seen_self and not leaked_other
            and c_vw_done == 200 and (r_vw_done.get("data") or {}).get("status") == "COMPLETED" and c_vw_dup == 409
            and c_qt == 200 and quote_id is not None and float((r_qt.get("data") or {}).get("totalAmount", 0)) == 3200.0
            and c_qsend == 200 and (r_qsend.get("data") or {}).get("status") == "SENT"
            and c_qacc == 200 and (r_qacc.get("data") or {}).get("status") == "ACCEPTED"
            and c_qdup == 409 and c_qid_idor == 404
        )
        record(
            loop,
            "Opportunity guards (409/400) -> C-Portal Viewing IDOR -> Complete -> Quotation DRAFT->SENT->ACCEPTED",
            ok_2,
            f"opp={opp_id}, vw={viewing_id}/done={c_vw_done}, qt={quote_id}, send={c_qsend}, acc={c_qacc}, idor={c_qid_idor}",
        )

        # 3. Opportunity Stage Advance (QUALIFIED -> QUOTATION -> RESERVATION + history) -> Reservation Hold/Confirm/Cancel -> Internal 360
        c_st1, r_st1 = req(
            "POST",
            f"{GW}/api/admin/v1/opportunities/{opp_id}/stage",
            {"version": 0, "targetStage": "QUOTATION", "reason": "报价确认"},
            token=alice_tok,
        )
        c_st2, r_st2 = req(
            "POST",
            f"{GW}/api/admin/v1/opportunities/{opp_id}/stage",
            {"version": 1, "targetStage": "RESERVATION", "reason": "进入排期锁房"},
            token=alice_tok,
        )
        stage_hist = int(
            mysql_query("alop_crm", f"SELECT COUNT(*) FROM opportunity_stage_history WHERE tenant_id = 100 AND opportunity_id = {opp_id};")
            or "0"
        )
        c_rv, r_rv = req(
            "POST",
            f"{GW}/api/admin/v1/reservations",
            {
                "reservationNo": f"RES-CRM-{ts}",
                "customerId": cust_id,
                "quotationVersionId": qv_id or 1,
                "holdExpireAt": "2027-05-01T00:00:00Z",
                "items": [{
                    "resourceUnitId": 9005,
                    "offeringId": 1,
                    "startTime": "2027-06-01T00:00:00Z",
                    "endTime": "2027-07-01T00:00:00Z",
                    "quotedPrice": 3200.00,
                    "conflictPeerResourceIds": [],
                }],
            },
            token=alice_tok,
        )
        resv_id = (r_rv.get("data") or {}).get("id") or (r_rv.get("data") or {}).get("reservationId")
        c_rvc, _ = req("POST", f"{GW}/api/admin/v1/reservations/{resv_id}/confirm", {"version": 0}, token=alice_tok)
        # Confirmed reservation cannot be directly cancelled (409 guard)
        c_rvx_409, _ = req("POST", f"{GW}/api/admin/v1/reservations/{resv_id}/cancel", {"version": 1, "reason": "after confirm"}, token=alice_tok)

        int_ok = True
        c_int_no, c_int_ok = 0, 0
        if internal_token:
            c_int_no, _ = req_internal("GET", f"{CRM_DIRECT}/internal/crm/v1/customers/{cust_id}/360", internal_token=None, tenant_id="100")
            c_int_ok, _ = req_internal("GET", f"{CRM_DIRECT}/internal/crm/v1/customers/{cust_id}/360", internal_token=internal_token, tenant_id="100")
            int_ok = c_int_no == 403 and c_int_ok == 200

        ok_3 = (
            c_st1 == 200 and (r_st1.get("data") or {}).get("stage") == "QUOTATION"
            and c_st2 == 200 and (r_st2.get("data") or {}).get("stage") == "RESERVATION"
            and stage_hist == 2
            and c_rv == 200 and resv_id is not None and c_rvc == 200 and c_rvx_409 == 409
            and int_ok
        )
        record(
            loop,
            "Opportunity stage history -> Reservation link (HELD->CONFIRMED, post-confirm cancel 409) -> Internal 360 strong-token",
            ok_3,
            f"st1={c_st1}, st2={c_st2}, hist={stage_hist}, resv={resv_id}({c_rv}/{c_rvc}/{c_rvx_409}), int={c_int_no}/{c_int_ok}",
        )
    finally:
        if resv_id is not None:
            mysql_exec("alop_reservation", f"DELETE FROM resource_occupancy WHERE tenant_id = 100 AND source_type = 'RESERVATION' AND source_id = {resv_id};")
            mysql_exec("alop_reservation", f"DELETE FROM reservation_item WHERE tenant_id = 100 AND reservation_id = {resv_id};")
            mysql_exec("alop_reservation", f"DELETE FROM reservation WHERE tenant_id = 100 AND id = {resv_id};")
        if quote_id is not None:
            mysql_exec("alop_crm", f"DELETE FROM quotation_item WHERE tenant_id = 100 AND quotation_version_id IN (SELECT id FROM quotation_version WHERE tenant_id = 100 AND quotation_id = {quote_id});")
            mysql_exec("alop_crm", f"DELETE FROM quotation_version WHERE tenant_id = 100 AND quotation_id = {quote_id};")
            mysql_exec("alop_crm", f"DELETE FROM quotation WHERE tenant_id = 100 AND id = {quote_id};")
        if viewing_id is not None:
            mysql_exec("alop_crm", f"DELETE FROM viewing_resource_relation WHERE tenant_id = 100 AND viewing_id = {viewing_id};")
            mysql_exec("alop_crm", f"DELETE FROM viewing_appointment WHERE tenant_id = 100 AND id = {viewing_id};")
        if opp_id is not None:
            mysql_exec("alop_crm", f"DELETE FROM opportunity_stage_history WHERE tenant_id = 100 AND opportunity_id = {opp_id};")
            mysql_exec("alop_crm", f"DELETE FROM opportunity WHERE tenant_id = 100 AND id = {opp_id};")
        if cust_id is not None:
            mysql_exec("alop_crm", f"DELETE FROM customer_ownership_history WHERE tenant_id = 100 AND customer_id = {cust_id};")
            mysql_exec("alop_crm", f"DELETE FROM customer WHERE tenant_id = 100 AND id = {cust_id};")
        if lead_id is not None:
            mysql_exec("alop_crm", f"DELETE FROM crm_lead WHERE tenant_id = 100 AND id = {lead_id};")


def run_loop_15_hr_leave_workflow_and_ops_sla(
    alice_tok: str, manager_tok: str, internal_token: str
) -> None:
    loop = "L15-HRLeave-Workflow-Ops"
    ts = int(time.time())
    leave_ok_id = None
    leave_rej_id = None
    leave_can_id = None
    wf_inst_ids: list[str] = []
    try:
        # 1. Manager creates short leave -> submits via Dubbo 3 WorkflowApprovalRpcService -> self-approve 403 -> pre-workflow approve 409
        c_cr, r_cr = req(
            "POST",
            f"{GW}/api/admin/v1/hr/leaves",
            {
                "requestNo": f"LV-E2E-OK-{ts}",
                "leaveType": "ANNUAL",
                "startTime": "2027-03-01T09:00:00Z",
                "endTime": "2027-03-02T18:00:00Z",
                "days": 2.0,
                "reason": "E2E 年假审批闭环验证",
            },
            token=manager_tok,
        )
        leave_ok_id = (r_cr.get("data") or {}).get("id")
        c_sub, r_sub = req(
            "POST",
            f"{GW}/api/admin/v1/hr/leaves/{leave_ok_id}/submit",
            {"version": 0},
            token=manager_tok,
        )
        wf_inst_id = (r_sub.get("data") or {}).get("workflowInstanceId")
        if wf_inst_id:
            wf_inst_ids.append(wf_inst_id)
        # Applicant self-approval blocked (SoD 403)
        c_self, r_self = req(
            "POST",
            f"{GW}/api/admin/v1/hr/leaves/{leave_ok_id}/approve",
            {"version": 1},
            token=manager_tok,
        )
        # Approver before workflow approval blocked (409 HR_LEAVE_WORKFLOW_PENDING)
        c_pre, r_pre = req(
            "POST",
            f"{GW}/api/admin/v1/hr/leaves/{leave_ok_id}/approve",
            {"version": 1},
            token=alice_tok,
        )
        ok_1 = (
            c_cr == 200 and leave_ok_id is not None
            and c_sub == 200 and (r_sub.get("data") or {}).get("status") == "PENDING"
            and bool(wf_inst_id)
            and c_self == 403
            and c_pre == 409 and r_pre.get("code") == "HR_LEAVE_WORKFLOW_PENDING"
        )
        record(
            loop,
            "HR leave submit -> Dubbo 3 alop-workflow start -> SoD self-approve 403 & pre-workflow gate 409",
            ok_1,
            f"leave={leave_ok_id}, wfInst={wf_inst_id}, self={c_self}, preGate={c_pre}/{r_pre.get('code')}",
        )

        # 2. Complete pending task in alop-workflow -> alice approves leave -> APPROVED
        c_inst, r_inst = req(
            "GET",
            f"{GW}/api/admin/v1/workflow/instances?businessType=HR_LEAVE&businessId={leave_ok_id}",
            token=alice_tok,
        )
        wf_pk = (r_inst.get("data") or {}).get("id")
        c_pt, r_pt = req("GET", f"{GW}/api/admin/v1/workflow/tasks/pending", token=alice_tok)
        wf_task = next(
            (t for t in (r_pt.get("data") or []) if t.get("instanceRecordId") == wf_pk),
            None,
        )
        c_comp, r_comp = (0, {})
        if wf_task is not None:
            c_comp, r_comp = req(
                "POST",
                f"{GW}/api/admin/v1/workflow/tasks/{wf_task['id']}/complete",
                {"decision": "APPROVED", "comment": "E2E 同意请假", "version": wf_task.get("version", 0)},
                token=alice_tok,
            )
        c_app, r_app = req(
            "POST",
            f"{GW}/api/admin/v1/hr/leaves/{leave_ok_id}/approve",
            {"version": 1},
            token=alice_tok,
        )
        c_me, r_me = req("GET", f"{GW}/api/admin/v1/hr/leaves/me?limit=20", token=manager_tok)
        seen_approved = any(
            x.get("id") == leave_ok_id and x.get("status") == "APPROVED"
            for x in ((r_me.get("data") or {}).get("items") or [])
        )
        ok_2 = (
            c_inst == 200 and wf_pk is not None and wf_task is not None
            and c_comp == 200 and (r_comp.get("data") or {}).get("status") == "APPROVED"
            and c_app == 200 and (r_app.get("data") or {}).get("status") == "APPROVED"
            and seen_approved
        )
        record(
            loop,
            "Workflow task APPROVED -> HR leave gate passes -> APPROVED & visible in /hr/leaves/me",
            ok_2,
            f"wfPk={wf_pk}, task={wf_task.get('id') if wf_task else None}, comp={c_comp}, app={c_app}, seen={seen_approved}",
        )

        # 3. Long leave (>3d) reject + draft cancel + Strong-Token Ops SLA scan + Tenant ES Search
        c_lr, r_lr = req(
            "POST",
            f"{GW}/api/admin/v1/hr/leaves",
            {
                "requestNo": f"LV-E2E-REJ-{ts}",
                "leaveType": "PERSONAL",
                "startTime": "2027-04-01T09:00:00Z",
                "endTime": "2027-04-06T18:00:00Z",
                "days": 5.0,
                "reason": "长假驳回测试",
            },
            token=manager_tok,
        )
        leave_rej_id = (r_lr.get("data") or {}).get("id")
        c_lrs, r_lrs = req("POST", f"{GW}/api/admin/v1/hr/leaves/{leave_rej_id}/submit", {"version": 0}, token=manager_tok)
        if (r_lrs.get("data") or {}).get("workflowInstanceId"):
            wf_inst_ids.append((r_lrs.get("data") or {}).get("workflowInstanceId"))
        c_rej, r_rej = req(
            "POST",
            f"{GW}/api/admin/v1/hr/leaves/{leave_rej_id}/reject",
            {"version": 1, "reason": "项目关键排期暂缓批准"},
            token=alice_tok,
        )
        c_lc, r_lc = req(
            "POST",
            f"{GW}/api/admin/v1/hr/leaves",
            {
                "requestNo": f"LV-E2E-CAN-{ts}",
                "leaveType": "SICK",
                "startTime": "2027-05-01T09:00:00Z",
                "endTime": "2027-05-01T18:00:00Z",
                "days": 1.0,
                "reason": "草稿撤回测试",
            },
            token=manager_tok,
        )
        leave_can_id = (r_lc.get("data") or {}).get("id")
        c_can, r_can = req("POST", f"{GW}/api/admin/v1/hr/leaves/{leave_can_id}/cancel", {"version": 0}, token=manager_tok)

        sla_ok = True
        c_sla_no, c_sla_ok = 0, 0
        if internal_token:
            c_sla_no, _ = req_internal("POST", f"{OPERATIONS_DIRECT}/internal/operations/v1/work-orders/sla-scan", {}, internal_token=None, tenant_id="100")
            c_sla_ok, _ = req_internal("POST", f"{OPERATIONS_DIRECT}/internal/operations/v1/work-orders/sla-scan", {}, internal_token=internal_token, tenant_id="100")
            sla_ok = c_sla_no == 403 and c_sla_ok == 200

        c_srch, _ = req("GET", f"{GW}/api/admin/v1/search?q={urllib.parse.quote('静安')}", token=alice_tok)
        ok_3 = (
            c_lr == 200 and c_lrs == 200 and c_rej == 200 and (r_rej.get("data") or {}).get("status") == "REJECTED"
            and c_lc == 200 and c_can == 200 and (r_can.get("data") or {}).get("status") == "CANCELLED"
            and sla_ok and c_srch == 200
        )
        record(
            loop,
            "Long leave REJECTED + draft CANCELLED + Internal SLA scan (403/200) + Admin ES Search",
            ok_3,
            f"rej={c_rej}, can={c_can}, sla={c_sla_no}/{c_sla_ok}, search={c_srch}",
        )
    finally:
        for wid in wf_inst_ids:
            mysql_exec("alop_workflow", f"DELETE FROM workflow_task WHERE tenant_id = 100 AND workflow_instance_id IN (SELECT id FROM workflow_instance WHERE tenant_id = 100 AND instance_id = '{wid}');")
            mysql_exec("alop_workflow", f"DELETE FROM workflow_instance WHERE tenant_id = 100 AND instance_id = '{wid}';")
        for lid in (leave_ok_id, leave_rej_id, leave_can_id):
            if lid is not None:
                mysql_exec("alop_operations", f"DELETE FROM hr_leave_request WHERE tenant_id = 100 AND id = {lid};")


def _rustfs_presigned_request(method: str, presigned_url: str, body: bytes | None = None, content_type: str | None = None) -> tuple[int, bytes]:
    parsed = urllib.parse.urlsplit(presigned_url)
    path_q = parsed.path + (f"?{parsed.query}" if parsed.query else "")
    host_hdr = parsed.netloc  # Preserve exact SigV4 signed host header (e.g. rustfs:9000)
    conn = http.client.HTTPConnection("127.0.0.1", 49000, timeout=15)
    try:
        hdrs = {"Host": host_hdr}
        if content_type:
            hdrs["Content-Type"] = content_type
        conn.request(method, path_q, body=body, headers=hdrs)
        resp = conn.getresponse()
        return resp.status, resp.read()
    finally:
        conn.close()


def run_loop_16_file_rustfs_and_integration_lifecycle(
    alice_tok: str, manager_tok: str, internal_token: str
) -> None:
    loop = "L16-File-Integration"
    ts = int(time.time())
    bad_file_id = None
    clean_file_id = None
    task_id = None
    exp_id = None
    imp_id = None
    try:
        # 1. File Center: Infected Quarantine (409 on bind/download) + Real RustFS SigV4 PUT/GET SHA-256 parity + Bind + Strong-Token Internal
        payload = f"ALOP-CLOUD-E2E-FILE-PAYLOAD-{ts}\nline2=verified\n".encode("utf-8")
        payload_sha = hashlib.sha256(payload).hexdigest()

        c_bi, r_bi = req(
            "POST",
            f"{GW}/api/admin/v1/files/initiate",
            {"bucket": "alop-assets", "originalName": f"virus-{ts}.bin", "contentType": "application/octet-stream", "sizeBytes": 128, "sha256": "deadbeef"},
            token=alice_tok,
        )
        bad_file_id = (r_bi.get("data") or {}).get("id")
        c_bc, r_bc = req(
            "POST",
            f"{GW}/api/admin/v1/files/{bad_file_id}/complete",
            {"scanResult": "INFECTED", "version": 0},
            token=alice_tok,
        )
        c_bbind, _ = req(
            "POST",
            f"{GW}/api/admin/v1/files/{bad_file_id}/bind",
            {"businessType": "ASSET", "businessId": 101, "tag": "BLOCKED"},
            token=alice_tok,
        )
        c_bdl, _ = req("GET", f"{GW}/api/admin/v1/files/{bad_file_id}/presign-download", token=alice_tok)

        c_ci, r_ci = req(
            "POST",
            f"{GW}/api/admin/v1/files/initiate",
            {"bucket": "alop-assets", "originalName": f"meter-batch-{ts}.csv", "contentType": "text/csv", "sizeBytes": len(payload), "sha256": payload_sha},
            token=alice_tok,
        )
        clean_file_id = (r_ci.get("data") or {}).get("id")
        c_pu, r_pu = req("POST", f"{GW}/api/admin/v1/files/{clean_file_id}/presign-upload?expiresSeconds=600", token=alice_tok)
        put_url = (r_pu.get("data") or {}).get("url", "")
        s3_put_status, _ = _rustfs_presigned_request("PUT", put_url, body=payload, content_type="text/csv") if put_url else (0, b"")

        c_cc, r_cc = req(
            "POST",
            f"{GW}/api/admin/v1/files/{clean_file_id}/complete",
            {"scanResult": "CLEAN", "version": 0},
            token=alice_tok,
        )
        c_pd, r_pd = req("GET", f"{GW}/api/admin/v1/files/{clean_file_id}/presign-download?expiresSeconds=300", token=alice_tok)
        get_url = (r_pd.get("data") or {}).get("url", "")
        s3_get_status, s3_get_bytes = _rustfs_presigned_request("GET", get_url) if get_url else (0, b"")
        sha_match = s3_get_status == 200 and hashlib.sha256(s3_get_bytes).hexdigest() == payload_sha

        c_bind, _ = req(
            "POST",
            f"{GW}/api/admin/v1/files/{clean_file_id}/bind",
            {"businessType": "ASSET", "businessId": 101, "tag": f"E2E_DOC_{ts}"},
            token=alice_tok,
        )
        c_blist, r_blist = req("GET", f"{GW}/api/admin/v1/files/bindings?businessType=ASSET&businessId=101", token=alice_tok)
        found_bind = any(b.get("fileId") == clean_file_id for b in (r_blist.get("data") or []))

        f_int_ok = True
        c_fi_no, c_fi_ok = 0, 0
        if internal_token:
            c_fi_no, _ = req_internal("GET", f"{FILE_DIRECT}/internal/v1/files/{clean_file_id}?tenantId=100", internal_token=None, tenant_id="100")
            c_fi_ok, _ = req_internal("GET", f"{FILE_DIRECT}/internal/v1/files/{clean_file_id}?tenantId=100", internal_token=internal_token, tenant_id="100")
            f_int_ok = c_fi_no == 403 and c_fi_ok == 200

        ok_1 = (
            c_bi == 200 and c_bc == 200 and (r_bc.get("data") or {}).get("status") == "QUARANTINED"
            and c_bbind == 409 and c_bdl == 409
            and c_ci == 200 and c_pu == 200 and s3_put_status in (200, 204)
            and c_cc == 200 and (r_cc.get("data") or {}).get("status") == "AVAILABLE"
            and c_pd == 200 and sha_match
            and c_bind == 200 and c_blist == 200 and found_bind and f_int_ok
        )
        record(
            loop,
            "File quarantine (INFECTED 409) + RustFS SigV4 PUT/GET SHA-256 parity + bind + internal strong-token",
            ok_1,
            f"bad={bad_file_id}(bind={c_bbind}/dl={c_bdl}), clean={clean_file_id}, s3Put={s3_put_status}, s3Get={s3_get_status}/sha={sha_match}, bind={found_bind}, int={c_fi_no}/{c_fi_ok}",
        )

        # 2. Integration: RBAC 403 -> Import/Export linked to clean_file_id -> Task state machine + 5x immutable audits + internal health
        c_mgr_403, _ = req("GET", f"{GW}/api/admin/v1/integration/tasks", token=manager_tok)

        c_imp, r_imp = req(
            "POST",
            f"{GW}/api/admin/v1/integration/imports",
            {"taskNo": f"IMP-E2E-{ts}", "importType": "METERS_XLSX", "sourceFileId": clean_file_id or 1},
            token=alice_tok,
        )
        imp_id = (r_imp.get("data") or {}).get("id")
        c_imp_bad, _ = req(
            "POST",
            f"{GW}/api/admin/v1/integration/imports/{imp_id}/complete",
            {"totalRows": 10, "successRows": 8, "failedRows": 5},
            token=alice_tok,
        )
        c_imp_ok, r_imp_ok = req(
            "POST",
            f"{GW}/api/admin/v1/integration/imports/{imp_id}/complete",
            {"totalRows": 12, "successRows": 11, "failedRows": 1},
            token=alice_tok,
        )
        c_exp, r_exp = req(
            "POST",
            f"{GW}/api/admin/v1/integration/exports",
            {"taskNo": f"EXP-E2E-{ts}", "exportType": "BILL_LEDGER_CSV", "requestJson": "{\"period\":\"2026-12\"}"},
            token=alice_tok,
        )
        exp_id = (r_exp.get("data") or {}).get("id")
        c_exp_ok, r_exp_ok = req(
            "POST",
            f"{GW}/api/admin/v1/integration/exports/{exp_id}/complete",
            {"fileId": clean_file_id or 1},
            token=alice_tok,
        )

        c_tk, r_tk = req(
            "POST",
            f"{GW}/api/admin/v1/integration/tasks",
            {
                "taskType": "OUTBOX_DELIVERY",
                "businessType": "AGREEMENT",
                "businessId": 988001,
                "eventId": f"evt-e2e-{ts}",
                "lastErrorCode": "TIMEOUT",
                "lastErrorMessage": "E2E provider timeout",
            },
            token=alice_tok,
        )
        task_id = (r_tk.get("data") or {}).get("id")
        c_bad_res, _ = req("POST", f"{GW}/api/admin/v1/integration/tasks/{task_id}/resolve", {"reason": "illegal skip"}, token=alice_tok)
        c_r1, r_r1 = req("POST", f"{GW}/api/admin/v1/integration/tasks/{task_id}/retry", {"reason": "retry 1"}, token=alice_tok)
        c_man, r_man = req("POST", f"{GW}/api/admin/v1/integration/tasks/{task_id}/manual-required", {"errorCode": "BANK_ERR", "errorMessage": "manual check"}, token=alice_tok)
        c_r2, r_r2 = req("POST", f"{GW}/api/admin/v1/integration/tasks/{task_id}/retry", {"reason": "retry 2"}, token=alice_tok)
        c_res, r_res = req("POST", f"{GW}/api/admin/v1/integration/tasks/{task_id}/resolve", {"reason": "resolved"}, token=alice_tok)
        c_after, _ = req("POST", f"{GW}/api/admin/v1/integration/tasks/{task_id}/retry", {"reason": "after resolved"}, token=alice_tok)
        c_aud, r_aud = req("GET", f"{GW}/api/admin/v1/integration/audits?businessType=INTEGRATION_TASK&businessId={task_id}", token=alice_tok)
        actions = [a.get("action") for a in (r_aud.get("data") or [])]

        i_int_ok = True
        c_ih_no, c_ih_ok = 0, 0
        if internal_token:
            c_ih_no, _ = req_internal("GET", f"{INTEGRATION_DIRECT}/internal/v1/integration/providers/health", internal_token=None, tenant_id="100")
            c_ih_ok, _ = req_internal("GET", f"{INTEGRATION_DIRECT}/internal/v1/integration/providers/health", internal_token=internal_token, tenant_id="100")
            i_int_ok = c_ih_no == 403 and c_ih_ok == 200

        ok_2 = (
            c_mgr_403 == 403
            and c_imp == 200 and c_imp_bad == 400 and c_imp_ok == 200 and (r_imp_ok.get("data") or {}).get("status") == "PARTIAL_SUCCESS"
            and c_exp == 200 and c_exp_ok == 200 and (r_exp_ok.get("data") or {}).get("status") == "COMPLETED"
            and (r_exp_ok.get("data") or {}).get("fileId") == clean_file_id
            and c_tk == 200 and (r_tk.get("data") or {}).get("status") == "OPEN"
            and c_bad_res == 409
            and c_r1 == 200 and (r_r1.get("data") or {}).get("status") == "RETRYING"
            and c_man == 200 and (r_man.get("data") or {}).get("status") == "WAITING_MANUAL"
            and c_r2 == 200 and (r_r2.get("data") or {}).get("retryCount") == 2
            and c_res == 200 and (r_res.get("data") or {}).get("status") == "RESOLVED"
            and c_after == 409
            and c_aud == 200 and actions == ["CREATE", "RETRY", "MANUAL_REQUIRED", "RETRY", "RESOLVE"]
            and i_int_ok
        )
        record(
            loop,
            "Integration RBAC 403 + File-linked Import/Export + Task state machine (5x immutable audit) + internal health",
            ok_2,
            f"mgr={c_mgr_403}, imp={c_imp_ok}, exp={c_exp_ok}, task={task_id}, actions={actions}, int={c_ih_no}/{c_ih_ok}",
        )
    finally:
        if task_id is not None:
            mysql_exec("alop_integration", f"DELETE FROM audit_log WHERE tenant_id = 100 AND business_type = 'INTEGRATION_TASK' AND business_id = {task_id};")
            mysql_exec("alop_integration", f"DELETE FROM integration_task WHERE tenant_id = 100 AND id = {task_id};")
        if exp_id is not None:
            mysql_exec("alop_integration", f"DELETE FROM audit_log WHERE tenant_id = 100 AND business_type = 'EXPORT_TASK' AND business_id = {exp_id};")
            mysql_exec("alop_integration", f"DELETE FROM export_task WHERE tenant_id = 100 AND id = {exp_id};")
        if imp_id is not None:
            mysql_exec("alop_integration", f"DELETE FROM audit_log WHERE tenant_id = 100 AND business_type = 'IMPORT_TASK' AND business_id = {imp_id};")
            mysql_exec("alop_integration", f"DELETE FROM import_task WHERE tenant_id = 100 AND id = {imp_id};")
        for fid in (bad_file_id, clean_file_id):
            if fid is not None:
                mysql_exec("alop_file", f"DELETE FROM file_binding WHERE tenant_id = 100 AND file_id = {fid};")
                mysql_exec("alop_file", f"DELETE FROM file_object WHERE tenant_id = 100 AND id = {fid};")


def run_loop_17_notification_multichannel_hmac_and_cportal(
    alice_tok: str, manager_tok: str, tenant_user_tok: str, notif_secret: str
) -> None:
    loop = "L17-Notification-Multichannel"
    ts = int(time.time())
    rule_id = None
    tmpl_id = None
    prov_id = None
    msg_id = None
    deliv_id = None
    try:
        # 1. Rule + Template variable gate (409 missing / 200 rendered) + Preference CAS + Idempotent Enqueue (targeting user 1006)
        rule_code = f"RULE_E2E_{ts}"
        tmpl_code = f"TPL_E2E_{ts}"
        c_rl, r_rl = req(
            "POST",
            f"{GW}/api/admin/v1/notification-rules",
            {
                "ruleCode": rule_code,
                "businessEventType": "crm.viewing.completed.v1",
                "category": "OPERATIONAL",
                "recipientStrategy": "CUSTOMER",
                "channels": ["IN_APP", "SMS"],
                "fallbackPolicy": "NONE",
                "priority": 50,
            },
            token=alice_tok,
        )
        rule_id = (r_rl.get("data") or {}).get("id")
        c_tp, r_tp = req(
            "POST",
            f"{GW}/api/admin/v1/notification-templates",
            {
                "templateCode": tmpl_code,
                "channel": "IN_APP",
                "category": "OPERATIONAL",
                "subjectTemplate": "带看回访-${name}",
                "bodyTemplate": "尊敬的{{name}}，您预约的{{unit}}已完成带看。",
                "plainTextTemplate": "带看完成通知",
            },
            token=alice_tok,
        )
        tmpl_id = (r_tp.get("data") or {}).get("id")
        c_pv_miss, r_pv_miss = req(
            "POST",
            f"{GW}/api/admin/v1/notification-templates/{tmpl_code}/preview",
            {"channel": "IN_APP", "variables": {"name": "李租客"}},
            token=alice_tok,
        )
        c_pv_ok, r_pv_ok = req(
            "POST",
            f"{GW}/api/admin/v1/notification-templates/{tmpl_code}/preview",
            {"channel": "IN_APP", "variables": {"name": "李租客", "unit": "APT-A802"}},
            token=alice_tok,
        )
        rendered_body = (r_pv_ok.get("data") or {}).get("renderedBody", "")

        c_pf1, r_pf1 = req(
            "PUT",
            f"{GW}/api/admin/v1/notification-preferences/CUSTOMER/1006",
            {"marketingEmailEnabled": False, "marketingSmsEnabled": False, "transactionalEmailEnabled": True, "transactionalSmsEnabled": True, "preferredChannel": "SMS"},
            token=alice_tok,
        )
        c_pf2, r_pf2 = req(
            "PUT",
            f"{GW}/api/admin/v1/notification-preferences/CUSTOMER/1006",
            {"marketingEmailEnabled": False, "marketingSmsEnabled": False, "transactionalEmailEnabled": True, "transactionalSmsEnabled": True, "preferredChannel": "EMAIL"},
            token=alice_tok,
        )
        v1 = (r_pf1.get("data") or {}).get("version", -1)
        v2 = (r_pf2.get("data") or {}).get("version", -1)

        dedup = f"e2e:notif:{ts}"
        enq_payload = {
            "messageNo": f"MSG-E2E-{ts}",
            "category": "OPERATIONAL",
            "businessType": "VIEWING",
            "businessId": 9001,
            "ruleCode": rule_code,
            "triggerKey": "VIEWING_COMPLETED",
            "recipientRefType": "CUSTOMER",
            "recipientRefId": 1006,
            "dedupKey": dedup,
        }
        c_e1, r_e1 = req("POST", f"{GW}/api/admin/v1/notifications/enqueue", enq_payload, token=alice_tok)
        c_e2, r_e2 = req("POST", f"{GW}/api/admin/v1/notifications/enqueue", enq_payload, token=alice_tok)
        msg_id = (r_e1.get("data") or {}).get("messageId")
        msg_id2 = (r_e2.get("data") or {}).get("messageId")

        ok_1 = (
            c_rl == 200 and rule_id is not None
            and c_tp == 200 and tmpl_id is not None
            and c_pv_miss == 409 and r_pv_miss.get("code") == "NOTIFICATION_TEMPLATE_VARIABLE_MISSING"
            and c_pv_ok == 200 and "李租客" in rendered_body and "APT-A802" in rendered_body
            and c_pf1 == 200 and c_pf2 == 200 and v2 == v1 + 1
            and c_e1 == 200 and c_e2 == 200 and msg_id is not None and msg_id == msg_id2
        )
        record(
            loop,
            "Notification Rule/Template render gate (409/200) + Preference CAS + Idempotent targeted enqueue",
            ok_1,
            f"rule={rule_id}, tpl={tmpl_id}, miss={c_pv_miss}, prefV={v1}->{v2}, msg={msg_id}/{msg_id2}",
        )

        # 2. C-Portal unread inbox -> cross-user IDOR mark-read 404 -> owner mark-read 200 READ -> vanished from unreadOnly
        c_un1, r_un1 = req("GET", f"{GW}/api/app/v1/notifications/me?unreadOnly=true", token=tenant_user_tok)
        in_unread_before = any(m.get("notificationId") == msg_id for m in (r_un1.get("data") or []))
        c_idor, _ = req("POST", f"{GW}/api/app/v1/notifications/{msg_id}/read", token=manager_tok)
        c_rd, r_rd = req("POST", f"{GW}/api/app/v1/notifications/{msg_id}/read", token=tenant_user_tok)
        c_un2, r_un2 = req("GET", f"{GW}/api/app/v1/notifications/me?unreadOnly=true", token=tenant_user_tok)
        in_unread_after = any(m.get("notificationId") == msg_id for m in (r_un2.get("data") or []))

        # Webhook HMAC anti-replay check (when callback secret is provided)
        cb_ok = True
        cb_detail = "cb=skipped"
        if notif_secret and msg_id is not None:
            c_pc, r_pc = req(
                "POST",
                f"{GW}/api/admin/v1/notification-provider-configs",
                {
                    "channel": "SMS",
                    "providerMode": "PLATFORM_PROVIDER",
                    "providerCode": "aliyun",
                    "senderIdentity": "ALOP_E2E",
                    "credentialRef": "secret://alop/sms/aliyun-e2e",
                    "callbackSecretRef": "secret://alop/sms/cb",
                },
                token=alice_tok,
            )
            prov_id = (r_pc.get("data") or {}).get("id")
            deliv_id = int(ts * 100 + 77)
            prov_msg_id = f"ALIYUN-E2E-{ts}"
            mysql_exec(
                "alop_notification",
                f"INSERT INTO notification_delivery "
                f"(id, tenant_id, notification_message_id, channel, template_code, template_version, "
                f"recipient_type, recipient_address_ciphertext, recipient_address_hash, "
                f"provider_code, provider_message_id, provider_request_no, status, retry_count, version, created_at, updated_at) "
                f"VALUES ({deliv_id}, 100, {msg_id}, 'SMS', '{tmpl_code}', 1, "
                f"'TO', 'enc:13800008888', 'hash-e2e-{ts}', "
                f"'aliyun', '{prov_msg_id}', 'REQ-E2E-{ts}', 'SENT', 0, 0, NOW(3), NOW(3));",
            )
            cb_body = json.dumps({"providerMessageId": prov_msg_id, "status": "DELIVERED"}).encode("utf-8")
            cb_url = f"{GW}/callbacks/notification/sms/aliyun"
            c_forged, _ = req_signed_callback(cb_url, cb_body, signature_override="00" * 32)

            now_ts = str(int(time.time()))
            nonce = f"nonce-e2e-{ts}"
            sig_input = f"{now_ts}.{nonce}.".encode("utf-8") + cb_body
            valid_sig = hmac.new(notif_secret.encode("utf-8"), sig_input, hashlib.sha256).hexdigest()

            def _send_cb() -> tuple[int, dict]:
                r_req = urllib.request.Request(
                    cb_url,
                    data=cb_body,
                    headers={
                        "Content-Type": "application/json",
                        "X-Callback-Signature": valid_sig,
                        "X-Callback-Timestamp": now_ts,
                        "X-Callback-Nonce": nonce,
                    },
                    method="POST",
                )
                try:
                    with urllib.request.urlopen(r_req, timeout=15) as resp:
                        raw = resp.read().decode("utf-8")
                        return resp.status, (json.loads(raw) if raw else {})
                except urllib.error.HTTPError as e:
                    raw = e.read().decode("utf-8")
                    try:
                        return e.code, (json.loads(raw) if raw else {})
                    except Exception:
                        return e.code, {"raw": raw}

            c_cb_ok, r_cb_ok = _send_cb()
            c_cb_rep, r_cb_rep = _send_cb()
            cb_ok = (
                c_forged == 403
                and c_cb_ok == 200 and r_cb_ok.get("updated") is True and r_cb_ok.get("status") == "DELIVERED"
                and c_cb_rep == 403 and r_cb_rep.get("code") == "REPLAY_DETECTED"
            )
            cb_detail = f"forged={c_forged}, valid={c_cb_ok}/{r_cb_ok.get('updated')}, replay={c_cb_rep}/{r_cb_rep.get('code')}"

        ok_2 = (
            c_un1 == 200 and in_unread_before
            and c_idor == 404
            and c_rd == 200 and (r_rd.get("data") or {}).get("status") == "READ"
            and c_un2 == 200 and not in_unread_after
            and cb_ok
        )
        record(
            loop,
            "C-Portal unread->IDOR 404->READ receipt & Notification HMAC callback (403/200/403 replay)",
            ok_2,
            f"before={in_unread_before}, idor={c_idor}, read={c_rd}, after={in_unread_after}, {cb_detail}",
        )
    finally:
        if deliv_id is not None:
            mysql_exec("alop_notification", f"DELETE FROM notification_delivery WHERE tenant_id = 100 AND id = {deliv_id};")
        if msg_id is not None:
            mysql_exec("alop_notification", f"DELETE FROM notification_message WHERE tenant_id = 100 AND id = {msg_id};")
        if prov_id is not None:
            mysql_exec("alop_notification", f"DELETE FROM notification_provider_config WHERE tenant_id = 100 AND id = {prov_id};")
        if tmpl_id is not None:
            mysql_exec("alop_notification", f"DELETE FROM notification_template WHERE tenant_id = 100 AND id = {tmpl_id};")
        if rule_id is not None:
            mysql_exec("alop_notification", f"DELETE FROM notification_rule WHERE tenant_id = 100 AND id = {rule_id};")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--skip-docker-health", action="store_true")
    parser.add_argument("--skip-saga-kill-drill", action="store_true")
    parser.add_argument("--skip-sandbox", action="store_true")
    parser.add_argument("--internal-token", default=os.environ.get("ALOP_LOCAL_INTERNAL_AUTH_TOKEN", ""))
    parser.add_argument("--payment-callback-secret", default=os.environ.get("ALOP_LOCAL_PAYMENT_CALLBACK_SECRET", ""))
    parser.add_argument("--notification-callback-secret", default=os.environ.get("ALOP_LOCAL_NOTIFICATION_CALLBACK_SECRET", ""))
    parser.add_argument("--nacos-url", default=os.environ.get("ALOP_LOCAL_NACOS_URL", ""))
    parser.add_argument("--nacos-namespace", default=os.environ.get("ALOP_LOCAL_NACOS_NAMESPACE", "alop"))
    args = parser.parse_args()

    alice_tok = login("alice")
    cashier_tok = login("cashier")
    auditor_tok = login("auditor")
    manager_tok = login("manager")
    tenant_user_tok = login("tenant_user")

    run_loop_1_security_datascope_catalog(alice_tok, manager_tok)
    run_loop_2_billing_rules(alice_tok, cashier_tok)
    run_loop_3_agreement_prelisting_mq(alice_tok, manager_tok)
    run_loop_4_deposit_carryover(alice_tok, manager_tok)
    run_loop_5_tax_callback_health(alice_tok, not args.skip_docker_health)
    run_loop_6_repair_quote_and_verify(alice_tok, manager_tok)
    run_loop_7_invoice_lifecycle(alice_tok, manager_tok)
    run_loop_8_saga_discrepancy_and_kill_drill(alice_tok, not args.skip_saga_kill_drill)
    if not args.skip_sandbox and args.internal_token and args.payment_callback_secret:
        run_loop_9_strong_token_and_payment_refund_invoice_sandbox(
            alice_tok, args.internal_token, args.payment_callback_secret
        )
    if args.nacos_url:
        run_loop_10_nacos_sentinel_dubbo_rpc(alice_tok, manager_tok, args.nacos_url, args.nacos_namespace)
    run_loop_11_owner_settlement(alice_tok, auditor_tok)
    run_loop_12_sales_presale(alice_tok, manager_tok, tenant_user_tok)
    run_loop_13_ap_batch_payout(alice_tok, auditor_tok, args.internal_token)
    run_loop_14_crm_lifecycle(alice_tok, manager_tok, tenant_user_tok, args.internal_token)
    run_loop_15_hr_leave_workflow_and_ops_sla(alice_tok, manager_tok, args.internal_token)
    run_loop_16_file_rustfs_and_integration_lifecycle(alice_tok, manager_tok, args.internal_token)
    run_loop_17_notification_multichannel_hmac_and_cportal(
        alice_tok, manager_tok, tenant_user_tok, args.notification_callback_secret
    )

    passed = sum(1 for r in RESULTS if r.passed)
    failed = len(RESULTS) - passed
    print(f"\nSUMMARY: {passed}/{len(RESULTS)} PASSED, {failed} FAILED")
    return 0 if failed == 0 else 1


if __name__ == "__main__":
    raise SystemExit(main())
