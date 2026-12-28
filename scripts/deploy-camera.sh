#!/usr/bin/env bash
set -euo pipefail

repo_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
camera="${1:?Usage: bash scripts/deploy-camera.sh <camera address>}:5555"
apk="$repo_dir/app/build/outputs/apk/debug/stg-uploader-2.0-camera-test.apk"
adb_bin="$repo_dir/.tools/android-sdk/platform-tools/adb"

if [[ ! -x "$adb_bin" ]]; then
    adb_bin="$(command -v adb)" || { echo 'ADB not found. Install Android platform-tools.' >&2; exit 1; }
fi
if [[ ! -f "$apk" ]]; then
    echo "Camera test APK not found: $apk" >&2
    echo 'Build the separate camera test APK before deploying.' >&2
    exit 1
fi

"$adb_bin" connect "$camera"
"$adb_bin" -s "$camera" get-state
"$adb_bin" -s "$camera" install -r "$apk"
"$adb_bin" -s "$camera" shell am start -n \
    io.github.nzzlinh.photos.v2/org.bostwickenator.googlephotos.MainActivity
