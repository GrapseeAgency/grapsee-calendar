# Two native clients, one calendar contract

There is no embedded website, server or shared runtime. Each client uses the platform's UI toolkit and a small model. This keeps the preview buildable independently, with no cross-product account coupling.

| Concern | Android | iOS |
| --- | --- | --- |
| Present events | Compose Material 3; month grid, selected-day list and monthly agenda | SwiftUI; month grid, selected-day list and monthly agenda |
| Enter a date/time | Native Android date and time dialogs | Native DatePicker controls |
| Validate | `Entry.create / validate` | `PlanEvent.checked` |
| Persist | Validated `Codec` JSON snapshot wrapped by Android `AtomicFile` | Versioned Codable JSON snapshot written with atomic protection |
| Load failure | Stop edits and retry; no replacement empty file | Stop edits and retry; no replacement empty file |

Both clients store the same conceptual fields (ID, title, ISO civil date, optional start/end minute numbers, notes and a local category). A missing category in an existing file means General. Work, Personal and Focus are local labels, not separate online calendars. The duration summary adds the lengths of timed entries (including overlaps), not a union of busy intervals. Version 1 is an implementation detail, **not** a sync or interchange promise. The app never exposes its JSON store to another app. A user may explicitly save one event as a separate [iCalendar](https://www.rfc-editor.org/rfc/rfc5545.html) `.ics` file through the platform document picker. All-day dates have an exclusive next-day end; timed values are floating (`DTSTART`/`DTEND` have no zone or UTC marker). The required UTC `DTSTAMP` describes the export, not the event time. Both serializers default to omitting notes even if a saved event has them. Only the explicit, per-file opt-in passes the saved notes to the file. Calendar neither imports the file nor sends invitations. Dates are validated for 1900–2100. Titles and notes are limited to 160/4,000 UTF-16 units. All-day events have neither time; timed events require both times with strict start-before-end. The month agenda sorts by date, all-day first, then start, title and stable ID. Overlapping appointments are allowed: the app is not a booking service.

The grid groups by civil day and shows six Sunday-first rows, including adjacent-month dates. The Apple core uses a UTC Gregorian calendar only to do civil-date arithmetic with no DST drift, and computes Today from the device's current local calendar day. It does not claim to move a 09:00 plan to its equivalent instant in another zone.

Each process works with a complete snapshot: suitable for a personal review notebook, not stress-tested for huge datasets or concurrent external writers. iOS writes synchronously and Android serializes user saves behind a busy gate. No database migration beyond refusal of an unknown version exists yet.
