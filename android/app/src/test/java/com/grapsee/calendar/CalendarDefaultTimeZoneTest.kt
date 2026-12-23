package com.grapsee.calendar

import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CalendarDefaultTimeZoneTest {
    private val day=LocalDate.of(2027,1,12)
    @Test fun defaultIsBackwardCompatibleAndStrict() {
        val base=CalendarWorkspaceCodec.encode(CalendarWorkspace())
        val legacy=JSONObject(base).apply { remove("defaultTimeZoneId") }
        assertNull(CalendarWorkspaceCodec.decode(legacy.toString()).defaultTimeZoneId)
        val locked=CalendarWorkspace(defaultTimeZoneId="Asia/Dhaka")
        assertEquals(locked,CalendarWorkspaceCodec.decode(CalendarWorkspaceCodec.encode(locked)))
        assertNull(CalendarWorkspaceCodec.decode(CalendarWorkspaceCodec.encode(locked.copy(defaultTimeZoneId=null))).defaultTimeZoneId)
        for(bad in listOf(42,"Not/AZone","")) {
            try { CalendarWorkspaceCodec.decode(JSONObject(base).put("defaultTimeZoneId",bad).toString()); fail("Accepted invalid zone") }
            catch(expected:IllegalArgumentException) {} catch(expected:IllegalStateException) {}
        }
    }
    @Test fun quickAddUsesDefaultForTimedButNeverAllDay() {
        val locked=CalendarWorkspace(defaultTimeZoneId="Asia/Dhaka")
        val timed=parseCalendarQuickAdd("Planning 10am",day,day,locked).entry!!
        assertEquals("Asia/Dhaka",timed.zoneId)
        assertEquals(600,timed.start)
        assertNull(parseCalendarQuickAdd("Planning all-day",day,day,locked).entry!!.zoneId)
        assertNull(parseCalendarQuickAdd("Planning 10am",day,day,CalendarWorkspace()).entry!!.zoneId)
    }
    @Test fun lockedDefaultRejectsNonexistentWallTimeWithoutSilentlyFloating() {
        val gap=LocalDate.of(2027,3,14)
        val locked=CalendarWorkspace(defaultTimeZoneId="America/New_York")
        assertNull(parseCalendarQuickAdd("Planning 2:30am",gap,gap,locked).entry)
        assertNotNull(parseCalendarQuickAdd("Planning 2:30am",gap,gap,CalendarWorkspace()).entry)
    }
}
