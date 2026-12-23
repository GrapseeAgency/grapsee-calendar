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

/** Local civil date and times; an optional IANA zone fixes the relevant instant. */
data class Entry(
    val id: String,
    val title: String,
    val day: LocalDate,
    val start: Int?,
    val end: Int?,
    val notes: String,
    val category: EventCategory = EventCategory.GENERAL,
    val location: String = "",
    val url: String = "",
    val calendarId: String? = null,
    val zoneId: String? = null,
    val repeat: CalendarRepeat? = null,
    // Read-only generated rows. Codec and CalendarExport accept saved entries only.
    val occurrenceDay: LocalDate? = null,
    internal val seriesStartDay: LocalDate? = null,
    internal val displaySegment: Int? = null,
) {
    val sourceOccurrenceKey: String get() = occurrenceDay?.let { if(it==seriesStartDay)id else "$id@$it" } ?: id
    val occurrenceKey: String get() = displaySegment?.let { "$sourceOccurrenceKey#$day#$it" } ?: sourceOccurrenceKey
    val bucketId: String get() = calendarId ?: category.wire

    fun validate(): Entry {
        require(displaySegment==null) { "Save the original series, not a device display segment." }
        require(
            id.isNotBlank() && title.isNotBlank() && title == title.trim() && title.length <= 160
        ) {
            "Give your event a title of 1–160 characters."
        }
        require(notes.length <= 4000) { "Keep notes under 4,001 characters." }
        require(location.length <= 240) { "Keep the location under 241 characters." }
        require(url.length <= 2048 && (url.isBlank() || validEventUrl(url))) { "Use an https:// or http:// link without credentials." }
        require(calendarId == null || calendarId.matches(Regex("[a-z0-9_-]{1,80}"))) { "Choose a valid local calendar." }
        require(day.year in 1900..2100) { "Choose a date between 1900 and 2100." }
        require(
            (start == null && end == null) ||
                (start != null && end != null && start in 0..1438 && end in (start + 1)..1439)
        ) {
            "End time must be later on the same day."
        }
        val anchor = seriesStartDay ?: day
        if (zoneId != null) {
            require(start != null && end != null) { "All-day events do not use a locked time zone." }
            require(lockedEventInterval(this, anchor) != null) {
                "Choose a start and end time that exist in the selected time zone."
            }
        }
        repeat?.validate(anchor)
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
            zoneId: String? = null,
            repeat: CalendarRepeat? = null,
        ) = Entry(id, title.trim(), day, start, end, notes.trim(), category, zoneId = zoneId, repeat = repeat).validate()

        val order =
            compareBy<Entry>(
                { it.day },
                { it.start ?: -1 },
                { it.title.lowercase(java.util.Locale.ROOT) },
                { it.id },
            )
    }
}


internal fun validEventUrl(value: String): Boolean = runCatching {
    val uri = java.net.URI(value)
    uri.scheme?.lowercase(java.util.Locale.ROOT) in setOf("http", "https") &&
        !uri.host.isNullOrBlank() && uri.rawUserInfo == null
}.getOrDefault(false)
