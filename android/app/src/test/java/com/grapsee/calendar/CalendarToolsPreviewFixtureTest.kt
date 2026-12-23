package com.grapsee.calendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarToolsPreviewFixtureTest {
    @Test fun designReviewHasThreeUpcomingAndTwoArchivedRealRecords() {
        val matches = calendarWorkspacePreviewEvents().filter {
            it.title.contains(calendarWorkspacePreviewQuery, ignoreCase = true)
        }
        val upcoming = matches.filter { it.day >= calendarWorkspacePreviewDay }
        assertEquals(3, upcoming.size)
        assertEquals(2, matches.size - upcoming.size)
        assertEquals(calendarWorkspacePreviewTitle, upcoming.first().title)
        assertEquals(calendarWorkspacePreviewDay, upcoming.first().day)
        assertEquals(90, upcoming.first().end!! - upcoming.first().start!!)
        assertTrue(upcoming.first().location.isNotBlank())
        assertTrue(upcoming.first().url.startsWith("https://example.org/"))
    }

    @Test fun previewCalendarsUseActualRecordsAndRealFilterMembership() {
        val state = calendarWorkspacePreviewDefaults()
        val events = calendarWorkspacePreviewEvents()
        assertEquals(state.calendars.map { it.id }.toSet(), events.map { it.bucketId }.toSet())
        assertEquals(mapOf("work" to 48, "personal" to 32, "focus" to 18, "family" to 11, "general" to 5),
            events.groupingBy { it.bucketId }.eachCount())
        val workMode = state.focusSets.single { it.id == state.activeFocus }
        assertEquals(workMode.calendarIds, events.filter(state::shows).map { it.bucketId }.toSet())
        assertFalse(state.shows(events.first { it.bucketId == "general" }))
    }

    @Test fun previewTemplatesAndDefaultsRoundTripWithoutChangingNormalDefaults() {
        val preview = calendarWorkspacePreviewDefaults()
        assertEquals(preview, CalendarWorkspaceCodec.decode(CalendarWorkspaceCodec.encode(preview)))
        val popular = preview.templates.filter { it.uses > 0 }
        assertEquals(4, popular.size)
        assertEquals(3, preview.templates.size - popular.size)
        assertTrue(popular.first().notes.length > 60)
        assertEquals("work", popular.first().draft(calendarWorkspacePreviewDay, "test-id").validate().bucketId)
        assertTrue(CalendarWorkspace().templates.isEmpty())
        assertNull(CalendarWorkspace().activeFocus)
    }

    @Test fun fixtureIDsStayDeterministicAndUnique() {
        val events = calendarWorkspacePreviewEvents()
        assertEquals(events, calendarWorkspacePreviewEvents())
        assertEquals(events.size, events.map { it.id }.distinct().size)
        events.forEach { assertEquals(it, it.validate()) }
    }
}
