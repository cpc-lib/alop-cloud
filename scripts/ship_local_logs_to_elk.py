#!/usr/bin/env python3
"""Ship JSON stdout logs from running ALOP local Docker containers into local Elasticsearch
and ensure the Kibana Data View (alop-logs-*) exists for instant Discover visibility."""

from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import json
import subprocess
import time
import urllib.error
import urllib.request


ES_URL = "http://127.0.0.1:19200"
KIBANA_URL = "http://127.0.0.1:5601"


def http_json(url: str, method: str = "GET", payload=None, headers: dict[str, str] | None = None):
    hdrs = dict(headers or {})
    body = None
    if payload is not None:
        body = payload if isinstance(payload, bytes) else json.dumps(payload).encode("utf-8")
        hdrs.setdefault("Content-Type", "application/json")
    req = urllib.request.Request(url, data=body, headers=hdrs, method=method)
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            raw = resp.read().decode("utf-8", errors="replace")
            return resp.status, (json.loads(raw) if raw.strip() else {})
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", errors="replace")
        return e.code, raw


def ensure_kibana_data_view() -> str:
    hdrs = {"kbn-xsrf": "true", "Content-Type": "application/json"}
    code, existing = http_json(f"{KIBANA_URL}/api/data_views", headers=hdrs)
    if code == 200 and isinstance(existing, dict):
        for dv in existing.get("data_view", []):
            if dv.get("title") == "alop-logs-*":
                dv_id = dv["id"]
                http_json(
                    f"{KIBANA_URL}/api/data_views/default",
                    method="POST",
                    payload={"data_view_id": dv_id, "force": True},
                    headers=hdrs,
                )
                return dv_id

    code, created = http_json(
        f"{KIBANA_URL}/api/data_views/data_view",
        method="POST",
        payload={
            "data_view": {
                "id": "alop-logs-default",
                "title": "alop-logs-*",
                "name": "ALOP Cloud Logs",
                "timeFieldName": "@timestamp",
            },
            "override": True,
        },
        headers=hdrs,
    )
    if code not in (200, 201):
        raise RuntimeError(f"Failed to create Kibana Data View: {code} {created}")
    dv_id = created["data_view"]["id"]
    http_json(
        f"{KIBANA_URL}/api/data_views/default",
        method="POST",
        payload={"data_view_id": dv_id, "force": True},
        headers=hdrs,
    )
    return dv_id


def parse_json_line(line: str) -> dict | None:
    s = line.strip()
    if not (s.startswith("{") and s.endswith("}")):
        return None
    try:
        doc = json.loads(s)
    except json.JSONDecodeError:
        try:
            doc = json.loads(s.replace('\\"', '"'))
        except json.JSONDecodeError:
            return None
    if not isinstance(doc, dict) or "timestamp" not in doc:
        return None
    doc["@timestamp"] = doc.pop("timestamp")
    if "message" in doc:
        doc["logMessage"] = doc.pop("message")
    # Remove empty HTTP fields and coerce numeric httpStatus / durationMs so ES integer/long mappings succeed
    for key in ("httpMethod", "httpPath", "httpQuery", "httpStatus", "durationMs", "requestBody", "responseBody"):
        val = doc.get(key)
        if val is None or val == "":
            doc.pop(key, None)
        elif key in ("httpStatus", "durationMs"):
            try:
                doc[key] = int(val)
            except (ValueError, TypeError):
                doc.pop(key, None)
    return doc


def list_alop_containers(prefix: str) -> list[str]:
    out = subprocess.check_output(
        ["docker", "ps", "--filter", f"name={prefix}", "--format", "{{.Names}}"],
        text=True,
    )
    return [n.strip() for n in out.splitlines() if n.strip()]


def ship_once(prefix: str, since: str | None = None) -> int:
    containers = list_alop_containers(prefix)
    bulk_lines: list[str] = []
    today = dt.datetime.now(dt.timezone.utc).strftime("%Y.%m.%d")

    for name in containers:
        cmd = ["docker", "logs"]
        if since:
            cmd += ["--since", since]
        cmd.append(name)
        proc = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace")
        combined = (proc.stdout or "") + "\n" + (proc.stderr or "")
        for idx, line in enumerate(combined.splitlines()):
            doc = parse_json_line(line)
            if not doc:
                continue
            doc.setdefault("container", name)
            env = doc.get("env") or "local"
            index_name = f"alop-logs-{env}-{today}"
            doc_id = hashlib.sha256(f"{name}|{doc.get('@timestamp')}|{idx}|{doc.get('logMessage','')}".encode("utf-8")).hexdigest()[:32]
            bulk_lines.append(json.dumps({"index": {"_index": index_name, "_id": doc_id}}))
            bulk_lines.append(json.dumps(doc, ensure_ascii=False))

    if not bulk_lines:
        return 0

    payload = ("\n".join(bulk_lines) + "\n").encode("utf-8")
    code, resp = http_json(
        f"{ES_URL}/_bulk?refresh=true",
        method="POST",
        payload=payload,
        headers={"Content-Type": "application/x-ndjson"},
    )
    if code not in (200, 201):
        raise RuntimeError(f"Elasticsearch bulk failed: {code} {resp}")
    return len(bulk_lines) // 2


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--prefix", default="alop-local-e2e-alop-", help="Docker container name prefix")
    parser.add_argument("--follow", action="store_true", help="Continuously ship logs every 5 seconds")
    args = parser.parse_args()

    dv_id = ensure_kibana_data_view()
    count = ship_once(args.prefix)
    print(f"[ELK] Kibana Data View ready (id={dv_id}, pattern=alop-logs-*) | indexed {count} structured log events")
    if args.follow:
        while True:
            time.sleep(5)
            n = ship_once(args.prefix, since="10s")
            if n:
                print(f"[ELK] shipped {n} recent events")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
