package com.grapsee.calendar

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/** Local iCalendar export. Invitations and accounts are never inferred. */
internal object CalendarExport {
    private val date = DateTimeFormatter.BASIC_ISO_DATE.withLocale(Locale.ROOT)
    private val stamp = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'", Locale.ROOT)
        .withZone(ZoneOffset.UTC)
    private val time = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss", Locale.ROOT)
    private val weekday = listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")

    fun bytes(
        event: Entry, includeNotes: Boolean = false, exportedAt: Instant = Instant.now(),
    ): ByteArray = bytesFor(listOf(event), includeNotes, false, exportedAt)

    fun calendar(events: List<Entry>, includeNotes: Boolean = false, includeDetails:Boolean=false): ByteArray =
        bytesFor(events, includeNotes, includeDetails, Instant.now())

    private fun bytesFor(events: List<Entry>, includeNotes: Boolean, includeDetails:Boolean, exportedAt: Instant): ByteArray {
        require(events.isNotEmpty()) { "No saved events." }
        require(events.map { it.id }.distinct().size == events.size) { "Duplicate event identifier." }
        val saved = events.sortedWith(Entry.order)
        saved.forEach { event ->
            require(event.occurrenceDay == null && event.seriesStartDay == null) { "Export the original series." }
            event.validate()
        }
        val zones = saved.filter(::needsLocalZone).groupBy { requireNotNull(it.zoneId) }
        return buildString {
            append("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Grapsee//Calendar//EN\r\n")
            zones.forEach { (zone, entries) ->
                val first = entries.minOf { it.day }
                val last = entries.maxOf { entry ->
                    entry.repeat?.let { it.until ?: CALENDAR_LAST_DAY } ?: entry.day
                }
                zoneLines(calendarZone(zone),first,last).forEach { appendFolded(it) }
            }
            saved.forEach { event -> eventLines(event, includeNotes, includeDetails, exportedAt).forEach { appendFolded(it) } }
            append("END:VCALENDAR\r\n")
        }.encodeToByteArray()
    }

    /**
     * Plain fixed events use UTC when its date agrees with the authored day.
     * Otherwise keep the civil date and IANA zone with a finite VTIMEZONE:
     * don't turn a valid local day into another date or a multi-day import.
     */
    private fun needsLocalZone(event:Entry):Boolean {
        if(event.zoneId==null) return false
        if(event.repeat!=null) return true
        val interval=requireNotNull(lockedEventInterval(event))
        return interval.first.atOffset(ZoneOffset.UTC).toLocalDate() != event.day ||
            interval.second.atOffset(ZoneOffset.UTC).toLocalDate() != event.day
    }

    private fun eventLines(e: Entry, includeNotes: Boolean, includeDetails:Boolean, exportedAt: Instant): List<String> = buildList {
        val uuid = UUID.fromString(e.id).toString()
        require(uuid.equals(e.id, ignoreCase = true)) { "Invalid event identifier." }
        val day = date.format(e.day)
        add("BEGIN:VEVENT")
        add("UID:$uuid")
        add("DTSTAMP:" + stamp.format(exportedAt))
        val start = e.start
        val zone = e.zoneId
        when {
            start == null -> {
                add("DTSTART;VALUE=DATE:$day")
                add("DTEND;VALUE=DATE:" + date.format(e.day.plusDays(1)))
            }
            zone != null && !needsLocalZone(e) -> {
                val interval = requireNotNull(lockedEventInterval(e))
                add("DTSTART:" + stamp.format(interval.first))
                add("DTEND:" + stamp.format(interval.second))
            }
            zone != null -> {
                // Preserve both authored-day boundaries and the recurring
                // wall clock with local values and an explicit definition.
                add("DTSTART;TZID=$zone:" + localTime(day, start))
                add("DTEND;TZID=$zone:" + localTime(day, requireNotNull(e.end)))
            }
            else -> {
                add("DTSTART:" + localTime(day, start))
                add("DTEND:" + localTime(day, requireNotNull(e.end)))
            }
        }
        e.repeat?.let { add("RRULE:" + recurrence(e, it)) }
        add("SUMMARY:" + escape(e.title))
        if (includeNotes && e.notes.isNotEmpty()) add("DESCRIPTION:" + escape(e.notes))
        if(includeDetails && e.location.isNotEmpty()) add("LOCATION:" + escape(e.location))
        if(includeDetails && e.url.isNotEmpty()) add("URL:" + e.url)
        add("END:VEVENT")
    }

