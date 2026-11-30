#!/usr/bin/env python3
"""Generate release metadata from a signed APK (item 6-4).

Until code50 the fields of releases/manifest.json (version, size, hashes,
previous release) were maintained by hand across the repo and the ops
repository, and they drifted (the signing ledger still marks code35-50 as
device-unverified). This script derives every mechanical field from the
signed APK itself:

  * version / versionCode / minSdk / targetSdk - aapt2 dump badging
  * size / sha256                               - the APK file
  * certificateSha256                           - apksigner verify --print-certs
  * file                                        - aruno-result-<version>.apk
  * previousRelease                             - the outgoing manifest core

It rewrites releases/manifest.json in place (human-written fields such as
"changes" are preserved unless --changes-json supplies a replacement) and
writes a standalone release record to releases/records/ for the ops-side
signing/publication flow to consume.

Usage:
  ANDROID_BUILD_TOOLS=<dir> python3 scripts/release-metadata.py SIGNED.apk \
      [--changes-json notes.json] [--source-commit SHA] \
      [--signing-run-id N] [--test-run-id N]
"""
import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CORE_KEYS = ("applicationId", "version", "versionCode", "file", "size", "sha256", "certificateSha256")


def badging(aapt2, apk):
    out = subprocess.run([aapt2, "dump", "badging", str(apk)],
                         check=True, capture_output=True, text=True).stdout
    first = out.splitlines()[0]
    fields = dict(re.findall(r"(\w+)='([^']*)'", first))
    sdk = dict(re.findall(r"(\w+)='([^']*)'", out.splitlines()[1])) if len(out.splitlines()) > 1 else {}
    return fields, sdk


def certificate_sha256(apksigner, apk):
    out = subprocess.run(["java", "-jar", apksigner, "verify", "--print-certs", str(apk)],
                         check=True, capture_output=True, text=True).stdout
    m = re.search(r"certificate SHA-256 digest:\s*([0-9a-f]+)", out)
    if not m:
        raise SystemExit("certificate digest not found in apksigner output")
    return m.group(1)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("apk")
    ap.add_argument("--manifest", default=str(ROOT / "releases/manifest.json"))
    ap.add_argument("--records-dir", default=str(ROOT / "releases/records"))
    ap.add_argument("--changes-json")
    ap.add_argument("--source-commit")
    ap.add_argument("--signing-run-id", type=int)
    ap.add_argument("--test-run-id", type=int)
    args = ap.parse_args()

    tools = os.environ.get("ANDROID_BUILD_TOOLS")
    if not tools:
        raise SystemExit("Set ANDROID_BUILD_TOOLS to the SDK build-tools directory")
    aapt2 = str(Path(tools) / "aapt2")
    apksigner = str(Path(tools) / "lib/apksigner.jar")

    apk = Path(args.apk)
    data = apk.read_bytes()
    fields, sdk = badging(aapt2, apk)
    version = fields["versionName"]
    core = {
        "applicationId": fields["name"],
        "version": version,
        "versionCode": int(fields["versionCode"]),
        "file": f"aruno-result-{version}.apk",
        "size": len(data),
        "sha256": hashlib.sha256(data).hexdigest(),
        "certificateSha256": certificate_sha256(apksigner, apk),
    }

    manifest_path = Path(args.manifest)
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    previous = {k: manifest[k] for k in CORE_KEYS if k in manifest}
    manifest.update(core)
    manifest["minSdk"] = int(sdk.get("sdkVersion", manifest.get("minSdk", 26)))
    manifest["targetSdk"] = int(sdk.get("targetSdkVersion", manifest.get("targetSdk", 35)))
    manifest["previousRelease"] = previous
    if args.changes_json:
        manifest["changes"] = json.loads(Path(args.changes_json).read_text(encoding="utf-8"))
    else:
        print("notice: 'changes' carried over from the previous release; pass --changes-json to replace", file=sys.stderr)
    if args.source_commit:
        manifest["sourceCommit"] = args.source_commit
    if args.signing_run_id:
        manifest["signingRunId"] = args.signing_run_id
    if args.test_run_id:
        manifest["softwareTestRunId"] = args.test_run_id
    manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    records = Path(args.records_dir)
    records.mkdir(parents=True, exist_ok=True)
    record = dict(core)
    record["minSdk"] = manifest["minSdk"]
    record["targetSdk"] = manifest["targetSdk"]
    if args.source_commit:
        record["sourceCommit"] = args.source_commit
    if args.signing_run_id:
        record["signingRunId"] = args.signing_run_id
    if args.test_run_id:
        record["softwareTestRunId"] = args.test_run_id
    out = records / f"aruno-result-code{core['versionCode']}-release.json"
    out.write_text(json.dumps(record, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"updated {manifest_path}")
    print(f"wrote {out}")


if __name__ == "__main__":
    main()
