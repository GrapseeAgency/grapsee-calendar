package com.grapsee.calendar

import android.content.Context
import java.io.File
import java.time.LocalDate

/** A second launcher in debug APKs only. It never opens the user's main calendar. */
class CalendarPreviewActivity : MainActivity() {
    private val previewDay = LocalDate.of(2027, 1, 12)

    override fun calendarDate(): LocalDate = previewDay

    override fun calendarStore(context: Context) = Store(context, PREVIEW_FILE)

    override fun loadCalendar(store: Store): List<Entry> {
        val existing = store.load()
        if (File(noBackupFilesDir, PREVIEW_FILE).exists()) return existing
        return agendaPreviewEvents().also(store::save)
    }

    private companion object {
        const val PREVIEW_FILE = "calendar-design-preview-v2.json"
    }
}

// Invented fixture contents; only debug and instrumentation compile this file.
internal fun agendaPreviewEvents(): List<Entry> {
    val jan12 = LocalDate.of(2027, 1, 12)
    fun timed(id: String, date: Int, title: String, start: Int, end: Int, notes: String, category: EventCategory) =
        Entry.create(title, jan12.withDayOfMonth(date), start, end, notes, "sample-$id", category)
    val events = listOf(
        timed("morning", 12, "Morning Review & Plan", 510, 555, "Sample desk / Outline A", EventCategory.WORK),
        timed("prototype", 12, "Prototype Walkthrough: Button States", 600, 690,
            "Compare draft states for a sample task", EventCategory.WORK),
        timed("midday", 12, "Midday music break", 750, 810, "Practice a new rhythm", EventCategory.PERSONAL),
        timed("reading", 12, "Reading Hour: Color and Typography", 900, 990,
            "Read one sample chapter", EventCategory.FOCUS),
        timed("weekly-build", 13, "Weekly Build Review", 540, 600,
            "Work notes / Sample repository", EventCategory.WORK),
        timed("afternoon-reading", 13, "Afternoon Reading", 840, 900, "Library practice", EventCategory.PERSONAL),
        timed("welcome", 14, "Project Welcome Session", 660, 720, "Video call outline", EventCategory.WORK),
        timed("planning", 15, "Planning Debrief", 630, 690, "Sample team room", EventCategory.WORK),
        timed("evening", 15, "Evening Music & Puzzles", 1110, 1260, "Quiet home practice", EventCategory.PERSONAL),
    )
    val markers = listOf(1, 5, 6, 7, 8, 18, 19, 21, 25, 26, 27, 28).flatMap { date ->
        listOf(EventCategory.WORK, EventCategory.PERSONAL, EventCategory.FOCUS)
            .filterNot { date == 18 && it == EventCategory.PERSONAL }
            .map { category ->
                Entry.create("Sample ${category.label}", jan12.withDayOfMonth(date), null, null,
                    "", "sample-$date-${category.wire}", category)
            }
    }
    return (events + markers).sortedWith(Entry.order)
}