    private fun recurrence(event: Entry, rule: CalendarRepeat): String = buildList {
        add("FREQ=" + when (rule.unit) {
            RepeatUnit.DAYS -> "DAILY"
            RepeatUnit.WEEKS -> "WEEKLY"
            RepeatUnit.MONTHS -> "MONTHLY"
            RepeatUnit.YEARS -> "YEARLY"
        })
        if (rule.interval != 1) add("INTERVAL=${rule.interval}")
        when (rule.unit) {
            RepeatUnit.WEEKS -> {
                add("WKST=MO")
                if (rule.weekdays.isNotEmpty()) add("BYDAY=" + rule.weekdays.sorted().joinToString(",") { weekday[it - 1] })
            }
            RepeatUnit.MONTHS -> if (rule.weekdays.isNotEmpty()) {
                val ordinal = (event.day.dayOfMonth - 1) / 7 + 1
                add("BYDAY=$ordinal${weekday[event.day.dayOfWeek.value - 1]}")
            }
            else -> Unit
        }
        val start = event.start
        // Bound the exchange to the date range for which this app and its zone
        // table actually supply occurrences; COUNT is preferred when achievable.
        val count = rule.count
        val end = if (count != null || event.zoneId != null)
            effectiveEventDates(event, event.day, CALENDAR_LAST_DAY).fold(0 to event.day) { a, d -> a.first + 1 to d }
            else 0 to (rule.until ?: CALENDAR_LAST_DAY)
        if (count != null && end.first == count) {
            add("COUNT=$count")
        } else {
            val cutoff = end.second
            val until = when {
                start == null -> date.format(cutoff)
                event.zoneId != null -> stamp.format(requireNotNull(lockedEventInterval(event, cutoff)).first)
                else -> localTime(date.format(cutoff), start)
            }
            add("UNTIL=$until")
        }
    }.joinToString(";")

    private fun zoneLines(zone: ZoneId, firstEvent: LocalDate, lastEvent: LocalDate): List<String> = buildList {
        add("BEGIN:VTIMEZONE")
        add("TZID:${zone.id}")
        val rules = zone.rules
        val baseline = firstEvent.minusYears(1).withDayOfYear(1).atStartOfDay().atZone(zone)
        val end = lastEvent.plusDays(2).atStartOfDay(zone).toInstant()

        fun definition(label: String, dtstart: String, before: ZoneOffset, after: ZoneOffset) {
            add("BEGIN:$label")
            add("DTSTART:$dtstart")
            add("TZOFFSETFROM:" + zoneOffset(before))
            add("TZOFFSETTO:" + zoneOffset(after))
            add("END:$label")
        }

        // Include the observed offset before the first relevant occurrence.
        // VTIMEZONE onset values are local, expressed using TZOFFSETFROM.
        val initial = if (rules.isDaylightSavings(baseline.toInstant())) "DAYLIGHT" else "STANDARD"
        definition(initial, time.format(baseline), baseline.offset, baseline.offset)
        var transition = rules.nextTransition(baseline.toInstant())
        while (transition != null && transition.instant < end) {
            val label = if (rules.isDaylightSavings(transition.instant)) "DAYLIGHT" else "STANDARD"
            definition(label, time.format(transition.dateTimeBefore), transition.offsetBefore, transition.offsetAfter)
            transition = rules.nextTransition(transition.instant)
        }
        add("END:VTIMEZONE")
    }

    private fun zoneOffset(offset: ZoneOffset): String {
        val absolute = kotlin.math.abs(offset.totalSeconds)
        return (if (offset.totalSeconds < 0) "-" else "+") +
            String.format(Locale.ROOT, "%02d%02d", absolute / 3600, absolute / 60 % 60) +
            (if (absolute % 60 == 0) "" else String.format(Locale.ROOT, "%02d", absolute % 60))
    }

    private fun localTime(day: String, minutes: Int) =
        day + "T" + (minutes / 60).toString().padStart(2, '0') +
            (minutes % 60).toString().padStart(2, '0') + "00"

    private fun escape(value: String) = buildString {
        val normalized = value.replace("\r\n", "\n").replace("\r", "\n")
        normalized.codePoints().forEach { point ->
            when (point) {
                '\n'.code -> append("\\n")
                '\\'.code, ';'.code, ','.code -> append('\\').appendCodePoint(point)
                '\t'.code -> append('\t')
                in 0..31, 127, in 0xD800..0xDFFF -> append('\uFFFD')
                else -> appendCodePoint(point)
            }
        }
    }

    private fun StringBuilder.appendFolded(line: String) {
        var count = 0
        line.codePoints().forEach { point ->
            val width = when {
                point <= 0x7F -> 1
                point <= 0x7FF -> 2
                point <= 0xFFFF -> 3
                else -> 4
            }
            if (count + width > 75) {
                append("\r\n ")
                count = 1
            }
            appendCodePoint(point)
            count += width
        }
        append("\r\n")
    }
}
