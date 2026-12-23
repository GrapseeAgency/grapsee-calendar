package com.grapsee.calendar

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class CalendarScheduleRulesTest {
    private fun d(value: String) = LocalDate.parse(value)
    private val anchor = d("2027-01-12")
    private val event = Entry("cb4736b1-1d38-4a28-ac40-e043b4fcdaa5", "Real recurrence", anchor, 600, 690, "Local note")

    @Test fun weeklyReferenceIs51TuesdayOccurrencesIncludingBothEnds() {
        val end = d("2027-12-28")
        val days = repeatDates(anchor, CalendarRepeat(RepeatUnit.WEEKS, weekdays = setOf(2), until = end), anchor, end)
        assertEquals(51, days.size); assertEquals(anchor, days.first()); assertEquals(end, days.last())
        assertTrue(days.all { it.dayOfWeek.value == 2 })
    }

    @Test fun weeklyMultipleDaysUsesMondayAndCountsBeforeViewWindow() {
        val rule = CalendarRepeat(RepeatUnit.WEEKS, interval = 2, weekdays = setOf(1,2,5), count = 5)
        assertEquals(listOf(anchor, d("2027-01-15"), d("2027-01-25"), d("2027-01-26"), d("2027-01-29")),
            repeatDates(anchor, rule, d("2027-01-01"), d("2027-02-28")))
        assertEquals(listOf(d("2027-01-26"), d("2027-01-29")),
            repeatDates(anchor, rule, d("2027-01-26"), d("2027-12-31")))
    }

    @Test fun monthlyNumericAndOrdinalRulesSkipImpossibleDates() {
        val start = d("2027-01-31")
        assertEquals(listOf(start, d("2027-03-31"), d("2027-05-31")),
            repeatDates(start, CalendarRepeat(RepeatUnit.MONTHS), start, d("2027-06-30")))
        assertEquals(listOf(anchor, d("2027-02-09"), d("2027-03-09")),
            repeatDates(anchor, CalendarRepeat(RepeatUnit.MONTHS, weekdays = setOf(2), count = 3), anchor, d("2027-04-30")))
        assertEquals(listOf(start, d("2027-05-30")),
            repeatDates(start, CalendarRepeat(RepeatUnit.MONTHS, weekdays = setOf(7)), start, d("2027-06-30")))
    }

    @Test fun february29AndLongDateRangesRemainBounded() {
        val leap = d("2028-02-29")
        assertEquals(listOf(leap, d("2032-02-29"), d("2036-02-29")),
            repeatDates(leap, CalendarRepeat(RepeatUnit.YEARS, count = 3), leap, d("2040-12-31")))
        val floor = d("2100-12-30")
        assertEquals(listOf(floor, CALENDAR_LAST_DAY),
            repeatDates(CALENDAR_FIRST_DAY, CalendarRepeat(RepeatUnit.DAYS), floor, LocalDate.MAX))
        assertTrue(repeatDates(anchor, CalendarRepeat(RepeatUnit.DAYS), floor, anchor).isEmpty())
    }

    @Test fun unsupportedRuleShapesAreRejected() {
        val bad = listOf(
            CalendarRepeat(RepeatUnit.DAYS, interval = 0), CalendarRepeat(RepeatUnit.DAYS, interval = 367),
            CalendarRepeat(RepeatUnit.WEEKS, weekdays = setOf(0,2)), CalendarRepeat(RepeatUnit.WEEKS, weekdays = setOf(3)),
            CalendarRepeat(RepeatUnit.YEARS, weekdays = setOf(2)), CalendarRepeat(RepeatUnit.MONTHS, weekdays = setOf(1,2)),
            CalendarRepeat(RepeatUnit.DAYS, count = 0), CalendarRepeat(RepeatUnit.DAYS, count = 10001),
            CalendarRepeat(RepeatUnit.DAYS, until = anchor.minusDays(1)),
            CalendarRepeat(RepeatUnit.DAYS, count = 1, until = anchor),
        )
        bad.forEach { assertTrue(runCatching { it.validate(anchor) }.isFailure) }
    }

    @Test fun clockIsLockedToZoneAndEarliestAmbiguousInstant() {
        val autumn = event.copy(day = d("2027-11-07"), start = 90, end = 150, zoneId = "America/New_York").validate()
        val (start, end) = requireNotNull(lockedEventInterval(autumn))
        assertEquals(Instant.parse("2027-11-07T05:30:00Z"), start)
        assertEquals(Duration.ofHours(2), Duration.between(start, end))
        val dhaka = event.copy(zoneId = "Asia/Dhaka").validate()
        assertEquals(Instant.parse("2027-01-12T04:00:00Z"), lockedEventInterval(dhaka)?.first)
        assertNull(lockedEventInterval(event))
        assertTrue(runCatching { event.copy(zoneId = "+06:00").validate() }.isFailure)
        assertTrue(runCatching { event.copy(zoneId = "Asia/Dhaka", start = null, end = null).validate() }.isFailure)
    }

    @Test fun nonexistentRepeatStartsAreSkippedAndDoNotConsumeCount() {
        val first = d("2027-03-13")
        val series = event.copy(day = first, start = 150, end = 210, zoneId = "America/New_York",
            repeat = CalendarRepeat(RepeatUnit.DAYS, count = 3)).validate()
        val days = occurrencesBetween(listOf(series), first, d("2027-03-17"))
        assertEquals(listOf(first, d("2027-03-15"), d("2027-03-16")), days.map { it.day })
        assertEquals(Instant.parse("2027-03-15T06:30:00Z"), lockedEventInterval(days[1])?.first)
        assertTrue(runCatching { series.copy(day = d("2027-03-14")).validate() }.isFailure)
        assertEquals(series.id, days[1].id)
        assertNotEquals(days[1].occurrenceKey, days[2].occurrenceKey)
        assertNull(days.first().occurrenceDay)
        assertTrue(runCatching { Codec.encode(listOf(days[1])) }.isFailure)
        assertTrue(runCatching { CalendarExport.bytes(days[1]) }.isFailure)
    }

    @Test fun strictCodecKeepsLegacyAndNewScheduleButRejectsInvalidFields() {
        val old = Codec.decode("""{"version":1,"events":[{"id":"old","title":"Old event","day":"2027-01-12","start":600,"end":690,"notes":""}]}""").single()
        assertNull(old.zoneId); assertNull(old.repeat)
        val recurring = event.copy(zoneId = "Asia/Dhaka",
            repeat = CalendarRepeat(RepeatUnit.WEEKS, weekdays = setOf(2,5), interval = 2, count = 7))
        val encoded = Codec.encode(listOf(recurring))
        assertEquals(recurring, Codec.decode(encoded).single())
        for (bad in listOf(encoded.replace("Asia/Dhaka", "Fake/Dhaka"),
            encoded.replace(""""count":7""", """"count":"7""""),
            encoded.replace(""""interval":2""", """"interval":2.9"""),
            encoded.replace(""""weekdays":[2,5]""", """"weekdays":["2",5]"""))) {
            assertTrue("Changed data must fail: $bad", runCatching { Codec.decode(bad) }.isFailure)
        }
    }

    @Test fun rfcExportKeepsFixedInstantForOneOffAndZoneForRepeats() {
        val fixed = event.copy(zoneId = "Asia/Dhaka")
        val one = CalendarExport.bytes(fixed).decodeToString()
        assertTrue(one.contains("DTSTART:20270112T040000Z\r\n"))
        assertTrue(one.contains("DTEND:20270112T053000Z\r\n"))
        assertFalse(one.contains("BEGIN:VTIMEZONE"))
        val series = fixed.copy(zoneId = "America/New_York", repeat = CalendarRepeat(RepeatUnit.WEEKS,
            weekdays = setOf(2), until = d("2027-12-28")))
        val second = series.copy(id = "faa67fb8-d9bd-490f-8d52-53f04d479b28")
        val ics = CalendarExport.calendar(listOf(series, second)).decodeToString().replace("\r\n ", "")
        assertEquals(1, Regex("BEGIN:VTIMEZONE").findAll(ics).count())
        assertEquals(2, Regex("BEGIN:VEVENT").findAll(ics).count())
        assertTrue(ics.contains("DTSTART;TZID=America/New_York:20270112T100000\r\n"))
        assertTrue(ics.contains("RRULE:FREQ=WEEKLY;WKST=MO;BYDAY=TU;UNTIL=20271228T150000Z\r\n"))
        assertTrue(ics.contains("TZOFFSETFROM:-0500\r\nTZOFFSETTO:-0400\r\n"))
        assertFalse(ics.contains("Local note"))
    }

    @Test fun rfcRepeatUsesCompatibleUntilTypesAndOrdinal() {
        val allDay = event.copy(start = null, end = null, repeat = CalendarRepeat(RepeatUnit.DAYS, until = anchor))
        assertTrue(CalendarExport.bytes(allDay).decodeToString().contains("RRULE:FREQ=DAILY;UNTIL=20270112\r\n"))
        val floating = event.copy(repeat = CalendarRepeat(RepeatUnit.MONTHS, weekdays = setOf(2), count = 8))
        assertTrue(CalendarExport.bytes(floating).decodeToString().contains("RRULE:FREQ=MONTHLY;BYDAY=2TU;COUNT=8\r\n"))
    }
}
