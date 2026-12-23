#!/usr/bin/env bash
# An actual, isolated emulator; no signing, secrets or system-calendar access.
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
: "${ANDROID_HOME:?An approved SDK is required.}"
: "${RUNNER_TEMP:?This script expects an isolated disposable CI worker.}"
export JAVA_HOME="${JAVA_HOME_17_X64:-${JAVA_HOME:?JDK 17 required}}"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
: "${CALENDAR_VISUAL_DIR:=$RUNNER_TEMP/calendar-visual}"
mkdir -p "$CALENDAR_VISUAL_DIR"
temp="$(mktemp -d "$RUNNER_TEMP/calendar-avd.XXXXXX")"
export ANDROID_AVD_HOME="$temp/avd"
mkdir -p "$ANDROID_AVD_HOME"
sdk="$ANDROID_HOME/cmdline-tools/latest/bin"
image="system-images;android-35;google_apis;x86_64"
if [[ ! -f "$ANDROID_HOME/system-images/android-35/google_apis/x86_64/system.img" || ! -x "$ANDROID_HOME/emulator/emulator" ]]; then
  # Only packages covered by the pre-provisioned SDK licenses; do not auto-accept terms.
  "$sdk/sdkmanager" --sdk_root="$ANDROID_HOME" "emulator" "$image" </dev/null
fi
test -s "$ANDROID_HOME/system-images/android-35/google_apis/x86_64/system.img"
test -x "$ANDROID_HOME/emulator/emulator"
"$sdk/avdmanager" create avd --name calendarHome --package "$image" --device pixel_6 <<<no
accel="off"
if [[ -r /dev/kvm && -w /dev/kvm ]]; then accel="on"; fi
echo "Emulator hardware acceleration: $accel"
"$ANDROID_HOME/emulator/emulator" -avd calendarHome -port 5554 -accel "$accel" -no-window -no-audio -no-boot-anim \
  -no-snapshot -no-metrics -gpu swiftshader_indirect -camera-back none -camera-front none >"$temp/emulator.log" 2>&1 &
pid=$!
export ANDROID_SERIAL=emulator-5554
cleanup() { kill "$pid" 2>/dev/null || :; }
trap cleanup EXIT
# Build while the emulator boots. Fail if the instrumented APK didn't build.
(cd "$root/android" && ./gradlew --no-daemon --console=plain :app:assembleDebug :app:assembleDebugAndroidTest)
deadline=$((SECONDS+720))
until [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r\n')" = 1 ]]; do
  if (( SECONDS >= deadline )) || ! kill -0 "$pid" 2>/dev/null; then tail -n 60 "$temp/emulator.log"; exit 1; fi
  sleep 3
done
adb shell wm size 1080x2388
adb shell wm density 443
adb shell settings put system font_scale 1.0
adb shell cmd uimode night no
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell settings put global sysui_demo_allowed 1
adb shell am broadcast -a com.android.systemui.demo -e command enter >/dev/null
adb shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm 0941 >/dev/null
adb install -r "$root/android/app/build/outputs/apk/debug/app-debug.apk"
adb install -r -t "$root/android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"
test_class=com.grapsee.calendar.CalendarHomeInstrumentedTest
adb shell am instrument -w -r -e class "$test_class" \
  com.grapsee.calendar.test/androidx.test.runner.AndroidJUnitRunner | tr -d '\r' | tee "$temp/instrument.txt"
grep -Eq '^OK \(3 tests\)' "$temp/instrument.txt"
if grep -Eq 'FAILURES!!!|INSTRUMENTATION_FAILED|Process crashed' "$temp/instrument.txt"; then exit 1; fi
adb pull /sdcard/Android/data/com.grapsee.calendar/files/Pictures/calendar-home-android.png "$CALENDAR_VISUAL_DIR/android-home.png"
python3 "$root/scripts/ci/screen_receipt.py" receipt "$CALENDAR_VISUAL_DIR/android-home.png" \
  --platform android --device "Android API 35 emulator, 443 dpi" --expected 1080x2388
adb pull /sdcard/Android/data/com.grapsee.calendar/files/Pictures/calendar-agenda-android.png "$CALENDAR_VISUAL_DIR/android-agenda.png"
python3 "$root/scripts/ci/screen_receipt.py" receipt "$CALENDAR_VISUAL_DIR/android-agenda.png" \
  --platform android --screen agenda --device "Android API 35 emulator, 443 dpi" --expected 1080x2388
for screen in day three-day week year; do
  adb pull "/sdcard/Android/data/com.grapsee.calendar/files/Pictures/calendar-$screen-android.png" "$CALENDAR_VISUAL_DIR/android-$screen.png"
  python3 "$root/scripts/ci/screen_receipt.py" receipt "$CALENDAR_VISUAL_DIR/android-$screen.png" \
    --platform android --screen "$screen" --device "Android API 35 emulator, 443 dpi" --expected 1080x2388
done
