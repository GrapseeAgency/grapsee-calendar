package com.grapsee.calendar

import java.time.LocalDate
import java.util.UUID

enum class EventCategory(val wire: String, val label: String) {
    GENERAL("general", "General"),
    WORK("work", "Work"),
    PERSONAL("personal", "Personal"),
    FOCUS("focus", "Focus");

    companion object {
        fun fromWire(value: String) = entries.firstOrNull { it.wire == value }
            ?: error("Unsupported event category.")
    }
}

/** Floating local civil dates/times: never converted between zones. */
data class Entry(
    val id: String,
    val title: String,
    val day: LocalDate,
    val start: Int?,
    val end: Int?,
    val notes: String,
    val category: EventCategory = EventCategory.GENERAL,
) {
    fun validate(): Entry {
        require(
            id.isNotBlank() && title.isNotBlank() && title == title.trim() && title.length <= 160
        ) {
            "Give your event a title of 1–160 characters."
        }
        require(notes.length <= 4000) { "Keep notes under 4,001 characters." }
        require(day.year in 1900..2100) { "Choose a date between 1900 and 2100." }
        require(
            (start == null && end == null) ||
                (start != null && end != null && start in 0..1438 && end in (start + 1)..1439)
        ) {
            "End time must be later on the same day."
        }
        return this
    }

    companion object {
        fun create(
            title: String,
            day: LocalDate,
            start: Int?,
            end: Int?,
            notes: String,
            id: String = UUID.randomUUID().toString(),
            category: EventCategory = EventCategory.GENERAL,
        ) = Entry(id, title.trim(), day, start, end, notes.trim(), category).validate()

        val order =
            compareBy<Entry>(
                { it.day },
                { it.start ?: -1 },
                { it.title.lowercase(java.util.Locale.ROOT) },
                { it.id },
            )
    }
}
