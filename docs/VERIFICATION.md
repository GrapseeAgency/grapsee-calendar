# Verification record

## Hosted validation — December 21, 2026

[GitHub Actions run `50724913319`](https://github.com/GrapseeAgency/grapsee-calendar/actions/runs/50724913319) passed both jobs on [source commit `a3f549328e1b66c2eb42dceaa9ef727763fc466c`](https://github.com/GrapseeAgency/grapsee-calendar/commit/a3f549328e1b66c2eb42dceaa9ef727763fc466c). This records that specific tested revision, not a claim about later commits.

| Gate | Observed result |
| --- | --- |
| [Android build and JVM tests](https://github.com/GrapseeAgency/grapsee-calendar/actions/runs/50724913319/job/156525435242) | `:app:assembleDebug` built the debug APK and CI checked its manifest and DEX entries. All 18 distinct JVM test cases passed. The APK was not launched on an emulator. |
| [iOS simulator build and tests](https://github.com/GrapseeAgency/grapsee-calendar/actions/runs/50724913319/job/156525435027) | The SwiftUI app built for iPhone Simulator. All 8 Swift package tests and 2 synthetic XCUITest journeys passed: blank-title validation and fixture isolation; and event creation, editing, cancellation, deletion and relaunch. |

No physical device was tested. The run published no downloadable artifact and did not produce a signed release or submit either app to a store.

## Historical Linux review — December 2026

This earlier review covered **source and headless model tests** only. Its build and simulator limitations describe the Linux environment, not the later hosted run above. Tests used synthetic events only.

| Gate | Observed result and boundary |
| --- | --- |
| Kotlin event model and JSON codec | 18 JUnit 4 tests passed on JDK 17 with the pinned Kotlin 2.0.21 compiler (also 18/18 using the Gradle-bundled 1.9.24 compiler). Empty/round-trip, sorting, dates/time bounds, invalid lengths, duplicate IDs, type/field errors, edit/delete. Android platform atomic storage and Compose UI were not run. |
| Swift Foundation model and actual temporary file | 8 XCTest cases passed under the Swift 6.4.4 Linux toolchain. Includes valid/invalid leap dates, month alignment and clamping, time/title validation, create/update/delete/re-open, rejected mutations, unknown format/corrupt bytes preserved. No iOS APIs, device or simulator were exercised. |
| Swift source syntax | Native SwiftUI app and core passed the Swift frontend syntax parser; **not** type-checked or linked against SwiftUI. |
| Project wiring | Xcode project and Apple privacy XML passed plist validation. Shared scheme/source/resource references, Android launch/permissions/backup, wrapper distribution pin, original 1024px icon and local doc links are checked by `python3 scripts/check-project.py`. |
| Android build environment | Official Gradle 8.10.2 distribution checksum matched and wrapper generation succeeded on Corretto JDK 17. Android command-line tools reported no installed platform/build tools; no SDK agreement was accepted on behalf of the owner. **No APK was compiled, launched or signed.** |
| iOS build environment | Linux did not provide Xcode, a simulator or an iOS SDK. **No iOS application binary was compiled, launched or signed.** |
| Interaction quality | Source includes month/agenda navigation, local persistence, delete confirmation and accessibility labels. Device accessibility, native pickers, rotation/large text, lock/restore and visual behavior are **unverified** until the device checklist runs. |

Run `swift test` inside `ios` for the Foundation suite. On a configured Android development host, `:app:testDebugUnitTest` discovers both JUnit classes. For native compilation, see [Build](BUILD.md); for the device acceptance script, see [Review](REVIEW.md).

The iOS UI acceptance addendum introduced two synthetic XCUITest journeys as a separate simulator gate. The source, scheme and gate could be checked on Linux, but the journeys themselves could not run there; the later hosted result is recorded above.
