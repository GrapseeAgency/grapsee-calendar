package com.grapsee.calendar

import java.io.ByteArrayInputStream
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class CalendarDataFilesTest {
    private val tuesday=LocalDate.of(2027,1,12)
    private val event=Entry("19c8eed3-0bbc-4fff-9f05-b9f947a50962","Sample work event",tuesday,600,690,
        "Private notes",EventCategory.WORK,"Fictional studio","https://example.org/room","work")

    @Test fun scopedIcsOmitsPrivateFieldsByDefaultAndAllowsExplicitOptIn() {
        val selection=CalendarDataSelection(setOf("work"))
        val open=makeCalendarFile(listOf(event),selection).decodeToString()
        assertFalse(open.contains("Private notes"))
        assertFalse(open.contains("Fictional studio"))
        assertFalse(open.contains("example.org"))
        val shared=makeCalendarFile(listOf(event),selection.copy(includeNotes=true,includeDetails=true)).decodeToString()
        val loaded=importCalendarIcs(shared).single()
        assertEquals(event.day,loaded.day)
        assertEquals(event.start,loaded.start)
        assertEquals(event.location,loaded.location)
        assertEquals(event.notes,loaded.notes)
        assertEquals(event.url,loaded.url)
        assertEquals(event.id,loaded.id)
    }

    @Test fun boundedDateExportUsesOnlyOccurrencesInRangeWithDistinctLocalIds() {
        val repeat=event.copy(repeat=CalendarRepeat(RepeatUnit.WEEKS,count=4))
        val s=CalendarDataSelection(setOf("work"),tuesday.plusDays(6),tuesday.plusDays(15))
        val chosen=selectedCalendarEvents(listOf(repeat),s)
        assertEquals(listOf(tuesday.plusDays(7),tuesday.plusDays(14)),chosen.map{it.day})
        assertTrue(chosen.all{it.repeat==null && it.id!=repeat.id})
        assertEquals(2,chosen.map{it.id}.toSet().size)
        assertFalse(makeCalendarFile(listOf(repeat),s).decodeToString().contains("RRULE:"))
        assertTrue(makeCalendarFile(listOf(repeat),s.copy(start=null,end=null)).decodeToString().contains("RRULE:"))
    }

    @Test fun lockedWeeklyRuleImportsTheSameLocalAnchorAndDates() {
        val r=event.copy(repeat=CalendarRepeat(RepeatUnit.WEEKS,weekdays=setOf(2),count=3),zoneId="Asia/Dhaka")
        val parsed=importCalendarIcs(CalendarExport.calendar(listOf(r)).decodeToString()).single()
        assertEquals("Asia/Dhaka",parsed.zoneId)
        assertEquals(r.repeat,parsed.repeat)
        assertEquals(lockedEventInterval(r),lockedEventInterval(parsed))
    }

    @Test fun conditionsThatChangeMeaningRejectWholeImport() {
        val raw=CalendarExport.calendar(listOf(event)).decodeToString()
        val exceptions=raw.replace("END:VEVENT","EXDATE:20270112T100000\r\nEND:VEVENT")
        assertThrows(IllegalArgumentException::class.java){importCalendarIcs(exceptions)}
        val spansDays=raw.replace("DTEND:20270112T113000","DTEND:20270113T113000")
        assertThrows(IllegalArgumentException::class.java){importCalendarIcs(spansDays)}
        assertThrows(IllegalArgumentException::class.java){ByteArrayInputStream(ByteArray(4*1024*1024+1)).use{it.readCalendarFile()}}
    }

    @Test fun jsonScopesPrivacyAndNeverAddsCalendarsOutsideChoice() {
        val personal=event.copy(id="e97071ed-4150-46a7-9ed4-96d2da7dfcc8",calendarId="personal")
        val uploaded=Codec.decode(makeCalendarFile(listOf(event,personal),CalendarDataSelection(setOf("personal"),json=true)).decodeToString())
        assertEquals("personal",uploaded.single().calendarId)
        assertTrue(uploaded.single().notes.isBlank())
        assertTrue(uploaded.single().location.isBlank())
    }
}
