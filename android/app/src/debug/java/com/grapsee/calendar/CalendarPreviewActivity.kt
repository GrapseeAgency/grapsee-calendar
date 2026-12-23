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
        val dated = listOf(
            event("morning", "Morning Review & Plan", 510, 555, "Sample desk / Outline A", EventCategory.WORK),
            event("prototype", "Prototype Walkthrough: Button States", 600, 690,
                "Compare draft states for a sample task", EventCategory.WORK),
            event("midday", "Midday music break", 750, 810, "Practice a new rhythm", EventCategory.PERSONAL),
            event("reading", "Reading Hour: Color and Typography", 900, 990,
                "Read one sample chapter", EventCategory.FOCUS),
        )
        val markers = listOf(1, 5, 6, 7, 8, 13, 15, 18, 19, 21, 25, 26, 27, 28).flatMap { n ->
            listOf(EventCategory.WORK, EventCategory.PERSONAL, EventCategory.FOCUS)
                .filterNot { n == 18 && it == EventCategory.PERSONAL }
                .map { category ->
                    Entry.create("Sample ${category.label}", previewDay.withDayOfMonth(n), null, null,
                        "", "sample-$n-${category.wire}", category)
                }
        }
        return (dated + markers).sortedWith(Entry.order).also(store::save)
    }

    private fun event(id: String, title: String, start: Int, end: Int, notes: String, category: EventCategory) =
        Entry.create(title, previewDay, start, end, notes, "sample-$id", category)

    private companion object {
        const val PREVIEW_FILE = "calendar-design-preview-v1.json"
    }
}
