package com.grapsee.calendar

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class CalendarZonedExchangeTest {
    private fun day(value:String)=LocalDate.parse(value)
    private fun event(date:String,start:Int,end:Int,zone:String)=Entry(
        "e2e0dbbf-88da-4cc4-8c41-a21d380d6935","Synthetic schedule",day(date),start,end,
        "PRIVATE_NOTES_XYZ",EventCategory.WORK,"PRIVATE_ROOM_XYZ","https://example.org/PRIVATE_URL_XYZ","work",zoneId=zone
    )
    private val all = CalendarDataSelection(setOf("work"))
    private fun at(date:String,json:Boolean=false)=all.copy(start=day(date),end=day(date),json=json)

    @Test fun ownIcsRoundTripsAuthorDayAndZoneWhenUtcWouldChangeDates() {
        val fixtures = listOf(
            event("2027-01-12",330,390,"Asia/Dhaka"),      // 23:30–00:30 UTC
            event("2027-01-12",1110,1170,"America/New_York"), // 23:30–00:30 UTC
            event("2027-01-12",1230,1290,"America/New_York"), // both endpoints next UTC day
        )
        val known=Instant.parse("2027-01-11T23:30:00Z") to Instant.parse("2027-01-12T00:30:00Z")
        for (row in fixtures) {
            val payload=makeCalendarFile(listOf(row),all).decodeToString()
            assertFalse(payload.contains("PRIVATE_"))
            val imported=importCalendarIcs(payload).single()
            assertTrue(payload.contains("DTSTART;TZID=${row.zoneId}:"))
            assertEquals(1,Regex("BEGIN:VTIMEZONE").findAll(payload).count())
            assertEquals(row.day,imported.day)
            assertEquals(row.zoneId,imported.zoneId)
            assertEquals(row.start,imported.start)
            assertEquals(row.end,imported.end)
            assertEquals(lockedEventInterval(row),lockedEventInterval(imported))
            // Only Dhaka's crossing starts on the preceding UTC date.
            if(row.zoneId=="Asia/Dhaka") assertEquals(known,lockedEventInterval(imported))
        }
    }

    @Test fun boundedZonedSpringRepeatRetainsExactIntervalWithoutPrivateFieldsOrRrule() {
        val saved=event("2027-03-13",90,150,"America/New_York").copy(repeat=CalendarRepeat(RepeatUnit.DAYS,count=3))
        val spring=day("2027-03-14")
        val captured=requireNotNull(lockedEventInterval(saved,spring))
        val json=Codec.decode(makeCalendarFile(listOf(saved),at(spring.toString(),json=true)).decodeToString()).single()
        assertEquals(spring,json.day)
        assertEquals(90,json.start)
        assertEquals(210,json.end)
        assertEquals("America/New_York",json.zoneId)
        assertNull(json.repeat)
        assertNotEquals(saved.id,json.id)
        assertEquals(captured,lockedEventInterval(json))
        val ics=makeCalendarFile(listOf(saved),at(spring.toString())).decodeToString()
        assertFalse(ics.contains("RRULE"))
        assertFalse(ics.contains("PRIVATE_"))
        val imported=importCalendarIcs(ics).single()
        assertEquals(json.id,imported.id)
        assertEquals(captured,lockedEventInterval(imported))
    }

    @Test fun boundedAmbiguousFallOccurrenceNeverSilentlyChangesDuration() {
        val saved=event("2027-11-06",90,150,"America/New_York").copy(repeat=CalendarRepeat(RepeatUnit.DAYS,count=2))
        val fall=day("2027-11-07")
        val interval=Instant.parse("2027-11-07T05:30:00Z") to Instant.parse("2027-11-07T06:30:00Z")
        assertEquals(interval,lockedEventInterval(saved,fall))
        val json=Codec.decode(makeCalendarFile(listOf(saved),at(fall.toString(),json=true)).decodeToString()).single()
        assertEquals(interval,lockedEventInterval(json))
        assertEquals("UTC",json.zoneId)
        val ics=importCalendarIcs(makeCalendarFile(listOf(saved),at(fall.toString())).decodeToString()).single()
        assertEquals(json.id,ics.id)
        assertEquals(interval,lockedEventInterval(ics))
    }

    @Test fun malformedOrGenuinelyCrossDayImportsAreStillTransactionalRejects() {
        val raw="BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VEVENT\r\n" +
            "UID:fictional-malformed\r\nSUMMARY:Fictional check\r\n" +
            "DTSTART;TZID=Asia/Dhaka:20270112T053000\r\n" +
            "DTEND;TZID=Asia/Dhaka:20270112T063000\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"
        val multiDay=raw.replace("DTEND;TZID=Asia/Dhaka:20270112T063000","DTEND;TZID=Asia/Dhaka:20270113T063000")
        assertThrows(IllegalArgumentException::class.java){importCalendarIcs(multiDay)}
        val conflicting=raw.replace("DTSTART;TZID=Asia/Dhaka:20270112T053000","DTSTART;TZID=Asia/Dhaka:20270112T053000Z")
        assertThrows(IllegalArgumentException::class.java){importCalendarIcs(conflicting)}
        val late = event("2027-01-12",1380,1410,"Asia/Dhaka")
        assertEquals(lockedEventInterval(late),lockedEventInterval(importCalendarIcs(
            makeCalendarFile(listOf(late),all).decodeToString()).single()))
    }

    @Test fun exactIntervalSpanningDatesInBothRepresentationsFailsClearly() {
        val series=event("2027-03-13",90,1410,"America/New_York")
            .copy(repeat=CalendarRepeat(RepeatUnit.DAYS,count=2))
        for(json in listOf(false,true)) {
            val rejected=assertThrows(IllegalArgumentException::class.java) {
                makeCalendarFile(listOf(series),at("2027-03-14",json=json))
            }
            assertTrue(rejected.message.orEmpty().contains("Export the whole series"))
        }
        assertTrue(makeCalendarFile(listOf(series),all).decodeToString().contains("RRULE:"))
    }

}
