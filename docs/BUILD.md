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

## What the proposed GitHub check runs

On a push to `main`, **Native Calendar checks** would run two independent jobs:

- **Android** builds the Compose debug APK on Ubuntu, checks its manifest and DEX entries, and reads Gradle's JUnit results for both the codec and event suites. It does not launch the Android UI.
- **iOS** builds the app with code signing disabled and asks a booted iPhone simulator to install and launch it. It then tests an unchanged copy of the Foundation package on that simulator and runs the separate Calendar UI test target. The workflow requires at least eight passing core cases and both UI journeys, with no skips, expected failures or failures.

There is no release build, store submission, artifact upload, manual trigger or deployment step. The jobs use a read-only checkout and synthetic test data. A workflow file is not a build receipt: look for both jobs passing on the exact commit you plan to review. If the runner lacks the configured SDK or an eligible simulator, the corresponding check must fail, not silently substitute another platform. The simulator and runner image contents can change; see GitHub's [Ubuntu 24.04 inventory](https://github.com/actions/runner-images/blob/main/images/ubuntu/Ubuntu2404-Readme.md) and [macOS 15 inventory](https://github.com/actions/runner-images/blob/main/images/macos/macos-15-Readme.md).
