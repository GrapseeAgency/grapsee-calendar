# Two native clients, one calendar contract

There is no embedded website, server or shared runtime. Each client uses the platform's UI toolkit and a small model. This keeps the preview buildable independently, with no cross-product account coupling.

| Concern | Android | iOS |
| --- | --- | --- |
| Present events | Compose Material 3; month grid, selected-day list and monthly agenda | SwiftUI; month grid, selected-day list and monthly agenda |
| Enter a date/time | Native Android date and time dialogs | Native DatePicker controls |
| Validate | `Entry.create / validate` | `PlanEvent.checked` |
| Persist | Validated `Codec` JSON snapshot wrapped by Android `AtomicFile` | Versioned Codable JSON snapshot written with atomic protection |
| Load failure | Stop edits and retry; no replacement empty file | Stop edits and retry; no replacement empty file |

Both clients store the same conceptual fields (ID, title, ISO civil date, optional start/end minute numbers and notes). Version 1 is an implementation detail, **not** a sync or interchange promise. The API does not expose one app's file to another. Dates are validated for 1900–2100. Titles and notes are limited to 160/4,000 UTF-16 units. All-day events have neither time; timed events require both times with strict start-before-end. The month agenda sorts by date, all-day first, then start, title and stable ID. Overlapping appointments are allowed: the app is not a booking service.

The grid groups by civil day and uses Monday-first rows. The Apple core uses a UTC Gregorian calendar only to do civil-date arithmetic with no DST drift, and computes Today from the device's current local calendar day. It does not claim to move a 09:00 plan to its equivalent instant in another zone.

Each process works with a complete snapshot: suitable for a personal review notebook, not stress-tested for huge datasets or concurrent external writers. iOS writes synchronously and Android serializes user saves behind a busy gate. No database migration beyond refusal of an unknown version exists yet.
