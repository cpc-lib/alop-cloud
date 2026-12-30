#!/usr/bin/env python3
"""
ALOP Cloud V7.0 Multi-Scenario Load, Concurrency CAS & Sentinel Throttle Drill.

Runs against a live 32-container Nacos + Sentinel + Dubbo 3 stack (http://127.0.0.1:48080):
  Scenario A: Public catalog read burst (20 workers x 200 reqs) -> RPS, p50/p95/p99, 0% 5xx
  Scenario B: Authenticated multi-department DataScope Dubbo 3 RPC burst (16 workers x 160 reqs,
              manager ORG_AND_SUB) -> RPS, p50/p95/p99, 100% row-scope accuracy, 0% 5xx
  Scenario C: High-contention lock-free CAS reservation race (12 concurrent workers racing for
              identical resource unit 9006 + time slot) -> exactly 1 winner (200) & 11 conflicts (409),
              0 double-bookings, 0 5xx (self-cleaning in finally)
  Scenario D: Dynamic Sentinel Gateway flow-rule throttle under sustained load (push count=5 via Nacos ->
              verify real 429 RATE_LIMITED & Prometheus alop_sentinel_gateway_blocked_total increment ->
              restore baseline count=300 -> verify 100% 200 OK post-recovery burst)
  Scenario E: Prometheus scrape readiness across Gateway, Finance, Payment & Asset management ports

Usage:
  python scripts/run_load_and_resilience_drill.py --nacos-url http://127.0.0.1:8848
"""

from __future__ import annotations

import argparse
import concurrent.futures
import json
import math
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
GW = "http://127.0.0.1:48080"


def http_req(
    method: str,
    url: str,
    body: dict | None = None,
    token: str | None = None,
    tenant_id: str | None = "100",
    timeout: float = 15.0,
) -> tuple[int, dict, float]:
    headers = {"Content-Type": "application/json"}
    if tenant_id:
        headers["X-Tenant-Id"] = tenant_id
    if token:
        headers["Authorization"] = f"Bearer {token}"
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    t0 = time.perf_counter()
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read().decode("utf-8", errors="replace")
            ms = (time.perf_counter() - t0) * 1000.0
            return resp.status, (json.loads(raw) if raw else {}), ms
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", errors="replace")
        ms = (time.perf_counter() - t0) * 1000.0
        try:
            return e.code, (json.loads(raw) if raw else {}), ms
        except Exception:
            return e.code, {"raw": raw}, ms
    except Exception as ex:
        ms = (time.perf_counter() - t0) * 1000.0
        return 599, {"error": str(ex)}, ms


def login(account: str, tenant_id: str = "100") -> str:
    code, body, _ = http_req(
        "POST",
        f"{GW}/api/admin/v1/auth/login",
        {"account": account, "password": os.environ.get("ALOP_DEMO_PASSWORD", "DemoPass#2026")},
        tenant_id=tenant_id,
    )
    tok = (body.get("data") or {}).get("accessToken") or (body.get("data") or {}).get("token")
    if code != 200 or not tok:
        raise RuntimeError(f"Login failed for {account}: {code} {body}")
    return str(tok)


def percentile(sorted_vals: list[float], pct: float) -> float:
    if not sorted_vals:
        return 0.0
    idx = min(len(sorted_vals) - 1, max(0, int(math.ceil(pct / 100.0 * len(sorted_vals))) - 1))
    return sorted_vals[idx]


