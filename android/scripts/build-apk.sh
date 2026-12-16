#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ANDROID_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
REPO_ROOT="$(cd "$ANDROID_DIR/.." && pwd)"
DIST_DIR="$REPO_ROOT/dist"
APK_SOURCE="$ANDROID_DIR/app/build/outputs/apk/debug/app-debug.apk"
APK_DEST="$DIST_DIR/myMind.apk"

export JAVA_HOME="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"

if [[ ! -d "$JAVA_HOME" ]]; then
    echo "ERROR: JAVA_HOME not found at $JAVA_HOME" >&2
    exit 1
fi

if [[ ! -d "$ANDROID_HOME" ]]; then
    echo "ERROR: ANDROID_HOME not found at $ANDROID_HOME" >&2
    exit 1
fi

find_apkanalyzer() {
    local candidate="$ANDROID_HOME/cmdline-tools/latest/bin/apkanalyzer"
    if [[ -x "$candidate" ]]; then
        echo "$candidate"
        return 0
    fi

    for match in "$ANDROID_HOME"/cmdline-tools/*/bin/apkanalyzer; do
        if [[ -x "$match" ]]; then
            echo "$match"
            return 0
        fi
    done

    return 1
}

APKANALYZER="$(find_apkanalyzer || true)"
if [[ -z "$APKANALYZER" ]]; then
    echo "ERROR: apkanalyzer not found under $ANDROID_HOME/cmdline-tools" >&2
    exit 1
fi

echo "Running Android unit tests and assembling debug APK..."
"$ANDROID_DIR/gradlew" -p "$ANDROID_DIR" testDebugUnitTest assembleDebug

if [[ ! -s "$APK_SOURCE" ]]; then
    echo "ERROR: Expected APK not found or empty at $APK_SOURCE" >&2
    exit 1
fi

echo "Verifying APK manifest and bundled assets with apkanalyzer..."
MANIFEST_XML="$("$APKANALYZER" manifest print "$APK_SOURCE" 2>/dev/null)"
APK_FILES="$("$APKANALYZER" files list "$APK_SOURCE" 2>/dev/null)"

python3 - "$MANIFEST_XML" "$APK_FILES" <<'PY'
import re
import sys
import xml.etree.ElementTree as ET

manifest_xml = sys.argv[1]
apk_files_raw = sys.argv[2]

ANDROID_NS = "{http://schemas.android.com/apk/res/android}"
root = ET.fromstring(manifest_xml)

package_name = root.attrib.get("package")
if package_name != "com.mymind.app":
    raise SystemExit(f"ERROR: Expected package com.mymind.app, got {package_name!r}")

declared_permissions = {
    elem.attrib.get(f"{ANDROID_NS}name")
    for elem in root.findall("uses-permission")
}
required_permissions = {
    "android.permission.INTERNET",
    "android.permission.CAMERA",
    "android.permission.SET_WALLPAPER",
}
missing_permissions = sorted(required_permissions - declared_permissions)
if missing_permissions:
    raise SystemExit(f"ERROR: Missing manifest permissions: {', '.join(missing_permissions)}")

app = root.find("application")
if app is None:
    raise SystemExit("ERROR: <application> element missing from manifest")

activities = {
    elem.attrib.get(f"{ANDROID_NS}name")
    for elem in app.findall("activity")
}
if "com.mymind.app.ui.MainActivity" not in activities:
    raise SystemExit("ERROR: Manifest missing MainActivity registration")

wallpaper_service = None
for service in app.findall("service"):
    if service.attrib.get(f"{ANDROID_NS}name") == "com.mymind.app.wallpaper.MyMindWallpaperService":
        wallpaper_service = service
        break

if wallpaper_service is None:
    raise SystemExit("ERROR: Manifest missing MyMindWallpaperService registration")

service_perm = wallpaper_service.attrib.get(f"{ANDROID_NS}permission")
if service_perm != "android.permission.BIND_WALLPAPER":
    raise SystemExit(
        f"ERROR: MyMindWallpaperService must declare android.permission.BIND_WALLPAPER, got {service_perm!r}"
    )

file_lines = [line.strip() for line in apk_files_raw.splitlines() if line.strip()]
if not any(re.search(r"(^|/)res/font/lora_regular\.ttf$", line) for line in file_lines):
    raise SystemExit("ERROR: Bundled font res/font/lora_regular.ttf not found in APK")
PY

mkdir -p "$DIST_DIR"
cp "$APK_SOURCE" "$APK_DEST"

SIZE_BYTES="$(stat -f%z "$APK_DEST")"
SIZE_HUMAN="$(du -h "$APK_DEST" | awk '{print $1}')"

echo "Verified APK copied to $APK_DEST ($SIZE_HUMAN / $SIZE_BYTES bytes)."
echo "  - Package: com.mymind.app"
echo "  - Permissions: INTERNET, CAMERA, SET_WALLPAPER"
echo "  - Components: MainActivity, MyMindWallpaperService (BIND_WALLPAPER)"
echo "  - Bundled font: res/font/lora_regular.ttf"
