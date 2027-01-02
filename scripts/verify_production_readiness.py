#!/usr/bin/env python3
"""
ALOP Cloud V7.0 Production Go-Live & Repository Hygiene Gate.

Verifies in a single fast command (no Docker required):
  1. Frozen baseline spec/alop-v7.0/ is untouched (git diff exit code 0).
  2. All deployment/k8s/*.yaml parse cleanly with PyYAML:
     - 21/21 StatefulSet services declare dubbo-tri port
     - alop-common-config uses explicit ALOP_NACOS_NAMESPACE=alop
     - alop-infra declares ALOP_GOVERNANCE_GATEWAY_ACTUATOR_URL
     - alop-owner-settlement enables ALOP_OUTBOX_RELAY_ENABLED & ALOP_OWNER_SETTLEMENT_CONSUMER_ENABLED
     - alop.governance.sentinel_rpc PrometheusRule contains all 4 governance alerts
     - Every secretKeyRef across services.yaml & gateway.yaml exists in BOTH
       secrets.example.yaml and external-secrets.example.yaml
     - Every Secret stringData value starts with CHANGE_ME (zero real secrets)
  3. scripts/seed_nacos_sentinel_rules.py --dry-run passes (zero secrets in Nacos JSONs).
  4. Zero cross-directory relative imports (./ or ../) in alop-admin-web/src & alop-miniapp/src.
  5. Zero pessimistic locks (SELECT ... FOR UPDATE / LOCK IN SHARE MODE), zero
     untyped Map resultTypes, and zero MySQL left-to-right SET status=CASE WHEN
     ordering bugs in backend/**/mapper/*.xml.
  6. 100% of @RequirePermission codes in backend *Controller.java are seeded in
     scripts/start_local_stack.py + scripts/seed_demo_data.py.

Usage:
  python scripts/verify_production_readiness.py
"""

from __future__ import annotations

import json
import re
import subprocess
import sys
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parent.parent


def check_frozen_spec() -> None:
    res = subprocess.run(
        ["git", "diff", "--exit-code", "--", "spec/alop-v7.0/"],
        cwd=ROOT,
        capture_output=True,
        text=True,
    )
    if res.returncode != 0:
        raise AssertionError(f"Frozen baseline spec/alop-v7.0/ was modified!\n{res.stdout}\n{res.stderr}")
    print("[PASS] Frozen baseline spec/alop-v7.0/ untouched (exit 0)")