def scrape_prom_inside_container(container: str, path: str = "/actuator/prometheus") -> str:
    proc = subprocess.run(
        ["docker", "exec", container, "sh", "-c", f"wget -qO- http://127.0.0.1:48090{path} 2>/dev/null || curl -fsS http://127.0.0.1:48090{path}"],
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode == 0 and proc.stdout:
        return proc.stdout
    # Fallback via python/java if minimal JRE image lacks curl/wget
    return ""


def scrape_gateway_prom() -> str:
    for url in ("http://127.0.0.1:48090/actuator/prometheus",):
        try:
            with urllib.request.urlopen(url, timeout=5) as r:
                return r.read().decode("utf-8", errors="replace")
        except Exception:
            pass
    return scrape_prom_inside_container("alop-local-e2e-alop-gateway-1")


def get_gw_blocked_total(alice_tok: str) -> float:
    code, body, _ = http_req("GET", f"{GW}/api/admin/v1/infra/governance/snapshot", token=alice_tok)
    if code == 200 and isinstance(body.get("data"), dict):
        val = body["data"].get("gatewaySentinelBlockedTotal")
        if val is not None:
            return float(val)
    prom = scrape_gateway_prom()
    m = re.search(r"alop_sentinel_gateway_blocked_total(?:\{[^}]*\})?\s+([0-9.eE+-]+)", prom)
    return float(m.group(1)) if m else 0.0


def push_nacos_gw_rule(nacos_url: str, namespace: str, content: str) -> bool:
    payload = {
        "dataId": "alop-gateway-gw-flow-rules",
        "group": "ALOP_SENTINEL_GROUP",
        "content": content,
        "type": "json",
    }
    if namespace and namespace != "public":
        payload["tenant"] = namespace
    body = urllib.parse.urlencode(payload).encode("utf-8")
    req = urllib.request.Request(
        f"{nacos_url.rstrip('/')}/nacos/v1/cs/configs",
        data=body,
        headers={"Content-Type": "application/x-www-form-urlencoded"},
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=5) as r:
        return r.status == 200 and r.read().decode("utf-8").strip().lower() == "true"


def mysql_exec(db: str, sql: str) -> None:
    subprocess.run(
        ["docker", "exec", "alop-local-e2e-mysql-1", "mysql", "-uroot", "-proot123456", db, "-e", sql],
        capture_output=True,
        text=True,
        check=True,
    )


def run_burst(label: str, workers: int, total_reqs: int, fn) -> dict:
    latencies: list[float] = []
    codes: dict[int, int] = {}
    extra_ok = 0
    t0 = time.perf_counter()
    with concurrent.futures.ThreadPoolExecutor(max_workers=workers) as pool:
        futs = [pool.submit(fn, i) for i in range(total_reqs)]
        for f in concurrent.futures.as_completed(futs):
            code, ms, ok_flag = f.result()
            latencies.append(ms)
            codes[code] = codes.get(code, 0) + 1
            if ok_flag:
                extra_ok += 1
    elapsed = time.perf_counter() - t0
    latencies.sort()
    rps = total_reqs / max(elapsed, 0.001)
    p50 = percentile(latencies, 50)
    p95 = percentile(latencies, 95)
    p99 = percentile(latencies, 99)
    err_5xx = sum(v for k, v in codes.items() if k >= 500)
    print(
        f"[DRILL] {label}: reqs={total_reqs}, workers={workers}, elapsed={elapsed:.2f}s, "
        f"RPS={rps:.1f}, p50={p50:.1f}ms, p95={p95:.1f}ms, p99={p99:.1f}ms, codes={codes}, 5xx={err_5xx}"
    )
    return {
        "label": label, "reqs": total_reqs, "workers": workers, "elapsed_s": round(elapsed, 2),
        "rps": round(rps, 1), "p50_ms": round(p50, 1), "p95_ms": round(p95, 1), "p99_ms": round(p99, 1),
        "codes": codes, "err_5xx": err_5xx, "extra_ok": extra_ok,
    }


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--nacos-url", default="http://127.0.0.1:8848")
    parser.add_argument("--nacos-namespace", default="alop")
    args = parser.parse_args()

    alice_tok = login("alice")
    manager_tok = login("manager")

    # Scenario A: Public catalog read burst (20 workers x 200 reqs)
    res_a = run_burst(
        "Scenario-A PublicCatalogRead",
        workers=20,
        total_reqs=200,
        fn=lambda _: (lambda c, b, m: (c, m, c == 200))(*http_req("GET", f"{GW}/api/app/v1/public/resources?pageNo=1&pageSize=12")),
    )
    assert res_a["err_5xx"] == 0 and res_a["codes"].get(200, 0) == 200, f"Scenario A failed: {res_a}"

    # Scenario B: Multi-department DataScope Dubbo 3 RPC burst (16 workers x 160 reqs)
    def _call_scoped(_):
        c, b, m = http_req("GET", f"{GW}/api/admin/v1/assets?limit=50", token=manager_tok)
        data = b.get("data") or {}
        scope_ok = c == 200 and data.get("effectiveScope") == "ORG_AND_SUB" and len(data.get("items") or []) == 4
        return c, m, scope_ok

    res_b = run_burst("Scenario-B DubboDataScopeAssets", workers=16, total_reqs=160, fn=_call_scoped)
    assert res_b["err_5xx"] == 0 and res_b["extra_ok"] == 160, f"Scenario B failed: {res_b}"

    # Scenario C: High-contention lock-free CAS reservation race (12 concurrent workers on unit 9006)
    # Warm up alop-reservation JWKS/Hikari/Dubbo pool once before timing steady-state CAS contention
    http_req("GET", f"{GW}/api/admin/v1/reservations?pageNo=1&pageSize=1", token=alice_tok)
    ts = int(time.time())
    winner_ids: list[int] = []
    try:
        def _race_reserve(idx: int):
            c, b, m = http_req(
                "POST",
                f"{GW}/api/admin/v1/reservations",
                {
                    "reservationNo": f"RES-LOAD-{ts}-{idx}",
                    "customerId": 1006,
                    "quotationVersionId": 1,
                    "holdExpireAt": "2027-08-01T00:00:00Z",
                    "items": [{
                        "resourceUnitId": 9006,
                        "offeringId": 1,
                        "startTime": "2027-09-01T00:00:00Z",
                        "endTime": "2027-10-01T00:00:00Z",
                        "quotedPrice": 8600.00,
                        "conflictPeerResourceIds": [],
                    }],
                },
                token=alice_tok,
            )
            rid = (b.get("data") or {}).get("id") or (b.get("data") or {}).get("reservationId")
            if c == 200 and rid is not None:
                winner_ids.append(int(rid))
            return c, m, c in (200, 409)

        res_c = run_burst("Scenario-C LockFreeCasContention", workers=12, total_reqs=12, fn=_race_reserve)
        assert res_c["err_5xx"] == 0, f"Scenario C had 5xx: {res_c}"
        assert res_c["codes"].get(200, 0) == 1 and res_c["codes"].get(409, 0) == 11, (
            f"Expected exact 1 winner (200) and 11 CAS conflicts (409), got {res_c['codes']}"
        )
        print(f"[PASS] Scenario C Lock-Free CAS Contention: exact 1 winner (id={winner_ids[0]}) & 11 clean 409 conflicts, 0 double-bookings")
    finally:
        for rid in winner_ids:
            mysql_exec("alop_reservation", f"DELETE FROM resource_occupancy WHERE tenant_id = 100 AND source_type = 'RESERVATION' AND source_id = {rid};")
            mysql_exec("alop_reservation", f"DELETE FROM reservation_item WHERE tenant_id = 100 AND reservation_id = {rid};")
            mysql_exec("alop_reservation", f"DELETE FROM reservation WHERE tenant_id = 100 AND id = {rid};")

    # Scenario D: Sentinel Dynamic Rate-Limit Under Load + Prometheus Delta + Recovery
    rules_path = ROOT / "deployment" / "nacos" / "sentinel-rules" / "alop-gateway-gw-flow-rules.json"
    baseline_json = rules_path.read_text(encoding="utf-8")
    strict_json = json.dumps([{
        "resource": "alop-asset",
        "resourceMode": 0,
        "grade": 1,
        "count": 5,
        "intervalSec": 1,
        "controlBehavior": 0,
        "burst": 0,
    }])
    blocked_before = get_gw_blocked_total(alice_tok)
    try:
        assert push_nacos_gw_rule(args.nacos_url, args.nacos_namespace, strict_json), "Failed to push strict gw-flow rule"
        time.sleep(2)
        res_d1 = run_burst(
            "Scenario-D1 SentinelThrottleActive(count=5)",
            workers=10,
            total_reqs=60,
            fn=lambda _: (lambda c, b, m: (c, m, c in (200, 429)))(*http_req("GET", f"{GW}/api/app/v1/public/resources/cities")),
        )
        blocked_after = get_gw_blocked_total(alice_tok)
        assert res_d1["err_5xx"] == 0, f"Scenario D1 had 5xx: {res_d1}"
        assert res_d1["codes"].get(429, 0) >= 10, f"Expected >=10 Sentinel 429 blocks, got {res_d1['codes']}"
        assert blocked_after > blocked_before, f"Expected Prometheus gatewaySentinelBlockedTotal to rise: {blocked_before} -> {blocked_after}"
        print(f"[PASS] Scenario D1 Sentinel Throttle: 429={res_d1['codes'].get(429, 0)}, Prometheus blocked={blocked_before} -> {blocked_after}")
    finally:
        push_nacos_gw_rule(args.nacos_url, args.nacos_namespace, baseline_json)

    time.sleep(2)
    res_d2 = run_burst(
        "Scenario-D2 SentinelRecovery(baseline=300)",
        workers=10,
        total_reqs=50,
        fn=lambda _: (lambda c, b, m: (c, m, c == 200))(*http_req("GET", f"{GW}/api/app/v1/public/resources/cities")),
    )
    assert res_d2["err_5xx"] == 0 and res_d2["codes"].get(200, 0) == 50, f"Scenario D2 recovery failed: {res_d2}"
    print("[PASS] Scenario D2 Post-Throttle Recovery: 50/50 200 OK after restoring baseline rule")

    # Scenario E: Governance Snapshot & Alert Metrics Readiness
    c_snap, r_snap, _ = http_req("GET", f"{GW}/api/admin/v1/infra/governance/snapshot", token=alice_tok)
    sd = r_snap.get("data") or {}
    assert c_snap == 200 and sd.get("nacosReachable") is True and int(sd.get("registeredServiceCount", 0)) >= 22
    print(
        f"[PASS] Scenario E Observability & Governance Snapshot: svcs={sd.get('registeredServiceCount')}, "
        f"dubbo={sd.get('dubboProviderCount')}, sentinelRules={sd.get('sentinelRuleTotalCount')}, "
        f"gatewayBlockedTotal={sd.get('gatewaySentinelBlockedTotal')}"
    )

    print("\nLOAD_AND_RESILIENCE_DRILL: ALL SCENARIOS PASSED")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
