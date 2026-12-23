package com.grapsee.calendar

import android.content.Context
import java.io.File
import java.time.LocalDate
import java.util.UUID

/** Debug-only entry for realistic editor, search and local settings samples. */
class CalendarToolsPreviewActivity : MainActivity() {
    private val date = LocalDate.of(2027, 1, 12)
    override fun calendarDate(): LocalDate = date
    override fun calendarMinute(): Int = 624
    override fun calendarStore(context: Context): Store = Store(context, FILE)
    override fun loadCalendar(store: Store): List<Entry> {
        val old = store.load()
        if (File(noBackupFilesDir, FILE).exists()) return old
        val extra = listOf(
            sample("workbench", "Design Review: Sample Workbench", date.plusDays(9), 840, 930, "Sample studio", "Walk through component states."),
            sample("studio", "Monthly Design Review", date.plusDays(21), 600, 690, "Sample call", "Review the example prototype."),
            sample("archive", "Design Review: Example Archive", date.minusDays(28), 600, 660, "Sample desk", "Local notes for the review."),
            sample("navigation", "Design Review: Navigation", date.minusDays(53), 690, 750, "Sample desk", "Replace this text for a real project."),
        )
        val existing = agendaPreviewEvents().map { event ->
            val id = UUID.nameUUIDFromBytes(("tools-" + event.id).encodeToByteArray()).toString()
            if (event.id == "sample-prototype")
                event.copy(id = id, title = "Prototype Design Review", location = "Sample studios / Desk A",
                    url = "https://example.org/calendar-demo", notes = "Compare components and empty states. Keep decisions in the local calendar notes.")
            else event.copy(id = id)
        }
        return (existing + extra).sortedWith(Entry.order).also(store::save)
    }

    private fun sample(id: String, title: String, day: LocalDate, start: Int, end: Int, location: String, notes: String): Entry =
        Entry(UUID.nameUUIDFromBytes(("tools-$id").encodeToByteArray()).toString(), title, day, start, end,
            notes, EventCategory.WORK, location)

    override fun workspaceDefaults(): CalendarWorkspace {
        fun template(id: String, title: String, kind: EventCategory, start: Int, end: Int, notes: String, count: Int) =
            CalendarTemplate(id, title, kind, start, end, "", notes, "", kind.wire, count)
        return CalendarWorkspace(
            templates = listOf(
                template("sample-plan", "Morning Review & Plan", EventCategory.WORK, 510, 555, "Review a sample outline.", 6),
                template("sample-review", "Prototype Design Review", EventCategory.WORK, 600, 690, "Compare the example interaction.", 4),
                template("sample-focus", "Reading Hour", EventCategory.FOCUS, 900, 1020, "Choose a practice chapter.", 3),
                template("sample-music", "Music Practice", EventCategory.PERSONAL, 1080, 1140, "A quiet practice session.", 2),
                template("sample-sync", "Project Debrief", EventCategory.WORK, 630, 660, "Short follow-up.", 0),
                template("sample-welcome", "Project Welcome Session", EventCategory.WORK, 660, 720, "Review the sample materials.", 0),
                template("sample-library", "Afternoon Library Time", EventCategory.PERSONAL, 840, 960, "Bring a sample reading list.", 0),
            ),
        )
    }

    private companion object { const val FILE = "calendar-tools-preview-v1.json" }
}