def check_k8s_manifests() -> None:
    k8s_dir = ROOT / "deployment" / "k8s"
    docs = 0
    dubbo_ports = 0
    infra_gw_url = False
    owner_outbox = False
    owner_consumer = False
    ops_quote_gate = False
    ops_hr_leave_gate = False
    nacos_ns = None
    saga_recovery_enabled = False
    callback_ts_flags: dict[str, bool] = {}
    internal_token_svcs: set[str] = set()
    redis_pw_svcs: set[str] = set()
    outbox_relay_svcs: set[str] = set()
    callback_replay_stores: dict[str, str] = {}
    sentinel_alerts: list[str] = []
    referenced_secret_keys: set[str] = set()
    example_secret_keys: set[str] = set()
    eso_secret_keys: set[str] = set()
    worker_id_bases: list[tuple[str, int]] = []
    worker_offset_re = re.compile(r'ALOP_[A-Z_]+_WORKER_ID="\$\(\(ORD \+ (\d+)\)\)"')

    k8s_files = sorted(k8s_dir.rglob("*.yaml")) + sorted((ROOT / "deployment" / "k8s-overlays").rglob("*.yaml"))
    for p in k8s_files:
        if p.name == "kustomization.yaml":
            continue
        raw_txt = p.read_text(encoding="utf-8")
        if p.name == "cronjobs.yaml" and "X-Internal-Auth-Token" in raw_txt:
            raise AssertionError("cronjobs.yaml uses forbidden X-Internal-Auth-Token instead of X-Internal-Token")
        for d in yaml.safe_load_all(raw_txt):
            if not d:
                continue
            docs += 1
            kind = d.get("kind")
            name = (d.get("metadata") or {}).get("name", "")
            if kind == "Secret":
                for k, v in (d.get("stringData") or {}).items():
                    if not str(v).startswith("CHANGE_ME"):
                        raise AssertionError(f"Non-placeholder secret in {p.name}:{k}={v}")
                    if name == "alop-runtime-secrets":
                        example_secret_keys.add(k)
            if kind == "ExternalSecret":
                target_name = ((d.get("spec") or {}).get("target") or {}).get("name", "")
                if target_name == "alop-runtime-secrets":
                    for item in (d.get("spec") or {}).get("data") or []:
                        sk = item.get("secretKey")
                        if sk:
                            eso_secret_keys.add(sk)
            if kind == "ConfigMap" and name == "alop-common-config":
                cm_data = d.get("data") or {}
                if "ALOP_NACOS_NAMESPACE" in cm_data:
                    nacos_ns = cm_data["ALOP_NACOS_NAMESPACE"]
                if "ALOP_SAGA_RECOVERY_ENABLED" in cm_data:
                    saga_recovery_enabled = str(cm_data["ALOP_SAGA_RECOVERY_ENABLED"]).lower() == "true"
                for cb_key in (
                    "ALOP_PAYMENT_CALLBACK_REQUIRE_TIMESTAMP",
                    "ALOP_NOTIFICATION_CALLBACK_REQUIRE_TIMESTAMP",
                    "ALOP_INVOICE_CALLBACK_REQUIRE_TIMESTAMP",
                ):
                    if cb_key in cm_data:
                        callback_ts_flags[cb_key] = str(cm_data[cb_key]).lower() == "true"
            if kind in ("Deployment", "StatefulSet"):
                containers = ((d.get("spec") or {}).get("template") or {}).get("spec", {}).get("containers", [])
                for c in containers:
                    if kind == "StatefulSet" and p.name == "services.yaml":
                        cmd_txt = " ".join(str(a) for a in ((c.get("command") or []) + (c.get("args") or [])))
                        m_off = worker_offset_re.search(cmd_txt)
                        if m_off:
                            worker_id_bases.append((c.get("name", name), int(m_off.group(1))))
                    for port in c.get("ports") or []:
                        if port.get("name") == "dubbo-tri":
                            dubbo_ports += 1
                    for e in c.get("env") or []:
                        ref = (e.get("valueFrom") or {}).get("secretKeyRef")
                        if ref and ref.get("name") == "alop-runtime-secrets" and ref.get("key"):
                            referenced_secret_keys.add(ref["key"])
                        svc_cname = c.get("name", "")
                        ename = e.get("name", "")
                        eval_str = str(e.get("value", "")).lower()
                        if kind == "StatefulSet" and p.name == "services.yaml":
                            if ename == "ALOP_INTERNAL_AUTH_TOKEN":
                                internal_token_svcs.add(svc_cname)
                            if ename == "SPRING_DATA_REDIS_PASSWORD":
                                redis_pw_svcs.add(svc_cname)
                            if ename == "ALOP_OUTBOX_RELAY_ENABLED" and eval_str == "true":
                                outbox_relay_svcs.add(svc_cname)
                            if ename in (
                                "ALOP_PAYMENT_CALLBACK_REPLAY_STORE",
                                "ALOP_NOTIFICATION_CALLBACK_REPLAY_STORE",
                                "ALOP_INVOICE_CALLBACK_REPLAY_STORE",
                            ):
                                callback_replay_stores[ename] = eval_str
                        if svc_cname == "alop-infra" and ename == "ALOP_GOVERNANCE_GATEWAY_ACTUATOR_URL":
                            infra_gw_url = True
                        if svc_cname == "alop-owner-settlement" and ename == "ALOP_OUTBOX_RELAY_ENABLED":
                            owner_outbox = eval_str == "true"
                        if (
                            svc_cname == "alop-owner-settlement"
                            and ename == "ALOP_OWNER_SETTLEMENT_CONSUMER_ENABLED"
                        ):
                            owner_consumer = eval_str == "true"
                        if (
                            svc_cname == "alop-operations"
                            and ename == "ALOP_OPERATIONS_QUOTE_APPROVAL_GATE_ENABLED"
                        ):
                            ops_quote_gate = eval_str == "true"
                        if (
                            svc_cname == "alop-operations"
                            and ename == "ALOP_OPERATIONS_HR_LEAVE_APPROVAL_GATE_ENABLED"
                        ):
                            ops_hr_leave_gate = eval_str == "true"
            if kind == "CronJob":
                containers = (
                    (((d.get("spec") or {}).get("jobTemplate") or {}).get("spec") or {})
                    .get("template", {})
                    .get("spec", {})
                    .get("containers", [])
                )
                for c in containers:
                    for e in c.get("env") or []:
                        ref = (e.get("valueFrom") or {}).get("secretKeyRef")
                        if ref and ref.get("name") == "alop-runtime-secrets" and ref.get("key"):
                            referenced_secret_keys.add(ref["key"])
            if kind == "PrometheusRule":
                for g in (d.get("spec") or {}).get("groups", []):
                    if g.get("name") == "alop.governance.sentinel_rpc":
                        sentinel_alerts = [r.get("alert") for r in g.get("rules", [])]

    assert nacos_ns == "alop", f"Expected ALOP_NACOS_NAMESPACE=alop, got {nacos_ns}"
    assert saga_recovery_enabled, "alop-common-config must set ALOP_SAGA_RECOVERY_ENABLED=true"
    assert dubbo_ports == 21, f"Expected 21 StatefulSet dubbo-tri ports, got {dubbo_ports}"
    assert len(internal_token_svcs) == 21, (
        f"Expected 21/21 StatefulSets to mount ALOP_INTERNAL_AUTH_TOKEN, got {len(internal_token_svcs)}: {sorted(internal_token_svcs)}"
    )
    for cb_key in (
        "ALOP_PAYMENT_CALLBACK_REQUIRE_TIMESTAMP",
        "ALOP_NOTIFICATION_CALLBACK_REQUIRE_TIMESTAMP",
        "ALOP_INVOICE_CALLBACK_REQUIRE_TIMESTAMP",
    ):
        assert callback_ts_flags.get(cb_key) is True, f"alop-common-config missing {cb_key}=true"
    for store_key in (
        "ALOP_PAYMENT_CALLBACK_REPLAY_STORE",
        "ALOP_NOTIFICATION_CALLBACK_REPLAY_STORE",
        "ALOP_INVOICE_CALLBACK_REPLAY_STORE",
    ):
        assert callback_replay_stores.get(store_key) == "redis", f"services.yaml missing {store_key}=redis"
    expected_outbox_svcs = {
        "alop-agreement",
        "alop-ap",
        "alop-asset",
        "alop-billing",
        "alop-finance",
        "alop-invoice",
        "alop-operations",
        "alop-owner-settlement",
        "alop-payment",
    }
    missing_outbox = sorted(expected_outbox_svcs - outbox_relay_svcs)
    assert not missing_outbox, f"services.yaml missing ALOP_OUTBOX_RELAY_ENABLED=true on: {missing_outbox}"
    expected_redis_svcs = {
        "alop-agreement",
        "alop-ap",
        "alop-billing",
        "alop-finance",
        "alop-iam",
        "alop-infra",
        "alop-invoice",
        "alop-notification",
        "alop-payment",
        "alop-reservation",
        "alop-tenant",
    }
    missing_redis_pw = sorted(expected_redis_svcs - redis_pw_svcs)
    assert not missing_redis_pw, f"services.yaml missing SPRING_DATA_REDIS_PASSWORD on: {missing_redis_pw}"
    assert infra_gw_url, "alop-infra missing ALOP_GOVERNANCE_GATEWAY_ACTUATOR_URL"
    assert owner_outbox and owner_consumer, "alop-owner-settlement missing Outbox/Consumer flags"
    assert ops_quote_gate and ops_hr_leave_gate, "alop-operations missing quote/HR leave approval gate flags"
    assert len(sentinel_alerts) == 4, f"Expected 4 governance alerts, got {sentinel_alerts}"

    missing_in_example = sorted(referenced_secret_keys - example_secret_keys)
    missing_in_eso = sorted(referenced_secret_keys - eso_secret_keys)
    assert not missing_in_example, f"secretKeyRef missing in secrets.example.yaml: {missing_in_example}"
    assert not missing_in_eso, f"secretKeyRef missing in external-secrets.example.yaml: {missing_in_eso}"

    # Verify 21/21 StatefulSets allocate strictly disjoint Snowflake WORKER_ID stride-32 ranges within [0..1023]
    assert len(worker_id_bases) == 21, f"Expected 21 StatefulSet WORKER_ID bases, got {len(worker_id_bases)}"
    sorted_bases = sorted(worker_id_bases, key=lambda kv: kv[1])
    for idx, (svc_name, base) in enumerate(sorted_bases):
        assert 0 <= base and base + 31 <= 1023, f"Snowflake WORKER_ID range out of 10-bit bounds for {svc_name}: {base}"
        if idx > 0:
            prev_name, prev_base = sorted_bases[idx - 1]
            assert base - prev_base >= 32, (
                f"Snowflake WORKER_ID stride overlap between {prev_name} ({prev_base}) and {svc_name} ({base})"
            )

    print(
        f"[PASS] K8s manifests: docs={docs}, dubbo_ports={dubbo_ports}/21, internal_tokens={len(internal_token_svcs)}/21, "
        f"redis_mounts={len(redis_pw_svcs)}/11, outbox_relays={len(outbox_relay_svcs)}/9, saga_recovery=true, "
        f"cb_replay=3/3(redis+ts), worker_strides=21/21(>=32), "
        f"nacos_ns={nacos_ns}, gov_alerts={len(sentinel_alerts)}/4, "
        f"secret_parity={len(referenced_secret_keys)}/{len(referenced_secret_keys)}"
    )


