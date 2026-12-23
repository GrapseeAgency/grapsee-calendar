#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
export JAVA_HOME="${JAVA_HOME_17_X64:-${JAVA_HOME:?Set JAVA_HOME to a JDK 17}}"
export PATH="$JAVA_HOME/bin:$PATH"
: "${ANDROID_HOME:?An Android SDK with platform 35 is required.}"
if [[ ! -f "$ANDROID_HOME/platforms/android-35/android.jar" ]]; then
  echo "Android SDK platform 35 is not installed in ANDROID_HOME." >&2
  exit 1
fi
"$JAVA_HOME/bin/java" -version
"$JAVA_HOME/bin/javac" -version | grep -E '^javac 17([.]|$)'
(cd android && ./gradlew --no-daemon --console=plain :app:testDebugUnitTest :app:assembleDebug)
python3 scripts/ci/gate.py android android/app/build/test-results/testDebugUnitTest
apk=android/app/build/outputs/apk/debug/app-debug.apk
test -s "$apk"
unzip -tqq "$apk"
unzip -Z1 "$apk" | grep -x 'AndroidManifest.xml'
unzip -Z1 "$apk" | grep -x 'classes.dex'
bash scripts/ci/check-android-apk-permissions.sh "$apk"
sha256sum "$apk"
