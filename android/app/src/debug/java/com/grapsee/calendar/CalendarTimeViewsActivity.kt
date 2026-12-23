package com.grapsee.calendar

import android.content.Context
import java.io.File
import java.time.LocalDate

/** Real Calendar running with a separate dummy store in a debug build. */
class CalendarTimeViewsActivity : MainActivity() {
    override fun calendarDate(): LocalDate = schedulePreviewDate
    override fun calendarMinute(): Int = 10 * 60 + 24
    override fun calendarStore(context: Context) = Store(context, PREVIEW_FILE)
    override fun loadCalendar(store: Store): List<Entry> {
        val saved = store.load()
        return if (File(noBackupFilesDir, PREVIEW_FILE).exists()) saved
        else schedulePreviewEntries().also(store::save)
    }

    private companion object {
        const val PREVIEW_FILE = "calendar-time-views-v1.json"
    }
}

internal val schedulePreviewDate: LocalDate = LocalDate.of(2027, 1, 12)

internal fun schedulePreviewEntries(): List<Entry> {
    fun january(id: String, day: Int, name: String, start: Int?, end: Int?, notes: String, category: EventCategory) =
        Entry.create(name, schedulePreviewDate.withDayOfMonth(day), start, end, notes, "timelines-$id", category)
    val week = listOf(
        january("planning", 11, "Planning Sync", 600, 660, "", EventCategory.WORK),
        january("check-in", 11, "Afternoon Check-in", 900, 960, "", EventCategory.WORK),
        january("all-day", 12, "Quarterly Notes", null, null, "", EventCategory.WORK),
        january("iteration", 14, "Iteration Four", null, null, "", EventCategory.WORK),
        january("rehearsal", 14, "Demo Rehearsal", 930, 1020, "Sample review", EventCategory.WORK),
        january("walk", 16, "Morning Walk", 600, 690, "", EventCategory.PERSONAL),
    )
    val categories = listOf(EventCategory.WORK, EventCategory.PERSONAL, EventCategory.FOCUS)
    val restOfYear = (2..12).flatMap { month ->
        listOf(2 + (month % 3), 10 + (month % 4), 22 + (month % 5)).mapIndexed { n, d ->
            Entry.create("Design sample", LocalDate.of(2027, month, d), null, null,
                "", "timelines-year-$month-$d", categories[n])
        }
    }
    return (agendaPreviewEvents() + week + restOfYear).sortedWith(Entry.order)
}