def check_nacos_rules_dry_run() -> None:
    res = subprocess.run(
        [sys.executable, str(ROOT / "scripts" / "seed_nacos_sentinel_rules.py"), "--dry-run"],
        cwd=ROOT,
        capture_output=True,
        text=True,
    )
    if res.returncode != 0:
        raise AssertionError(f"seed_nacos_sentinel_rules.py --dry-run failed:\n{res.stdout}\n{res.stderr}")
    lines = [l for l in res.stdout.splitlines() if "[DRY-RUN OK]" in l]
    assert len(lines) >= 5, f"Expected >=5 Nacos Sentinel rule files, got {len(lines)}"
    print(f"[PASS] Nacos Sentinel rule JSON dry-run: {len(lines)} files verified (zero secrets)")


def check_frontend_imports() -> None:
    rel_re = re.compile(r"""from\s+['"]\.\.?/""")
    hits: list[str] = []
    for root_dir in [ROOT / "alop-admin-web" / "src", ROOT / "alop-miniapp" / "src"]:
        for f in root_dir.rglob("*"):
            if f.suffix in (".ts", ".tsx", ".vue", ".js"):
                txt = f.read_text(encoding="utf-8", errors="ignore")
                for i, line in enumerate(txt.splitlines(), 1):
                    if rel_re.search(line):
                        hits.append(f"{f.relative_to(ROOT)}:{i}: {line.strip()}")
    assert not hits, f"Relative imports found: {hits[:10]}"
    print("[PASS] Frontend import hygiene: 0 relative cross-directory imports across admin & miniapp")


