package com.grapsee.calendar

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class CalendarExportTest {
    private val id = "550e8400-e29b-41d4-a716-446655440000"
    private val now = Instant.parse("2026-12-21T04:29:39Z")
    private val saved = Entry(id, "Read the guide", LocalDate.parse("2028-02-29"), null, null, "")

    private fun file(event: Entry = saved, includeNotes: Boolean = false) =
        CalendarExport.bytes(event, includeNotes = includeNotes, exportedAt = now).decodeToString()

    @Test fun allDayUsesExclusiveNextDateAndNoUnrequestedFields() {
        assertEquals(
            listOf(
                "BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Grapsee//Calendar//EN",
                "BEGIN:VEVENT", "UID:$id", "DTSTAMP:20261221T042939Z",
                "DTSTART;VALUE=DATE:20280229", "DTEND;VALUE=DATE:20280301",
                "SUMMARY:Read the guide", "END:VEVENT", "END:VCALENDAR", "",
            ).joinToString("\r\n"),
            file(),
        )
        val yearEdge = file(saved.copy(day = LocalDate.parse("2100-12-31")))
        assertTrue(yearEdge.contains("DTEND;VALUE=DATE:21010101\r\n"))
    }

    @Test fun timedEventHasNoZoneOrOffsetEvenDuringCivilClockTransition() {
        val timed = file(saved.copy(day = LocalDate.parse("2026-03-08"), start = 119, end = 121))
        assertTrue(timed.contains("\r\nDTSTART:20260308T015900\r\nDTEND:20260308T020100\r\n"))
        assertFalse(timed.contains("TZID"))
        assertFalse(timed.contains("VTIMEZONE"))
    }

    @Test fun multilinePunctuationAndInjectedPropertiesStayInsideText() {
        val original = saved.copy(title = "Room, 4; west\\wing", notes = "Bring tea\r\nATTENDEE:fake\rNext\n\u0000")
        val exported = file(original, includeNotes = true)
        assertTrue(exported.contains("\r\nSUMMARY:Room\\, 4\\; west\\\\wing\r\n"))
        assertTrue(exported.contains("\r\nDESCRIPTION:Bring tea\\nATTENDEE:fake\\nNext\\n\uFFFD\r\n"))
        assertFalse(exported.contains("\r\nATTENDEE"))
        assertEquals("Bring tea\r\nATTENDEE:fake\rNext\n\u0000", original.notes)
    }

    @Test fun foldsByUtf8OctetsWithoutSplittingScalars() {
        val unicode = "📖বাংলা".repeat(70)
        val result = file(saved.copy(notes = unicode), includeNotes = true)
        val lines = result.split("\r\n")
        assertTrue(lines.any { it.startsWith(" ") })
        assertTrue(lines.all { it.encodeToByteArray().size <= 75 })
        assertTrue(result.replace("\r\n ", "").contains("\r\nDESCRIPTION:$unicode\r\n"))
        assertFalse(result.contains('\uFFFD'))
    }

    @Test fun notesAreOmittedByDefaultAndOnlyIncludedForOneExplicitExport() {
        val withNotes = saved.copy(notes = "A fictional private note")
        assertEquals(file(saved), file(withNotes))
        assertTrue(file(withNotes, includeNotes = true).contains("\r\nDESCRIPTION:A fictional private note\r\n"))
        assertEquals(file(saved), file(withNotes))
        assertEquals(file(saved), file(saved, includeNotes = true))
    }

    @Test fun repeatedExportKeepsUidAndInvalidDataCannotExport() {
        assertTrue(file(saved.copy(title = "New title")).contains("\r\nUID:$id\r\n"))
        assertThrows(IllegalArgumentException::class.java) { file(saved.copy(start = 10, end = 9)) }
        assertThrows(IllegalArgumentException::class.java) { file(saved.copy(id = "bad\r\nUID:1")) }
    }
}
