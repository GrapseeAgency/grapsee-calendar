# Grapsee Calendar

A private, local-first calendar for a day you want to plan without an account. Choose a date, add a title, and keep the rest as simple as you like. A timed appointment and an all-day plan can live on the same date without competing for space.

This repository contains two native review builds in source form: an Android app written in Kotlin and Jetpack Compose and an iPhone app written in Swift and SwiftUI. It is an engineering preview, not a store release. No binary download, scheduled reminder, public account integration, or cloud backup is promised here.

## A first visit

1. Open the month grid and choose a day. Dots mark dates with at least one event.
2. Tap the round **+** or the **Add event for…** bar, add a title, and tap **Save**. Leave **All day** on for a birthday or deadline. Turn it off to add start and end times for one date.
3. Tap any entry to edit it. Deleting asks for confirmation. Switch to **Agenda** to see the current month's entries grouped by their visible date labels. **Today** returns you to the current local date.

4. To take one plan with you, open a saved event and review **Export saved event**. Saved notes stay out unless you turn on **Include saved notes** for that file. Choose **Save .ics file** and pick where to save it. Open or attach the file yourself in an app that accepts calendar files.

New calendars start empty; the app never seeds your calendar with sample commitments.

## Review and build

| Platform | Native entry | Review tools |
| --- | --- | --- |
| Android 8+ (API 26+) | [Compose app](android/app/src/main/java/com/grapsee/calendar/MainActivity.kt) | JDK 17, Android SDK 35, Gradle 8.10.2 wrapper |
| iPhone / iOS 16+ | [SwiftUI app](ios/CalendarApp/CalendarApp.swift) | Xcode with an iOS 16+ SDK and simulator |
| Swift model only | [Foundation package](ios/Package.swift) | Swift 5.9+; does not build SwiftUI |

Read [build instructions](docs/BUILD.md), [test evidence and device checklist](docs/REVIEW.md), [data and privacy](docs/PRIVACY.md), and [architecture](docs/ARCHITECTURE.md). There are no API keys, accounts, paid services, or backend setup steps for a guest build. Optional Android account work is disabled by default; see [the identity boundary and activation prerequisites](docs/IDENTITY.md).

## What is connected?

Calendar is a Grapsee product project alongside the separate Phone and Contacts projects. Today, **nothing is shared automatically**. Calendar does not read your device calendar or contacts, place calls, send invitations, or upload events. When separately configured and verified, explicit opt-in Android linking uses only your Grapsee identity. It does not connect Calendar to your mailbox or sync events.

## What does an event's time mean?

An event’s time floats with the device by default. Android can also lock a timed event to a chosen time zone, set a repeat rule, or enable local reminders. Android shows locked times in their saved zone, and the exported calendar includes the time-zone rules. The current public iPhone build stores floating times. A timed event still starts and ends on the same calendar date. Invitations, multi-day events and device sync are not available.

## Project distribution

This is source for review. No project-wide open-source license, compatibility certification, store approval, or production availability is implied. Upstream Gradle wrapper materials retain their [notices](android/gradle/notices/).