def check_backend_mapper_safety() -> None:
    lock_re = re.compile(r"\b(FOR\s+UPDATE|LOCK\s+IN\s+SHARE\s+MODE)\b", re.IGNORECASE)
    map_result_re = re.compile(r'resultType\s*=\s*"[^"]*map"', re.IGNORECASE)
    update_re = re.compile(r"<update\b[^>]*>(.*?)</update>", re.DOTALL | re.IGNORECASE)
    case_col_re = re.compile(r"status\s*=\s*CASE\s+WHEN\s+([a-z_]+)\s*[+-]", re.IGNORECASE)

    lock_hits: list[str] = []
    map_hits: list[str] = []
    mysql_set_hits: list[str] = []

    for xml_file in (ROOT / "backend").rglob("*.xml"):
        if "target" in xml_file.parts or "mapper" not in xml_file.parts:
            continue
        txt = xml_file.read_text(encoding="utf-8", errors="ignore")
        if lock_re.search(txt):
            lock_hits.append(str(xml_file.relative_to(ROOT)))
        if map_result_re.search(txt):
            map_hits.append(str(xml_file.relative_to(ROOT)))
        for m in update_re.finditer(txt):
            block = m.group(1)
            cm = case_col_re.search(block)
            if cm:
                col = cm.group(1)
                before_case = block[: cm.start()]
                if re.search(rf"\b{re.escape(col)}\s*=", before_case, re.IGNORECASE):
                    mysql_set_hits.append(f"{xml_file.relative_to(ROOT)} (mutates '{col}' before status=CASE WHEN)")

    assert not lock_hits, f"Forbidden pessimistic lock in mapper XML: {lock_hits}"
    assert not map_hits, f"Forbidden untyped Map resultType in mapper XML: {map_hits}"
    assert not mysql_set_hits, f"MySQL left-to-right SET evaluation hazard: {mysql_set_hits}"
    print("[PASS] Backend Mapper XML audit: 0 pessimistic locks, 0 Map resultTypes, 0 MySQL SET ordering hazards")


