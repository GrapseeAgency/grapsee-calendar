#!/usr/bin/env bash
set -euo pipefail
if ! command -v xcodebuild >/dev/null || ! command -v xcrun >/dev/null; then
  echo "Xcode with an iOS Simulator runtime is required." >&2
  exit 1
fi
root="$(cd "$(dirname "$0")/../.." && pwd)"
temp="$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/calendar-ci.XXXXXX")"
xcodebuild -version
xcrun simctl list devices available --json >"$temp/devices.json"
udid="$(python3 "$root/scripts/ci/gate.py" device "$temp/devices.json")"
dest="platform=iOS Simulator,id=$udid"
xcrun simctl bootstatus "$udid" -b
xcrun simctl ui "$udid" appearance light
xcrun simctl status_bar "$udid" override --time 9:41 --dataNetwork wifi --wifiMode active --wifiBars 3 \
  --cellularMode active --cellularBars 4 --batteryLevel 100
xcodebuild -project "$root/ios/GrapseeCalendar.xcodeproj" -scheme GrapseeCalendar \
  -configuration Debug -destination "$dest" -derivedDataPath "$temp/app-build" \
  CODE_SIGNING_ALLOWED=NO build
app="$temp/app-build/Build/Products/Debug-iphonesimulator/GrapseeCalendar.app"
test -x "$app/GrapseeCalendar"
xcrun simctl install "$udid" "$app"
xcrun simctl launch "$udid" com.grapsee.calendar

# Isolate the unchanged Swift package so xcodebuild does not select its sibling
# .xcodeproj. This is separate from the app's XCUITest suite below.
mkdir "$temp/pkg"
cp -R "$root/ios/CalendarCore" "$root/ios/CoreTests" "$root/ios/Package.swift" "$temp/pkg/"
cd "$temp/pkg"
xcodebuild -list -json >"$temp/schemes.json"
scheme="$(python3 "$root/scripts/ci/gate.py" scheme "$temp/schemes.json")"
xcodebuild -scheme "$scheme" -destination "$dest" -configuration Debug \
  -parallel-testing-enabled NO -derivedDataPath "$temp/core-build" \
  -resultBundlePath "$temp/core.xcresult" CODE_SIGNING_ALLOWED=NO test
xcrun xcresulttool get test-results summary --path "$temp/core.xcresult" >"$temp/summary.json"
python3 "$root/scripts/ci/gate.py" ios "$temp/summary.json"

ui_status=0
xcodebuild -project "$root/ios/GrapseeCalendar.xcodeproj" -scheme GrapseeCalendar \
  -configuration Debug -destination "$dest" -derivedDataPath "$temp/app-build" \
  -parallel-testing-enabled NO -only-testing:GrapseeCalendarUITests/CalendarJourneyUITests \
  -resultBundlePath "$temp/ui.xcresult" CODE_SIGNING_ALLOWED=NO test || ui_status=$?
if (( ui_status != 0 )); then
  echo "iOS UI suite reported exit $ui_status; checking the independent Home capture."
fi

# Export the deliberate synthetic fixture only. Never upload the XCUITest bundle
# or the private source image; XCTest can also generate unrelated attachments.
visual="${CALENDAR_VISUAL_DIR:-$temp/visual}"
mkdir -p "$visual"
xcrun xcresulttool get test-results tests --path "$temp/ui.xcresult" > "$temp/ui-tree.json"
capture_id="$(python3 "$root/scripts/ci/screen_receipt.py" ios-test-id "$temp/ui-tree.json")"
xcrun xcresulttool export attachments --path "$temp/ui.xcresult" --test-id "$capture_id" --output-path "$temp/attachments"
python3 "$root/scripts/ci/screen_receipt.py" ios-attachment "$temp/attachments" "$visual/ios-home.png"
device="$(python3 - "$temp/devices.json" "$udid" <<'PY2'
import json, sys
devices = json.load(open(sys.argv[1]))["devices"]
print(next(d["name"] + " / " + runtime for runtime, group in devices.items()
           for d in group if d["udid"].upper() == sys.argv[2].upper()))
PY2
)"
python3 "$root/scripts/ci/screen_receipt.py" receipt "$visual/ios-home.png" --platform ios --device "$device"

# Artifact readiness is independent of the interaction verdict. Set the flag
# only after the dedicated capture test passes and both deliverables validate.
if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
  printf '%s\n' 'home_png_ready=true' >> "$GITHUB_OUTPUT"
fi
xcrun xcresulttool get test-results summary --path "$temp/ui.xcresult" >"$temp/ui-summary.json"
python3 "$root/scripts/ci/gate.py" ios-ui "$temp/ui-summary.json"
exit "$ui_status"
