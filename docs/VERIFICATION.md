# Verification record

Engineering preview, December 2026. These are **source and headless model tests**, not evidence of an installed, signed or store-ready application. Tests used synthetic events only.

| Gate | Observed result and boundary |
| --- | --- |
| Kotlin event model and JSON codec | 18 JUnit 4 tests passed on JDK 17 with the pinned Kotlin 2.0.21 compiler (also 18/18 using the Gradle-bundled 1.9.24 compiler). Empty/round-trip, sorting, dates/time bounds, invalid lengths, duplicate IDs, type/field errors, edit/delete. Android platform atomic storage and Compose UI were not run. |
| Swift Foundation model and actual temporary file | 8 XCTest cases passed under the Swift 6.4.4 Linux toolchain. Includes valid/invalid leap dates, month alignment and clamping, time/title validation, create/update/delete/re-open, rejected mutations, unknown format/corrupt bytes preserved. No iOS APIs, device or simulator were exercised. |
| Swift source syntax | Native SwiftUI app and core passed the Swift frontend syntax parser; **not** type-checked or linked against SwiftUI. |
| Project wiring | Xcode project and Apple privacy XML passed plist validation. Shared scheme/source/resource references, Android launch/permissions/backup, wrapper distribution pin, original 1024px icon and local doc links are checked by `python3 scripts/check-project.py`. |
| Android build environment | Official Gradle 8.10.2 distribution checksum matched and wrapper generation succeeded on Corretto JDK 17. Android command-line tools reported no installed platform/build tools; no SDK agreement was accepted on behalf of the owner. **No APK was compiled, launched or signed.** |
| iOS build environment | Linux did not provide Xcode, a simulator or an iOS SDK. **No iOS application binary was compiled, launched or signed.** |
| Interaction quality | Source includes month/agenda navigation, local persistence, delete confirmation and accessibility labels. Device accessibility, native pickers, rotation/large text, lock/restore and visual behavior are **unverified** until the device checklist runs. |

Run `swift test` inside `ios` for the Foundation suite. On a configured Android development host, `:app:testDebugUnitTest` discovers both JUnit classes. For native compilation, see [Build](BUILD.md); for the device acceptance script, see [Review](REVIEW.md). No hosted CI outcome or production availability is implied.


The later iOS UI acceptance addendum adds two synthetic XCUITest journeys and makes their simulator results a separate gate. The source, scheme and gate are locally checkable, but neither native journey has run in the Linux review environment. An iPhone Simulator run on the exact candidate commit is still required.
