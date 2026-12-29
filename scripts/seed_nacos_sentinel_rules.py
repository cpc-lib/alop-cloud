#!/usr/bin/env python3
"""
Publish non-secret Sentinel JSON governance rules from deployment/nacos/sentinel-rules/*.json
into Nacos Config under group ALOP_SENTINEL_GROUP.

Security invariant (spec/alop-v7.0/09-operations/deployment.md):
  Secrets, passwords, tokens, and private keys MUST NEVER be stored in Nacos.
  This script validates JSON syntax and rejects any payload containing secret-like keys.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RULES_DIR = ROOT / "deployment" / "nacos" / "sentinel-rules"
FORBIDDEN_PATTERNS = re.compile(
    r"(password|secret|private[_-]?key|access[_-]?token|auth[_-]?token|keystore|truststore)",
    re.IGNORECASE,
)


def validate_rule_file(path: Path) -> str:
    raw = path.read_text(encoding="utf-8")
    if FORBIDDEN_PATTERNS.search(raw):
        raise ValueError(f"Refusing to publish {path.name}: forbidden secret-like token detected")
    parsed = json.loads(raw)
    if not isinstance(parsed, list):
        raise ValueError(f"Sentinel rule file {path.name} must contain a JSON array")
    return json.dumps(parsed, ensure_ascii=False, indent=2)


def ensure_namespace(nacos_url: str, namespace: str, access_token: str = "") -> None:
    if not namespace or namespace == "public":
        return
    base = nacos_url.rstrip("/")
    qs = f"?{urllib.parse.urlencode({'accessToken': access_token})}" if access_token else ""
    try:
        with urllib.request.urlopen(f"{base}/nacos/v1/console/namespaces{qs}", timeout=10) as resp:
            data = json.loads(resp.read().decode("utf-8")).get("data") or []
            if any(str(ns.get("namespace", "")) == namespace for ns in data):
                return
    except Exception:
        pass
    body = urllib.parse.urlencode({
        "customNamespaceId": namespace,
        "namespaceName": namespace,
        "namespaceDesc": "ALOP Cloud Governance Namespace",
    }).encode("utf-8")
    req = urllib.request.Request(
        f"{base}/nacos/v1/console/namespaces{qs}",
        data=body,
        headers={"Content-Type": "application/x-www-form-urlencoded"},
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=10) as resp:
        res = resp.read().decode("utf-8").strip()
        if resp.status != 200 or res.lower() != "true":
            raise RuntimeError(f"Failed to create Nacos namespace {namespace}: HTTP {resp.status} body={res!r}")
    print(f"[NAMESPACE] Created Nacos namespace '{namespace}'")


def publish_config(
    nacos_url: str,
    data_id: str,
    group: str,
    content: str,
    namespace: str = "",
    access_token: str = "",
) -> None:
    base = nacos_url.rstrip("/")
    query = {}
    if access_token:
        query["accessToken"] = access_token
    qs = f"?{urllib.parse.urlencode(query)}" if query else ""
    url = f"{base}/nacos/v1/cs/configs{qs}"
    payload = {
        "dataId": data_id,
        "group": group,
        "content": content,
        "type": "json",
    }
    if namespace and namespace != "public":
        payload["tenant"] = namespace
    body = urllib.parse.urlencode(payload).encode("utf-8")
    req = urllib.request.Request(
        url,
        data=body,
        headers={"Content-Type": "application/x-www-form-urlencoded"},
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=10) as resp:
        res = resp.read().decode("utf-8").strip()
        if resp.status != 200 or res.lower() != "true":
            raise RuntimeError(f"Nacos rejected {data_id}: HTTP {resp.status} body={res!r}")


def main() -> int:
    parser = argparse.ArgumentParser(description="Seed non-secret Sentinel JSON rules into Nacos")
    parser.add_argument("--nacos-url", default="http://127.0.0.1:8848", help="Nacos base URL")
    parser.add_argument("--group", default="ALOP_SENTINEL_GROUP", help="Nacos config group")
    parser.add_argument("--namespace", default="alop", help="Nacos namespace ID (default: alop)")
    parser.add_argument("--access-token", default="", help="Optional Nacos auth accessToken")
    parser.add_argument("--dry-run", action="store_true", help="Validate rule files without calling Nacos")
    args = parser.parse_args()

    files = sorted(RULES_DIR.glob("*.json"))
    if not files:
        print(f"[ERROR] No JSON rule files found in {RULES_DIR}", file=sys.stderr)
        return 1

    if not args.dry_run:
        ensure_namespace(args.nacos_url, args.namespace, access_token=args.access_token)

    for path in files:
        data_id = path.stem
        content = validate_rule_file(path)
        if args.dry_run:
            print(f"[DRY-RUN OK] dataId={data_id} group={args.group} namespace={args.namespace} rules={len(json.loads(content))}")
        else:
            publish_config(
                args.nacos_url, data_id, args.group, content,
                namespace=args.namespace, access_token=args.access_token,
            )
            print(f"[PUBLISHED] dataId={data_id} group={args.group} namespace={args.namespace} rules={len(json.loads(content))}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