def check_rbac_permission_seeding() -> None:
    perm_re = re.compile(r'@RequirePermission\(\s*"([^"]+)"\s*\)')
    seed_re = re.compile(r"\(\d{4},\s*'([a-z0-9:_-]+)'")
    code_perms: set[str] = set()
    for p in (ROOT / "backend").rglob("*Controller.java"):
        if "target" in p.parts:
            continue
        code_perms.update(perm_re.findall(p.read_text(encoding="utf-8", errors="ignore")))
    seeded: set[str] = set()
    for rel in ("scripts/start_local_stack.py", "scripts/seed_demo_data.py"):
        seeded.update(seed_re.findall((ROOT / rel).read_text(encoding="utf-8", errors="ignore")))
    missing = sorted(code_perms - seeded)
    assert not missing, f"Controller @RequirePermission codes missing from RBAC seed scripts: {missing}"
    print(f"[PASS] RBAC permission seeding parity: {len(code_perms)}/{len(code_perms)} controller permissions seeded")


def check_grafana_dashboards() -> None:
    grafana_dir = ROOT / "deployment" / "monitoring" / "grafana"
    dashboards = sorted(grafana_dir.glob("*.json")) if grafana_dir.is_dir() else []
    assert len(dashboards) >= 3, f"Expected >=3 Grafana dashboards under {grafana_dir}, got {len(dashboards)}"
    all_exprs: list[str] = []
    uids: set[str] = set()
    for p in dashboards:
        doc = json.loads(p.read_text(encoding="utf-8"))
        uid = doc.get("uid")
        panels = doc.get("panels") or []
        assert uid and uid not in uids, f"Missing or duplicate Grafana uid in {p.name}"
        assert len(panels) >= 4, f"Expected >=4 panels in {p.name}, got {len(panels)}"
        uids.add(uid)
        for panel in panels:
            for tgt in panel.get("targets") or []:
                expr = str(tgt.get("expr") or "")
                assert expr.strip(), f"Empty PromQL expr in {p.name} panel {panel.get('title')}"
                all_exprs.append(expr)
    joined = "\n".join(all_exprs)
    for required_metric in (
        "alop_sentinel_gateway_blocked_total",
        "alop_sentinel_rpc_blocked_total",
        "alop_saga_backlog",
        "alop_reconciliation_exceptions_open",
        "alop_withdraw_unknown_max_age_seconds",
        "alop_distributed_lock_fence_rejections_total",
    ):
        assert required_metric in joined, f"Grafana dashboards missing required alert metric: {required_metric}"
    print(f"[PASS] Grafana production dashboards: {len(dashboards)} valid JSONs, {len(all_exprs)} PromQL queries verified")


