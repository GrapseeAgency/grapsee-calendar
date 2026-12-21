# Where your plans go

Event title, selected date, optional start/end minutes, notes and a random local ID are saved on the device. You do not have to sign in. Neither app asks to read contacts, calls, photos, location, notifications or the system calendar. Neither includes advertising, analytics, crash-reporting SDKs or an app network client. Android does not request INTERNET permission.

Android uses an app-private file in `noBackupFilesDir` with backup disabled in the manifest. On iOS, the app stores the file under Application Support, marks its dedicated directory excluded from backup and writes with complete file protection. Platform/device behavior, transfers, and user-made OS backups are outside the app's control. Do not treat this as a guarantee of secure erasure or an extra user-managed encryption layer.

Saving replaces the data file atomically. If the existing file is unreadable or its format is unsupported, Calendar shows an error and does not overwrite it by starting a new empty calendar. Delete removes a single entry from the app's current list after confirmation. Removing the app or clearing its storage may permanently remove all your events. There is **no account recovery or hosted copy** in this preview.

**Export saved event** is optional. Its preview shows the saved title, date and time and discloses the local event ID and export timestamp included in the file. Saved notes are **omitted by default**. To include the full saved notes, turn on **Include saved notes** for that file. Draft edits and other events are never included. The app writes only after you select a destination in the system file picker. It does not send a message or create an invitation. You control whether to select a local folder, select a cloud-backed location, or send the file later. Deleting the original event does not remove a copy you already saved.

Production review still needs physical-device checks for file protection while locked, restore/transfer behavior, and storage-failure UX. The public source must never include real people's events, keystores, signing profiles or private account details.
