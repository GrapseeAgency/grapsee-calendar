#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
: "${ANDROID_HOME:?Existing Android SDK required}"
test -f "$ANDROID_HOME/platforms/android-35/android.jar"
apk="${1:?APK path required}"
test -s "$apk"
# Use only an already installed SDK tool. Never use a PATH shadow or install
# packages/accept terms. The fast APK workflow supplies its same verified aapt.
sdk_tools="$(realpath "$ANDROID_HOME/build-tools")"
if [[ $# -gt 1 ]]; then
  aapt="$(realpath "$2")"
else
  build_tools="$(find "$sdk_tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1)"
  test -n "$build_tools"
  aapt="$(realpath "$build_tools/aapt")"
fi
[[ "$aapt" == "$sdk_tools/"*/aapt ]]
test -x "$aapt"
report="$(mktemp)"
xmltree="$(mktemp)"
trap 'rm -f "$report" "$xmltree"' EXIT
"$aapt" dump permissions "$apk" > "$report"
"$aapt" dump xmltree "$apk" AndroidManifest.xml > "$xmltree"
python3 scripts/ci/gate.py android-permissions "$report" "$xmltree"
