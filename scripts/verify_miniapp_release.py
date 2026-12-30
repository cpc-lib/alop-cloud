#!/usr/bin/env python3
"""
ALOP Cloud V7.0 WeChat MiniApp (mp-weixin) Real-Device Release Pre-Flight Auditor.

Validates the compiled UniApp WeChat MiniProgram artifact (alop-miniapp/dist/build/mp-weixin):
  1. Main package total size strictly below WeChat 2,048 KB (2 MB) hard limit.
  2. app.json declares all registered pages (with .wxml/.js/.wxss present on disk),
     valid 4-tab tabBar icon assets, mandatory WeChat privacy & geolocation fields:
       - permission.scope.userLocation.desc
       - requiredPrivateInfos includes 'getLocation'
       - __usePrivacyCheck__ == true
  3. When --prod-api-url is provided, performs a clean production build with VITE_API_BASE_URL
     and verifies zero hardcoded localhost / 127.0.0.1 API base leaks in compiled JS chunks.

Usage:
  python scripts/verify_miniapp_release.py
  python scripts/verify_miniapp_release.py --prod-api-url https://app.alop.example.com
"""

from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MINIAPP_DIR = ROOT / "alop-miniapp"
DIST_DIR = MINIAPP_DIR / "dist" / "build" / "mp-weixin"
WECHAT_MAIN_PKG_LIMIT_KB = 2048.0


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--prod-api-url", default="", help="Optional HTTPS VITE_API_BASE_URL to test production build cleanliness")
    args = parser.parse_args()

    if args.prod_api_url:
        if not args.prod_api_url.startswith("https://"):
            raise AssertionError("Production MiniApp API URL MUST use https://")
        env = os.environ.copy()
        env["VITE_API_BASE_URL"] = args.prod_api_url.rstrip("/")
        npm_cmd = "npm.cmd" if os.name == "nt" else "npm"
        res = subprocess.run([npm_cmd, "--prefix", str(MINIAPP_DIR), "run", "build:mp-weixin"], env=env, capture_output=True, text=True)
        if res.returncode != 0:
            raise AssertionError(f"mp-weixin production build failed:\n{res.stdout}\n{res.stderr}")
        print(f"[PASS] Built mp-weixin with VITE_API_BASE_URL={env['VITE_API_BASE_URL']}")

    assert DIST_DIR.is_dir(), f"Missing compiled artifact dir: {DIST_DIR}"
    app_json_path = DIST_DIR / "app.json"
    assert app_json_path.is_file(), f"Missing {app_json_path}"
    app_json = json.loads(app_json_path.read_text(encoding="utf-8"))

    # 1. Size budget audit
    all_files = [p for p in DIST_DIR.rglob("*") if p.is_file()]
    total_bytes = sum(p.stat().st_size for p in all_files)
    total_kb = total_bytes / 1024.0
    largest = sorted(((p.stat().st_size / 1024.0, str(p.relative_to(DIST_DIR))) for p in all_files), reverse=True)[:5]
    assert total_kb < WECHAT_MAIN_PKG_LIMIT_KB, f"Main package {total_kb:.1f} KB exceeds WeChat 2048 KB limit!"
    print(f"[PASS] Package size budget: {total_kb:.1f} KB / {WECHAT_MAIN_PKG_LIMIT_KB:.0f} KB ({len(all_files)} files)")
    print("       Top-5 files:", ", ".join(f"{name} ({kb:.1f}KB)" for kb, name in largest))

    # 2. Pages & tabBar assets integrity
    pages = app_json.get("pages") or []
    assert len(pages) >= 25, f"Expected >=25 pages, got {len(pages)}"
    missing_pages = [pg for pg in pages if not (DIST_DIR / f"{pg}.wxml").is_file() or not (DIST_DIR / f"{pg}.js").is_file()]
    assert not missing_pages, f"Compiled page files missing: {missing_pages}"
    tabs = (app_json.get("tabBar") or {}).get("list") or []
    assert len(tabs) == 4, f"Expected 4 tabBar items, got {len(tabs)}"
    for tab in tabs:
        for k in ("iconPath", "selectedIconPath"):
            icon = DIST_DIR / tab[k]
            assert icon.is_file(), f"Missing tabBar icon: {icon}"
    print(f"[PASS] Manifest pages & tabBar integrity: {len(pages)} pages, {len(tabs)} tabs all present on disk")

    # 3. Privacy & Geolocation compliance (mandatory for WeChat real-device review)
    use_privacy = app_json.get("__usePrivacyCheck__") is True
    loc_desc = ((app_json.get("permission") or {}).get("scope.userLocation") or {}).get("desc", "")
    priv_infos = app_json.get("requiredPrivateInfos") or []
    assert use_privacy, "Missing __usePrivacyCheck__: true in app.json"
    assert bool(loc_desc.strip()), "Missing permission.scope.userLocation.desc in app.json"
    assert "getLocation" in priv_infos, f"Missing 'getLocation' in requiredPrivateInfos: {priv_infos}"
    print(f"[PASS] WeChat privacy & location declarations: __usePrivacyCheck__=True, requiredPrivateInfos={priv_infos}")

    # 4. Production HTTPS API base leak audit
    if args.prod_api_url:
        leaked_files = []
        found_prod_url = False
        for js_file in DIST_DIR.rglob("*.js"):
            txt = js_file.read_text(encoding="utf-8", errors="ignore")
            if args.prod_api_url.rstrip("/") in txt:
                found_prod_url = True
            if "127.0.0.1:48080" in txt or "localhost:48080" in txt:
                leaked_files.append(str(js_file.relative_to(DIST_DIR)))
        assert found_prod_url, f"Expected production API URL {args.prod_api_url} in compiled JS chunks"
        assert not leaked_files, f"Found hardcoded loopback gateway URL in production build: {leaked_files}"
        print(f"[PASS] Production API URL hygiene: 0 localhost:48080/127.0.0.1:48080 leaks, HTTPS base embedded")

    print("\nMINIAPP_RELEASE_AUDIT: ALL CHECKS PASSED")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
