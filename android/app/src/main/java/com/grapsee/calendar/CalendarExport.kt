package com.grapsee.calendar

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/** One saved event; deliberately no invitation, recurrence, or account identifiers. */
internal object CalendarExport {
    private val date = DateTimeFormatter.BASIC_ISO_DATE.withLocale(Locale.ROOT)
    private val stamp = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'", Locale.ROOT)
        .withZone(ZoneOffset.UTC)

    fun bytes(
        event: Entry,
        includeNotes: Boolean = false,
        exportedAt: Instant = Instant.now(),
    ): ByteArray {
        val e = event.validate()
        val uuid = UUID.fromString(e.id).toString()
        require(uuid.equals(e.id, ignoreCase = true)) { "Invalid event identifier." }
        val day = date.format(e.day)
        val lines = buildList {
            add("BEGIN:VCALENDAR")
            add("VERSION:2.0")
            add("PRODID:-//Grapsee//Calendar//EN")
            add("BEGIN:VEVENT")
            add("UID:$uuid")
            add("DTSTAMP:" + stamp.format(exportedAt))
            val start = e.start
            if (start == null) {
                add("DTSTART;VALUE=DATE:$day")
                add("DTEND;VALUE=DATE:" + date.format(e.day.plusDays(1)))
            } else {
                add("DTSTART:" + localTime(day, start))
                add("DTEND:" + localTime(day, requireNotNull(e.end)))
            }
            add("SUMMARY:" + escape(e.title))
            if (includeNotes && e.notes.isNotEmpty()) add("DESCRIPTION:" + escape(e.notes))
            add("END:VEVENT")
            add("END:VCALENDAR")
        }
        return buildString { lines.forEach { appendFolded(it) } }.encodeToByteArray()
    }

    fun calendar(events: List<Entry>, includeNotes: Boolean = false): ByteArray {
        require(events.isNotEmpty()) { "No saved events." }
        val exportedAt = Instant.now()
        return buildString {
            append("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Grapsee//Calendar//EN\r\n")
            events.sortedWith(Entry.order).forEach { event ->
                val one = bytes(event, includeNotes, exportedAt).decodeToString()
                append(one.substring(one.indexOf("BEGIN:VEVENT\r\n"), one.lastIndexOf("END:VCALENDAR\r\n")))
            }
            append("END:VCALENDAR\r\n")
        }.encodeToByteArray()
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
