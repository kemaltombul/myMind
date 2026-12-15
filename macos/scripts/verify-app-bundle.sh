#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
MACOS_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
REPO_ROOT="$(cd "$MACOS_DIR/.." && pwd)"
APP_DIR="$REPO_ROOT/dist/myMind.app"
EXECUTABLE_PATH="$APP_DIR/Contents/MacOS/MyMindApp"
INFO_PLIST="$APP_DIR/Contents/Info.plist"
RESOURCES_DIR="$APP_DIR/Contents/Resources"

fail() {
    echo "FAIL: $1" >&2
    exit 1
}

echo "Verifying app bundle at: $APP_DIR"

[[ -d "$APP_DIR" ]] || fail "Bundle does not exist: $APP_DIR"
[[ -x "$EXECUTABLE_PATH" ]] || fail "Executable missing or not executable: $EXECUTABLE_PATH"
[[ -f "$INFO_PLIST" ]] || fail "Info.plist missing: $INFO_PLIST"

lsui_element="$(plutil -extract LSUIElement raw -o - "$INFO_PLIST" 2>/dev/null || true)"
[[ "$lsui_element" == "true" || "$lsui_element" == "1" ]] || fail "Info.plist LSUIElement must be true (got: '$lsui_element')"

bundle_id="$(plutil -extract CFBundleIdentifier raw -o - "$INFO_PLIST" 2>/dev/null || true)"
[[ "$bundle_id" == "com.mymind.app" ]] || fail "Info.plist CFBundleIdentifier must be com.mymind.app (got: '$bundle_id')"

bundle_exec="$(plutil -extract CFBundleExecutable raw -o - "$INFO_PLIST" 2>/dev/null || true)"
[[ "$bundle_exec" == "MyMindApp" ]] || fail "Info.plist CFBundleExecutable must be MyMindApp (got: '$bundle_exec')"

min_os="$(plutil -extract LSMinimumSystemVersion raw -o - "$INFO_PLIST" 2>/dev/null || true)"
[[ "$min_os" == "14.0" ]] || fail "Info.plist LSMinimumSystemVersion must be 14.0 (got: '$min_os')"

icon_name="$(plutil -extract CFBundleIconFile raw -o - "$INFO_PLIST" 2>/dev/null || true)"
[[ -n "$icon_name" ]] || fail "Info.plist CFBundleIconFile is missing"
if [[ "$icon_name" == *.icns ]]; then
    icon_file="$RESOURCES_DIR/$icon_name"
else
    icon_file="$RESOURCES_DIR/$icon_name.icns"
fi
[[ -s "$icon_file" ]] || fail "App icon .icns file missing or empty: $icon_file"

resource_bundle="$RESOURCES_DIR/myMind_MyMindCore.bundle"
[[ -d "$resource_bundle" ]] || fail "MyMindCore resource bundle missing: $resource_bundle"

font_path="$(find "$RESOURCES_DIR" -name "Lora-Regular.ttf" -type f | head -n 1 || true)"
[[ -n "$font_path" && -s "$font_path" ]] || fail "Lora-Regular.ttf missing inside $RESOURCES_DIR"

echo "Checking code signature..."
codesign --verify --deep --strict --verbose=2 "$APP_DIR" || fail "codesign verification failed"

echo "Checking packaged resource lookup and font rendering from dist/myMind.app..."
"$EXECUTABLE_PATH" --verify-resources || fail "Packaged binary failed to resolve Bundle.module / Lora-Regular.ttf"

echo "Running MyMindCoreTests..."
swift test --package-path "$MACOS_DIR"

echo "PASS: dist/myMind.app and MyMindCoreTests verified."