def check_scheduled_job_locks_and_redis_wiring() -> None:
    expected_redis_modules = {
        "alop-agreement-server",
        "alop-ap-server",
        "alop-billing-server",
        "alop-finance-server",
        "alop-iam-server",
        "alop-infra-server",
        "alop-invoice-server",
        "alop-notification-server",
        "alop-payment-server",
        "alop-reservation-server",
        "alop-tenant-server",
    }
    missing_redis_dep: list[str] = []
    for mod in sorted(expected_redis_modules):
        poms = list((ROOT / "backend").rglob(f"{mod}/pom.xml"))
        assert len(poms) == 1, f"Expected single pom.xml for {mod}, found {poms}"
        if "alop-spring-boot-starter-redis" not in poms[0].read_text(encoding="utf-8"):
            missing_redis_dep.append(mod)
    assert not missing_redis_dep, f"Services missing alop-spring-boot-starter-redis in pom.xml: {missing_redis_dep}"

    unguarded_jobs: list[str] = []
    guarded_count = 0
    for java_file in sorted((ROOT / "backend").rglob("*.java")):
        norm = str(java_file).replace("\\", "/")
        if "/src/main/" not in norm or "target" in java_file.parts:
            continue
        txt = java_file.read_text(encoding="utf-8", errors="ignore")
        if "@Scheduled" not in txt:
            continue
        if java_file.name.endswith("OutboxRelayConfiguration.java") or java_file.name.endswith("SagaConfiguration.java"):
            continue
        if "DistributedLockClient" in txt and "runIfAcquiredFenced(" in txt:
            guarded_count += 1
        else:
            unguarded_jobs.append(str(java_file.relative_to(ROOT)))
    assert not unguarded_jobs, (
        f"Unguarded multi-replica @Scheduled jobs without fenced DistributedLockClient (runIfAcquiredFenced): {unguarded_jobs}"
    )
    assert guarded_count >= 10, f"Expected >=10 fence_token-guarded @Scheduled jobs, got {guarded_count}"

    redis_lock_src = (
        ROOT
        / "backend"
        / "alop-framework"
        / "alop-spring-boot-starter-redis"
        / "src"
        / "main"
        / "java"
        / "cc"
        / "ivera"
        / "alop"
        / "framework"
        / "redis"
        / "RedisDistributedLockClient.java"
    ).read_text(encoding="utf-8")
    for required_token in (
        "FencingTokenTracker",
        "ACQUIRE_SCRIPT",
        "ADVANCE_FENCE_SCRIPT",
        "fenceSequenceKey",
        "METRIC_FENCE_REJECTIONS",
    ):
        assert required_token in redis_lock_src, (
            f"RedisDistributedLockClient missing required fence_token mechanism: {required_token}"
        )
    alerts_txt = (ROOT / "deployment/k8s/prometheus-alerts.yaml").read_text(encoding="utf-8")
    assert "AlopDistributedLockFenceRejectionDetected" in alerts_txt, (
        "prometheus-alerts.yaml missing AlopDistributedLockFenceRejectionDetected alert"
    )
    print(
        f"[PASS] Multi-replica scheduled job fence_token locks & Redis starter wiring: "
        f"{guarded_count}/{guarded_count} jobs fenced, {len(expected_redis_modules)}/{len(expected_redis_modules)} Redis POMs verified"
    )


