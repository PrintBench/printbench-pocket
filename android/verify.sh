#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

./gradlew testDebugUnitTest testReleaseUnitTest lintDebug lintRelease assembleDebug assembleRelease

# Catch accidental packaging of the offline workshop, even if a source set moves.
python3 - <<'PY'
import json
import os
from pathlib import Path
from zipfile import ZipFile

root = Path("app/build/outputs/apk")
for variant, name in [("debug", "app-debug.apk"), ("release", "app-release-unsigned.apk")]:
    with ZipFile(root / variant / name) as apk:
        gallery = {f"assets/{item}.png" for item in ("Bowl", "Gear", "Knot", "Pendant", "Planter", "Shade", "Tower", "Vase")}
        present = gallery.intersection(apk.namelist())
        workshop = any(b"Lcom/owlmedia/printbench/Workshop;" in apk.read(entry)
                       for entry in apk.namelist() if entry.endswith(".dex"))
        if variant == "debug" and (present != gallery or not workshop):
            raise SystemExit("Debug must include the complete demo workshop")
        if variant == "release" and (present or workshop):
            raise SystemExit("Release contains debug data")

tag = os.environ.get("ANDROID_RELEASE_TAG")
if tag:
    metadata = json.loads((root / "release/output-metadata.json").read_text())
    expected = "android-v" + metadata["elements"][0]["versionName"]
    if tag != expected:
        raise SystemExit(f"Expected {expected}, received {tag}")
PY
