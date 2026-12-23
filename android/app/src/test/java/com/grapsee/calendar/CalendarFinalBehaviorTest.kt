package com.grapsee.calendar

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CalendarFinalBehaviorTest {
    private val utc = ZoneId.of("UTC")
    private val dhaka = ZoneId.of("Asia/Dhaka")
    private val day = LocalDate.of(2027, 1, 12)
    @Test fun nextFreeResolvesDifferentAuthoredDateAndZone() {
        val event = Entry.create("Test", day.minusDays(1), 23*60, 23*60+45, "", zoneId="UTC")
        assertEquals(345, calendarNextTimedOpening(listOf(event),day,285,30,null,"Asia/Dhaka",utc))
        assertEquals(300, calendarNextTimedOpening(listOf(event),day,285,30,event.id,"Asia/Dhaka",utc))
    }
    @Test fun nextFreeDoesNotOfferMissingSpringWallTime() {
        val spring = LocalDate.of(2027,3,14)
        assertEquals(180, calendarNextTimedOpening(emptyList(),spring,105,30,null,"America/New_York",utc))
    }
    @Test fun allDayOccupancyUsesActualDeviceDay() {
        val event = Entry.create("All day",day,null,null,"")
        assertNull(calendarNextTimedOpening(listOf(event),day,480,30,null,null,utc))
    }
    @Test fun recurringOlderSeriesStillFindsDistantNextOccurrence() {
        val event=Entry.create("Sparse", day, 540,600,"",repeat=CalendarRepeat(RepeatUnit.YEARS,interval=3))
        assertEquals(day.plusYears(3),firstDeviceOccurrenceAfter(event,day.plusYears(1),dhaka).single().day)
    }
    @Test fun countEndsSeriesBeforeDistantWindow() {
        val event=Entry.create("Finite",day,540,600,"",repeat=CalendarRepeat(RepeatUnit.YEARS,count=2))
        assertTrue(firstDeviceOccurrenceAfter(event,day.plusYears(1),utc).isEmpty())
    }

    @Test fun importedRepeatEndBeforeDailyStartExcludesThatDate() {
        fun parse(start: String, end: String, cutoff: String): Entry =
            importCalendarIcs("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VEVENT\r\nUID:fictional\r\nSUMMARY:Test\r\nDTSTART$start\r\nDTEND$end\r\nRRULE:FREQ=DAILY;UNTIL=$cutoff\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n").single()
        val local = parse(":20270112T100000",":20270112T110000","20270114T095900")
        val locked = parse(";TZID=Asia/Dhaka:20270112T100000",";TZID=Asia/Dhaka:20270112T110000","20270114T035900Z")
        val inclusive = parse(";TZID=Asia/Dhaka:20270112T100000",";TZID=Asia/Dhaka:20270112T110000","20270114T040000Z")
        assertEquals(day.plusDays(1),local.repeat?.until)
        assertEquals(day.plusDays(1),locked.repeat?.until)
        assertEquals(day.plusDays(2),inclusive.repeat?.until)
        assertThrows(IllegalArgumentException::class.java) {
            parse(":20270112T100000",":20270112T110000","20270114")
        }
    }

    @Test fun importedEndOfDaySecondsPreserveIphoneRepeatDates() {
        val event=Entry.create("Synthetic",day,600,660,"",repeat=CalendarRepeat(RepeatUnit.DAYS,until=day.plusDays(2)))
        val encoded=CalendarExport.calendar(listOf(event)).decodeToString()
        val iphone=encoded.replace(Regex("UNTIL=[0-9]{8}T[0-9]{6}"),"UNTIL=20270114T235959")
        assertEquals(day.plusDays(2),importCalendarIcs(iphone).single().repeat?.until)
    }

    @Test fun foreignZoneRedefinitionAndCancellationCannotBecomeActiveEvents() {
        val event=Entry.create("Synthetic",day,600,660,"",zoneId="Asia/Dhaka",
            repeat=CalendarRepeat(RepeatUnit.DAYS,count=2))
        val good=CalendarExport.calendar(listOf(event)).decodeToString()
        assertEquals(event.zoneId,importCalendarIcs(good).single().zoneId)
        val changed=good.replaceFirst("TZOFFSETTO:+0600","TZOFFSETTO:+0500")
        assertThrows(IllegalArgumentException::class.java) { importCalendarIcs(changed) }
        assertThrows(IllegalArgumentException::class.java) {
            importCalendarIcs(good.replace("END:VEVENT","STATUS:CANCELLED\r\nEND:VEVENT"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            importCalendarIcs(good.replace("END:VEVENT","TRANSP:TRANSPARENT\r\nEND:VEVENT"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            importCalendarIcs(good.replace("BEGIN:VEVENT","METHOD:REQUEST\r\nBEGIN:VEVENT"))
        }
    }

    @Test fun incompleteFiniteZoneDefinitionCannotHideRequiredClockShift() {
        val event=Entry.create("Synthetic",day,600,660,"",zoneId="America/New_York",
            repeat=CalendarRepeat(RepeatUnit.WEEKS,count=20))
        val good=CalendarExport.calendar(listOf(event)).decodeToString()
        assertEquals(event.zoneId,importCalendarIcs(good).single().zoneId)
        val transition=Regex("BEGIN:DAYLIGHT\r\nDTSTART:[^\r\n]+\r\nTZOFFSETFROM:[^\r\n]+\r\nTZOFFSETTO:[^\r\n]+\r\nEND:DAYLIGHT\r\n")
        val range=transition.find(good)!!.range
        val changed=good.removeRange(range)
        assertThrows(IllegalArgumentException::class.java) { importCalendarIcs(changed) }
    }
}
