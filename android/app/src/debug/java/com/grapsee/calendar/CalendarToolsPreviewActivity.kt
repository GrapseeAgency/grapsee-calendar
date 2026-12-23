package com.grapsee.calendar

import android.content.Context
import java.io.File
import java.time.LocalDate
import java.util.UUID

/** Debug-only isolated, editable examples for the real Calendar workspace screens. */
class CalendarToolsPreviewActivity : MainActivity() {
    override fun calendarDate(): LocalDate = calendarWorkspacePreviewDay
    override fun calendarMinute(): Int = 624
    override fun quickAddInitialInput(): String =
        "Product Concept Review Jan 12 2027 10am to 11:30am at Studio 4B #work"
    override fun calendarStore(context: Context): Store = Store(context, FILE)
    override fun loadCalendar(store: Store): List<Entry> {
        val old = store.load()
        if (File(noBackupFilesDir, FILE).exists()) return old
        return calendarWorkspacePreviewEvents().also(store::save)
    }

    override fun workspaceDefaults(): CalendarWorkspace = calendarWorkspacePreviewDefaults()

    private companion object {
        // Leave prior preview storage, and the normal calendar file, untouched.
        const val FILE = "calendar-tools-preview-v2.json"
    }
}

internal val calendarWorkspacePreviewDay: LocalDate = LocalDate.of(2027, 1, 12)
internal const val calendarWorkspacePreviewQuery = "Design Review"
internal const val calendarWorkspacePreviewTitle = "Design Review: Interaction Pass"

internal fun calendarWorkspacePreviewEvents(): List<Entry> {
    val date = calendarWorkspacePreviewDay
    fun key(id: String) = UUID.nameUUIDFromBytes(("tools-v2-" + id).encodeToByteArray()).toString()
    fun sample(id: String, title: String, delta: Long, start: Int, end: Int, place: String, notes: String = "",
               url: String = "", category: EventCategory = EventCategory.WORK, bucket: String? = null) =
        Entry(key(id), title, date.plusDays(delta), start, end, notes, category, place, url, bucket).validate()
    val reviewEvents = listOf(
        sample("prototype", calendarWorkspacePreviewTitle, 0, 600, 690, "Sample Workshop / Studio B",
            "Check the compact cards and compare the draft with yesterday’s outline. Record the final decisions before the sample handoff.",
            "https://example.org/calendar-demo"),
        // A real isolated commitment lets the reference conflict be opened by saving the Quick Add draft.
        sample("planning-overlap", "Workshop Kickoff & Scope", 0, 600, 660,
            "Sample Studio A", "Review the discussion outline and assign sample follow-ups."),
        sample("workbench", "Design Review: Grid and Spacing", 9, 840, 930, "Example studio"),
        sample("studio", "Monthly Design Review: Workshop", 21, 600, 690, "Prototype room", "Plan the next sample workshop."),
        sample("archive", "Design Review: Sample Accessibility", -28, 600, 660, "Sample desk"),
        sample("navigation", "Design Review: Early Navigation", -53, 690, 750, "Example meeting room"),
    )
    val agenda = agendaPreviewEvents().filterNot { it.id == "sample-prototype" }
        .map { it.copy(id = key(it.id)) }
    // Real local records, not displayed counter overrides. Historical dates keep the sample month intact.
    val targetCounts = mapOf("work" to 48, "personal" to 32, "focus" to 18, "family" to 11, "general" to 5)
    val history = targetCounts.flatMap { (bucket, total) ->
        val current = (agenda + reviewEvents).count { it.bucketId == bucket }
        val category = if (bucket == "family") EventCategory.PERSONAL else EventCategory.fromWire(bucket)
        List((total - current).coerceAtLeast(0)) { index ->
            Entry(key("history-$bucket-$index"), "Sample local entry ${index + 1}",
                LocalDate.of(2026, 7, 1).minusDays(index * 4L), null, null, "", category,
                calendarId = bucket).validate()
        }
    }
    return (agenda + reviewEvents + history).sortedWith(Entry.order)
}

internal fun calendarWorkspacePreviewDefaults(): CalendarWorkspace {
    fun template(id: String, title: String, kind: EventCategory, start: Int, end: Int,
                 location: String = "", notes: String = "", count: Int = 0) =
        CalendarTemplate(id, title, kind, start, end, location, notes, "", kind.wire, count)
    return CalendarWorkspace(
        calendars = listOf(
            CalendarBucket("work", "Work", EventCategory.WORK),
            CalendarBucket("personal", "Personal", EventCategory.PERSONAL),
            CalendarBucket("focus", "Studio Focus", EventCategory.FOCUS),
            CalendarBucket("family", "Family", EventCategory.PERSONAL),
            CalendarBucket("general", "Project Drafts", EventCategory.GENERAL),
        ),
        focusSets = listOf(
            CalendarFocus("work-mode", "Work Mode", setOf("work", "personal", "focus", "family")),
            CalendarFocus("personal-only", "Personal Only", setOf("personal", "family", "general")),
            CalendarFocus("deep-work", "Deep Work", setOf("focus", "general")),
        ),
        activeFocus = "work-mode",
        defaultCalendarId = "work",
        theme = "light",
        clock24 = false,
        links = CalendarLinkPreferences(videoProvider = "google", recentVenues = listOf(
            "Sample Studio A", "Sample Studio B", "Practice Room 2C", "Example Workshop",
        )),
        templates = listOf(
            template("sample-plan", "Daily Studio Check-in", EventCategory.WORK, 510, 555, "Sample studio",
                "Check the current examples and jot down the decisions to bring to the next rehearsal.", 6),
            template("sample-review", "Design Review: Interaction Pass", EventCategory.WORK, 600, 690, "Sample workshop", count = 4),
            template("sample-focus", "Quiet Focus Block", EventCategory.FOCUS, 900, 1020, notes = "Choose the draft you want to finish.", count = 3),
            template("sample-music", "Sunday Planning", EventCategory.PERSONAL, 1080, 1140, notes = "Draft the local weekly plan.", count = 2),
            template("sample-sync", "Weekly One-to-One", EventCategory.WORK, 630, 660, "Sample desk"),
            template("sample-welcome", "Project Checkpoint", EventCategory.WORK, 660, 720, "Sample workshop"),
            template("sample-library", "Sunday Lunch", EventCategory.PERSONAL, 840, 960, "Sample kitchen"),
        ),
    )
}
