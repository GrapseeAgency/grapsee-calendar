package com.grapsee.calendar

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CalendarAppearanceSettingsTest {
    @Test fun allAppearanceCombinationsRoundTripWithoutChangingOtherSavedPreferences() {
        val existing=CalendarWorkspace(
            startOnSunday=false,clock24=false,defaultDuration=90,theme="dark",defaultCalendarId="work",
            showWeekNumbers=true,autoBackup=true,
            links=CalendarLinkPreferences(videoProvider="zoom",recentVenues=listOf("Synthetic room")),
            notice=NoticePreferences(firstLead=30,quietStart=1320,quietEnd=420),
        )
        for(type in listOf("compact","standard","large"))for(grid in listOf("dots","labels"))for(palette in listOf("classic","earth","monochrome")){
            val expected=existing.copy(eventTypography=type,monthGridStyle=grid,colorPalette=palette)
            assertEquals(expected,CalendarWorkspaceCodec.decode(CalendarWorkspaceCodec.encode(expected)))
        }
    }

    @Test fun preAppearanceVersionOneKeepsExistingDisplayDefaults() {
        val existing=CalendarWorkspace(startOnSunday=false,defaultDuration=120,theme="light",autoBackup=true)
        val legacy=JSONObject(CalendarWorkspaceCodec.encode(existing)).apply {
            remove("eventTypography");remove("monthGridStyle");remove("colorPalette")
        }
        assertEquals(existing,CalendarWorkspaceCodec.decode(legacy.toString()))
    }

    @Test fun partiallyOldWorkspacePreservesPresentAppearanceChoices() {
        val existing=CalendarWorkspace(eventTypography="large",colorPalette="earth")
        val legacy=JSONObject(CalendarWorkspaceCodec.encode(existing)).apply { remove("monthGridStyle") }
        assertEquals(existing,CalendarWorkspaceCodec.decode(legacy.toString()))
    }

    @Test fun malformedAppearanceValuesAreRejectedInsteadOfSilentlyRewritten() {
        val json=CalendarWorkspaceCodec.encode(CalendarWorkspace())
        for(key in listOf("eventTypography","monthGridStyle","colorPalette")) {
            for(bad in listOf(JSONObject.NULL,18,true,JSONArray(),JSONObject(),"unknown","")){
                val invalid=JSONObject(json).put(key,bad)
                assertTrue("$key=$bad",runCatching { CalendarWorkspaceCodec.decode(invalid.toString()) }.isFailure)
            }
        }
        listOf(CalendarWorkspace(eventTypography="unknown"),CalendarWorkspace(monthGridStyle="unknown"),CalendarWorkspace(colorPalette="unknown")).forEach {
            assertTrue(runCatching { CalendarWorkspaceCodec.encode(it) }.isFailure)
        }
    }

    @Test fun clearingRecentVenueHistoryDoesNotChangeOtherSettingsOrTemplates() {
        val before=CalendarWorkspace(eventTypography="large",monthGridStyle="labels",colorPalette="earth",
            templates=listOf(CalendarTemplate("fixture-template","Synthetic event",EventCategory.WORK,540,600,"Synthetic saved room","","","work")),
            links=CalendarLinkPreferences(videoProvider="zoom",mapProvider="osm",showLocationLink=false,recentVenues=listOf("Synthetic recent venue")))
        val after=before.copy(links=before.links.copy(recentVenues=emptyList()))
        assertEquals(after,CalendarWorkspaceCodec.decode(CalendarWorkspaceCodec.encode(after)))
        assertEquals(before,after.copy(links=after.links.copy(recentVenues=before.links.recentVenues)))
    }
    @Test fun projectedEndOfDayIsMidnightNotNoonInTwelveHourMode() {
        assertEquals(calendarTime(0, false), calendarTime(1440, false))
        assertFalse(calendarTime(12 * 60, false) == calendarTime(1440, false))
    }
}
