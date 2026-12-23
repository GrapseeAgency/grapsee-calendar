package com.grapsee.calendar

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class CalendarWorkspaceTest {
    private val first = LocalDate.of(2027, 1, 12)
    private val event = Entry("cb4736b1-1d38-4a28-ac40-e043b4fcdaa5", "Sample tools check", first,
        600, 690, "Local notes", EventCategory.WORK, "Test workspace", "https://example.org/demo", "work")

    @Test fun oldEventAndNewMetadataRoundTrip() {
        assertEquals(event, Codec.decode(Codec.encode(listOf(event))).single())
        val earlier = """{"version":1,"events":[{"id":"old","title":"Old event","day":"2027-01-12","start":null,"end":null,"notes":""}]}"""
        val old = Codec.decode(earlier).single()
        assertEquals("", old.location)
        assertNull(old.calendarId)
        assertEquals("general", old.bucketId)
    }

    @Test fun savedCalendarsFiltersAndTemplatesRoundTrip() {
        val custom = CalendarBucket("family", "Family", EventCategory.PERSONAL)
        val focus = CalendarFocus("saved-focus", "Saved Focus", setOf("work", "family"))
        val template = CalendarTemplate("sample-template", event.title, event.category, event.start, event.end,
            event.location, event.notes, event.url, event.calendarId, 5)
        val prefs = CalendarWorkspace(defaultCalendarBuckets + custom, listOf(focus), emptySet(),
            focus.id, listOf(template), false, false, 90, "dark", custom.id)
        val result = CalendarWorkspaceCodec.decode(CalendarWorkspaceCodec.encode(prefs))
        assertEquals(prefs, result)
        assertTrue(result.shows(event))
        assertFalse(result.copy(hidden = setOf("work")).shows(event))
        assertFalse(result.shows(event.copy(category = EventCategory.FOCUS, calendarId = null)))
        assertEquals(event.location, template.draft(first, event.id).location)
    }

    @Test fun notificationSettingsRoundTripAndLegacyFilesDoNotEnableNotifications() {
        val notice=NoticePreferences(30,5,480,true,10,false,1320,360,setOf("work"),travelLead=20,digestMinute=510)
        val state=CalendarWorkspace(showWeekNumbers=true,notice=notice)
        val encoded=CalendarWorkspaceCodec.encode(state)
        assertEquals(state,CalendarWorkspaceCodec.decode(encoded))
        val beforeNewAlerts=org.json.JSONObject(encoded).apply { getJSONObject("notice").apply { remove("travelLead");remove("digestMinute") } }
        val olderNotice=CalendarWorkspaceCodec.decode(beforeNewAlerts.toString()).notice
        assertNull(olderNotice.travelLead)
        assertNull(olderNotice.digestMinute)
        assertTrue(olderNotice.localEnabled)
        val earlier=org.json.JSONObject(CalendarWorkspaceCodec.encode(state)).apply {
            remove("notice");remove("weekNumbers")
        }
        val restored=CalendarWorkspaceCodec.decode(earlier.toString())
        assertFalse(restored.showWeekNumbers)
        assertFalse(restored.notice.localEnabled)
        assertEquals(NoticePreferences(),restored.notice)
    }

    @Test fun mapVideoAndBackupPreferencesRoundTripWithoutChangingLegacyDefaults() {
        val prefs=CalendarWorkspace(links=CalendarLinkPreferences("manual","osm",false,false,listOf("Sample meeting room")),
            autoBackup=true)
        val encoded=CalendarWorkspaceCodec.encode(prefs)
        assertEquals(prefs,CalendarWorkspaceCodec.decode(encoded))
        val legacy=org.json.JSONObject(encoded).apply { remove("links");remove("autoBackup") }
        val restored=CalendarWorkspaceCodec.decode(legacy.toString())
        assertEquals(CalendarLinkPreferences(),restored.links)
        assertFalse(restored.autoBackup)
    }

    @Test fun exportAllUsesOneCalendarAndDoesNotIncludeNotesByDefault() {
        val next = event.copy(id = "daa67fb8-d9bd-490f-8d52-53f04d479b28", title = "Second event")
        val exported = CalendarExport.calendar(listOf(event, next)).decodeToString()
        assertEquals(1, Regex("BEGIN:VCALENDAR").findAll(exported).count())
        assertEquals(2, Regex("BEGIN:VEVENT").findAll(exported).count())
        assertFalse(exported.contains("Local notes"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun unsupportedLinkCannotBePersisted() {
        event.copy(url = "intent://not-an-http-link").validate()
    }
}
