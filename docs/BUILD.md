# Build the review source

## Android

Install a compatible JDK 17 and an Android SDK containing platform 35 and the required build tools using your organization's approved SDK installation. Review and accept any platform terms yourself. Set `ANDROID_HOME` or a local, **untracked** `android/local.properties` file. Use Android Studio or:

```sh
cd android
./gradlew --version
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The wrapper pins Gradle 8.10.2 and its official distribution SHA-256. AGP 8.7.3, Kotlin/Compose plugin 2.0.21 and Compose BOM 2024.12.01 are pinned. A clean Gradle cache needs network access to official dependencies. Expected output **after a successful build** is `app/build/outputs/apk/debug/app-debug.apk`, a debug artifact, not a signed distribution release. Use Android Studio Run on an emulator or test phone for the UI checklist.

## iPhone

Open `ios/GrapseeCalendar.xcodeproj` in Xcode, choose **GrapseeCalendar**, and select a local iPhone simulator. No provisioning profile should be needed for the simulator. The checked-in scheme and app icon belong to the native app. For a build-only smoke test on macOS with an installed iOS simulator SDK:

```sh
cd ios
xcodebuild -project GrapseeCalendar.xcodeproj -scheme GrapseeCalendar \
  -configuration Debug -destination 'generic/platform=iOS Simulator' \
  CODE_SIGNING_ALLOWED=NO build
swift test
```

The second command exercises the Foundation package, not the iOS UI. For device installation use your own development team and provisioning; do not commit credentials. Linux can run the Foundation package but has neither SwiftUI nor the iOS simulator SDK.

## References

[Android Gradle Plugin 8.7](https://developer.android.com/build/releases/past-releases/agp-8-7-0-release-notes) · [Compose BOM](https://developer.android.com/develop/ui/compose/bom) · [SwiftUI DatePicker](https://developer.apple.com/documentation/swiftui/datepicker)

## Run the Calendar UI journeys on iPhone Simulator

In Xcode, select **GrapseeCalendar**, pick an iPhone simulator, and choose **Product → Test**. Or run the following from `ios`, replacing `<SIMULATOR-UDID>` with an available iPhone simulator from `xcrun simctl list devices available`:

```sh
xcodebuild -project GrapseeCalendar.xcodeproj -scheme GrapseeCalendar \
  -configuration Debug -destination 'platform=iOS Simulator,id=<SIMULATOR-UDID>' \
  -parallel-testing-enabled NO -only-testing:GrapseeCalendarUITests/CalendarJourneyUITests \
  CODE_SIGNING_ALLOWED=NO test
```

The tests exercise real screens and file persistence, with a fresh synthetic store per fixture. They do not reset or read the normal calendar store. See [the acceptance checklist](REVIEW.md) for further manual cases.

## What GitHub Actions runs

On a push to `main`, **Native Calendar checks** has two jobs:

- **Android** builds the Compose debug APK, checks the package, and runs the Kotlin unit tests. The Home check installs the debug and instrumentation APKs on an isolated API 35 emulator. Its test captures the actual display at 1080 × 2388 px / 443 dpi and checks the interactive Home. The runner must have a usable SDK with pre-approved package licenses; the job does not accept terms, install a release or request device permissions.
- **iOS** builds, installs and launches the app on an iPhone simulator and runs the package tests and UI journeys. It prefers iPhone 16 Pro or a similarly sized model. The screenshot is the one explicit attachment of the passing Home fixture test, not an arbitrary test-failure screenshot.

Each successful platform job retains only its synthetic Home PNG and JSON receipt in a commit-named Actions artifact for five days. No private reference image, event database, app binary, or test-result bundle is uploaded. There is no release, store submission, manual trigger or deployment. Check the run for the exact SHA; previous runs do not validate this Home, and no run alone proves a pixel-perfect match.

The runner inventories can change: [Ubuntu 24.04](https://github.com/actions/runner-images/blob/main/images/ubuntu/Ubuntu2404-Readme.md) and [macOS 15](https://github.com/actions/runner-images/blob/main/images/macos/macos-15-Readme.md).
