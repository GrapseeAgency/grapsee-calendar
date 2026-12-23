# Acceptance checklist

Use a fresh simulator or disposable profile. All examples here are synthetic.

1. First launch: no permission dialog or login; no fabricated events. Create **Read chapter two**, all-day, on Feb 29, 2028.
2. Add **Review notes**, 09:00–09:45 on the same date. Check the month dot, selected-day list and monthly Agenda; the all-day event comes first.
3. Edit the timed entry to Mar 1, 10:30–11:00 and add a note. Verify it moves dates without creating a duplicate. Force-quit/reopen and check both entries.
4. Try blank title, identical start/end and an end before the start. Invalid data must not replace a saved event. Cancel an unsaved change.
5. Delete the all-day event, first canceling and then confirming. Original remains on cancellation; after confirmation its dot goes away when no entries remain. Relaunch to verify removal.
6. Move through December/January, Feb 29 and a Monday-start month. Switch the device time zone; the saved wall-clock time must remain unchanged. Today must reflect the current local date.
7. Review dark mode, large text, TalkBack/VoiceOver day labels, small portrait screens, keyboard navigation where supported, and airplane mode. Include an Android and iPhone physical-device pass before recommending a release.
8. In a disposable development sandbox only, substitute a corrupt file or future schema version and reopen. Expect an error and no write. Restore from synthetic fixtures, not actual personal data.

9. Use a synthetic saved event that has notes. Check the saved title, date and time preview. Choose **Save .ics file** and cancel the picker without changing the event. Save a copy to a local folder with **Include saved notes** off: inspect it in a calendar file reader and confirm there is no description. Opt in before saving a second copy; verify it includes the full saved notes and that the option is off again for the next export. Only the selected saved event should appear. An all-day event ends at the start of the next day; timed values stay at the saved wall-clock time even after a time-zone change. Try unsaved edits and a file-write failure: the draft must not export, and a failed export must not change the saved event. A new, unsaved event must not offer export.

See [verification evidence](VERIFICATION.md) for what ran. This checklist alone is not a test result.


## Automated iPhone journeys

The `CalendarJourneyUITests` target starts in February 2032 and uses invented entries. One journey adds an all-day event, edits its title, cancels a subsequent edit, reopens the app, cancels deletion, confirms deletion and relaunches to ensure the event stays gone. Another checks that blank titles stay in the editor and that a second test store does not see the first store's saved entry. A third checks the saved event export preview and that note inclusion is opt-in and resets after closing the editor, without opening the file picker.

The app only accepts a UUID test namespace in Debug builds on the simulator. Each namespace writes to a sibling of the normal storage directory. Reusing its UUID reopens just that fixture; a new UUID starts empty. Release builds and physical devices do not have this override.

The automated journeys do not cover saving through the system file picker, timed pickers, VoiceOver, switching time zones, or physical devices. The manual checklist above still applies. See [how to run the UI test target](BUILD.md#run-the-calendar-ui-journeys-on-iphone-simulator).

## Android document-result tests

`CalendarDocumentExportTest` uses the same result writer as the Android activity callback, with an isolated fake document provider. It checks that a cancelled choice or a result without a pending snapshot opens no file, an accepted choice writes exactly the selected event, and a provider failure cannot be reported as a save. This does not exercise Android's actual system picker, so keep the local-device picker check above.

With a synthetic event and a slow local document provider, confirm a destination and close only the event editor. The write should finish while Calendar stays open, and Calendar should show whether it succeeded. Ending the Calendar screen cancels work that has not started; the app does not retry it in the background. `CalendarDocumentScopeTest` covers the queued-write boundary with isolated JVM fixtures, not the real picker.

## Calendar Home review

Use **Month** at the default text size in portrait. The CI screenshot state is January 12, 2027, with four synthetic timed events (4 h 45 min total). It is never added to a normal store. Review the selected tile, weekday alignment, leading and trailing dates, colored event indicators, agenda text, event durations, and both add-event actions. Do not compare the outer frame or imitate iOS system controls on Android.

The screenshots must come from real native entry points on the exact change, not a design export. Download the two same-commit Actions artifacts, check their receipts against the run SHA and PNG dimensions, and compare each capture privately to the approved design. Keep platform status bars, safe areas and device size differences separate from content differences. Test that changing the day changes its list and that tapping an event opens the existing editor. Check small and large text separately; elements may legitimately reflow with accessibility text. A passing job is not approval of visual fidelity.
