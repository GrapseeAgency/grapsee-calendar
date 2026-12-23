package com.grapsee.calendar

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class CalendarQuickAddTest {
    private val today=LocalDate.of(2027,1,10)
    private val state=CalendarWorkspace(defaultDuration=60)
    private fun parse(s:String)=parseCalendarQuickAdd(s,today,today,state,"quick-test")
    @Test fun explicitRangeLocationAndTagBecomeRealFields() {
        val result=parse("Design review next Tuesday 10am to 11:30am at Studio B / Meet #work")
        val event=requireNotNull(result.entry) {result.issue.orEmpty()}
        assertEquals("Design review",event.title)
        assertEquals(LocalDate.of(2027,1,12),event.day)
        assertEquals(600,event.start);assertEquals(690,event.end)
        assertEquals("Studio B / Meet",event.location);assertEquals("work",event.calendarId)
        assertEquals("",event.url);assertNull(event.repeat)
    }
    @Test fun sampleHintsCreateDeterministicScheduleAndPreserveLiteralTitle() {
        val lunch=requireNotNull(parse("Lunch tomorrow at 1pm with a colleague").entry)
        assertEquals("Lunch with a colleague",lunch.title)
        assertEquals(today.plusDays(1),lunch.day);assertEquals(780,lunch.start);assertEquals(840,lunch.end)
        val focus=requireNotNull(parse("Deep Work 9-11am tomorrow /focus").entry)
        assertEquals(540,focus.start);assertEquals(660,focus.end);assertEquals("focus",focus.bucketId)
        val flight=requireNotNull(parse("All-day trip Jan 24").entry)
        assertEquals(LocalDate.of(2027,1,24),flight.day);assertNull(flight.start);assertNull(flight.end)
    }
    @Test fun weeklyRulesChooseFirstApplicableDateAndKeepAllWeekdays() {
        val gym=requireNotNull(parse("Gym every Mon, Wed, Fri 6pm #personal").entry)
        assertEquals(LocalDate.of(2027,1,11),gym.day);assertEquals(1080,gym.start)
        assertEquals(CalendarRepeat(RepeatUnit.WEEKS,weekdays=setOf(1,3,5)),gym.repeat)
        assertNull(parse("Gym every Mon Jan 12 6pm").entry)
    }
    @Test fun ambiguousOrInvalidSyntaxDoesNotGenerateAnEvent() {
        listOf("Review at 1","Review tomorrow today","Review 11pm to 1am",
            "Review 1pm #madeup", "Review every month 10am", "Review all-day at 10am",
            "Review Feb 30", "Review 10:97am").forEach { text ->
            val result=parse(text)
            assertNull(text,result.entry);assertFalse(text,result.issue.isNullOrBlank())
        }
    }
    @Test fun selectedDateDefaultAndCustomCalendarAreReal() {
        val selected=today.plusDays(3)
        val custom=CalendarBucket("project","My Project",EventCategory.FOCUS)
        val context=state.copy(calendars=state.calendars+custom,defaultCalendarId="project")
        val plain=requireNotNull(parseCalendarQuickAdd("Write report",today,selected,context,"quick-plain").entry)
        assertEquals(selected,plain.day);assertEquals("project",plain.bucketId);assertNull(plain.start)
        val customTagged=requireNotNull(parseCalendarQuickAdd("Write report 14:00 #my-project",today,selected,context,"quick-tag").entry)
        assertEquals("project",customTagged.bucketId);assertEquals(840,customTagged.start)
    }
}
