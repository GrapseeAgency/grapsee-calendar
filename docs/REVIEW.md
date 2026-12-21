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

See [verification evidence](VERIFICATION.md) for what ran. This checklist alone is not a test result.


## Automated iPhone journeys

The `CalendarJourneyUITests` target starts in February 2032 and uses invented entries. One journey adds an all-day event, edits its title, cancels a subsequent edit, reopens the app, cancels deletion, confirms deletion and relaunches to ensure the event stays gone. The other checks that blank titles stay in the editor and that a second test store does not see the first store's saved entry.

The app only accepts a UUID test namespace in Debug builds on the simulator. Each namespace writes to a sibling of the normal storage directory. Reusing its UUID reopens just that fixture; a new UUID starts empty. Release builds and physical devices do not have this override.

The two automated journeys do not cover timed pickers, VoiceOver, switching time zones, or physical devices. The manual checklist above still applies. See [how to run the UI test target](BUILD.md#run-the-calendar-ui-journeys-on-iphone-simulator).