def check_dubbo_rpc_providers_and_exemptions() -> None:
    dubbo_providers: list[str] = []
    for java_file in sorted((ROOT / "backend").rglob("*.java")):
        norm = str(java_file).replace("\\", "/")
        if "/src/main/" not in norm or "target" in java_file.parts:
            continue
        txt = java_file.read_text(encoding="utf-8", errors="ignore")
        if "@DubboService" in txt:
            dubbo_providers.append(java_file.name)
    assert len(dubbo_providers) == 18, (
        f"Expected 18 unified @DubboService providers across 16 services, got {len(dubbo_providers)}: {dubbo_providers}"
    )

    iam_yml = yaml.safe_load(
        (ROOT / "backend/alop-iam/alop-iam-server/src/main/resources/application.yml").read_text(encoding="utf-8")
    )
    iam_exempt = (((iam_yml.get("alop") or {}).get("rpc") or {}).get("security") or {}).get(
        "tenant-header-exempt-methods"
    ) or []
    assert "authorizePlatform" in iam_exempt, f"alop-iam missing authorizePlatform RPC tenant exemption: {iam_exempt}"

    tenant_yml = yaml.safe_load(
        (ROOT / "backend/alop-tenant/alop-tenant-server/src/main/resources/application.yml").read_text(
            encoding="utf-8"
        )
    )
    tenant_exempt = (((tenant_yml.get("alop") or {}).get("rpc") or {}).get("security") or {}).get(
        "tenant-header-exempt-methods"
    ) or []
    for req_method in ("batchQueryDirectory", "createSupportSession", "revokeSupportSession"):
        assert req_method in tenant_exempt, f"alop-tenant missing {req_method} RPC tenant exemption: {tenant_exempt}"
    print(
        f"[PASS] Unified Dubbo 3 Triple RPC coverage: {len(dubbo_providers)}/18 @DubboService providers & "
        f"IAM/Tenant platform RPC exemptions verified"
    )


def check_compose_stacks_and_canonical_docs() -> None:
    redis_svcs = {
        "alop-agreement",
        "alop-ap",
        "alop-billing",
        "alop-finance",
        "alop-iam",
        "alop-infra",
        "alop-invoice",
        "alop-notification",
        "alop-payment",
        "alop-reservation",
        "alop-tenant",
    }
    for rel in ("deployment/docker-compose/docker-compose.local.yml", "deployment/docker-compose/docker-compose.full.yml"):
        doc = yaml.safe_load((ROOT / rel).read_text(encoding="utf-8"))
        services = doc.get("services") or {}
        assert len(services) == 32, f"{rel} expected 32 services, got {len(services)}"
        for svc in sorted(redis_svcs):
            env = (services.get(svc) or {}).get("environment") or {}
            assert env.get("SPRING_DATA_REDIS_HOST") == "redis", f"{rel} {svc} missing SPRING_DATA_REDIS_HOST=redis"
        for svc, cfg in services.items():
            if svc.startswith("alop-") and svc not in ("alop-admin-web", "alop-miniapp-h5"):
                env = cfg.get("environment") or {}
                assert "ALOP_INTERNAL_AUTH_TOKEN" in env, f"{rel} {svc} missing ALOP_INTERNAL_AUTH_TOKEN"

    required_docs = (
        "docs/README.md",
        "docs/architecture/README.md",
        "docs/development/implementation/README.md",
        "docs/project-management/PROGRESS.md",
    )
    for rel in required_docs:
        p = ROOT / rel
        assert p.is_file() and p.stat().st_size > 200, f"Missing or empty canonical doc referenced by AGENTS.md: {rel}"
    print("[PASS] Compose 32-container stacks (local & full, 11/11 Redis, 22/22 internal tokens) & 4/4 canonical docs verified")


def main() -> int:
    check_frozen_spec()
    check_k8s_manifests()
    check_compose_stacks_and_canonical_docs()
    check_scheduled_job_locks_and_redis_wiring()
    check_dubbo_rpc_providers_and_exemptions()
    check_nacos_rules_dry_run()
    check_grafana_dashboards()
    check_frontend_imports()
    check_backend_mapper_safety()
    check_rbac_permission_seeding()
    print("\nGO_LIVE_GATE: ALL CHECKS PASSED")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
