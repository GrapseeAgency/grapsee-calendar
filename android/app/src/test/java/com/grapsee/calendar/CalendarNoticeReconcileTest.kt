package com.grapsee.calendar

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class CalendarNoticeReconcileTest {
    private val zone=ZoneId.of("UTC")
    private val day=LocalDate.of(2027,1,12)
    private val event=Entry("fictional-meeting","Example meeting",day,600,660,"",EventCategory.WORK)
    private val prefs=NoticePreferences(localEnabled=true)
    private val original=Instant.parse("2027-01-12T09:45:00Z")
    private val now=Instant.parse("2027-01-12T09:46:00Z")
    private val due=Instant.parse("2027-01-12T09:50:00Z")
    private val record=NoticeRecord(NoticeIdentity(event.id,day,original),due,true)
    private fun restored(records:List<NoticeRecord> = listOf(record),events:List<Entry> = listOf(event),
        config:NoticePreferences=prefs,at:Instant=now) = restoreNoticeSnoozes(records,events,config,at,zone)

    @Test fun lastOriginalAlertIsPastButLiveSnoozeRestores(){
        // Exact 7ef0653 reopens by cancelling every alarm, then schedules only future original times.
        assertTrue(originalNoticeTimes(event,day,prefs,zone).filter{it>now}.isEmpty())
        assertEquals(due,restored().single().record.due)
    }
    @Test fun deletedDisabledAndMutedDoNotRestore(){
        assertTrue(restored(events=emptyList()).isEmpty())
        assertTrue(restored(config=prefs.copy(localEnabled=false)).isEmpty())
        assertTrue(restored(config=prefs.copy(mutedCalendarIds=setOf("work"))).isEmpty())
    }
    @Test fun changedTitleUsesCurrentEventButTimingEditsInvalidate(){
        assertEquals("Updated example",restored(events=listOf(event.copy(title="Updated example"))).single().event.title)
        assertTrue(restored(events=listOf(event.copy(start=615))).isEmpty())
        assertTrue(restored(events=listOf(event.copy(day=day.plusDays(1)))).isEmpty())
        assertTrue(restored(config=prefs.copy(firstLead=30)).isEmpty())
    }
    @Test fun deliveredExpiredAndUnrelatedRecordsDoNotReplay(){
        assertTrue(restored(records=listOf(record.copy(delivered=true))).isEmpty())
        assertTrue(restored(records=listOf(record.copy(snoozed=false))).isEmpty())
        assertTrue(restored(at=due.plusSeconds(NOTICE_LATE_SECONDS)).isEmpty())
        assertTrue(restored(records=listOf(record.copy(due=now.plusSeconds(MAX_SNOOZE_MINUTES*60L+1)))).isEmpty())
    }
    @Test fun twoHourSnoozeUsesTheSameBoundAcrossSaveAndRestore() {
        assertEquals(120, normalizedSnoozeMinutes(120))
        assertEquals(120, normalizedSnoozeMinutes(200))
        assertEquals(1, normalizedSnoozeMinutes(0))
        val deferred = now.plusSeconds(120 * 60L)
        assertEquals(deferred, restored(records=listOf(record.copy(due=deferred)),
            config=prefs.copy(snoozeMinutes=120)).single().record.due)
    }
    @Test fun lateButUnexpiredSnoozeCanRecoverAfterRestart(){
        assertEquals(due,restored(at=due.plusSeconds(120)).single().record.due)
    }
    @Test fun quietHoursSuppressRestoredSnoozes(){
        assertTrue(restored(config=prefs.copy(quietStart=585,quietEnd=600)).isEmpty())
        assertTrue(restored(config=prefs.copy(quietStart=595,quietEnd=605),at=Instant.parse("2027-01-12T09:56:00Z")).isEmpty())
        assertTrue(quietAt(5,1320,420))
        assertFalse(quietAt(600,1320,420))
    }
    @Test fun recurrenceRuleAndLockedZoneAreRevalidated(){
        val base=event.copy(day=day.minusWeeks(1),repeat=CalendarRepeat(RepeatUnit.WEEKS),zoneId="UTC")
        assertEquals(due,restored(events=listOf(base)).single().record.due)
        assertTrue(restored(events=listOf(base.copy(repeat=CalendarRepeat(RepeatUnit.WEEKS,interval=2)))).isEmpty())
        assertTrue(restored(events=listOf(base.copy(zoneId="America/New_York"))).isEmpty())
    }
    @Test fun capacityDeduplicationAndContentFreeRecords(){
        assertEquals(1,restored(records=List(125){record}).size)
        val events=List(130){event.copy(id="fixture-${it}")}
        val records=events.map{record.copy(identity=record.identity.copy(eventId=it.id))}
        assertEquals(NOTICE_CAPACITY,restored(records,events).size)
        assertFalse(record.toString().contains(event.title))
    }

    @Test fun manualTravelUsesLockedStartDeduplicatesAndNeverAppliesAllDay(){
        val locked = event.copy(zoneId="Asia/Dhaka")
        val config = prefs.copy(firstLead=15, secondLead=45, travelLead=45)
        val planned = originalNotices(locked,day,config,zone)
        assertEquals(listOf(
            OriginalNotice(Instant.parse("2027-01-12T03:45:00Z")),
            OriginalNotice(Instant.parse("2027-01-12T03:15:00Z"),manualTravel=true),
        ),planned)
        val allDay = originalNotices(locked.copy(start=null,end=null,zoneId=null),day,config,zone)
        assertEquals(listOf(OriginalNotice(Instant.parse("2027-01-12T09:00:00Z"))),allDay)
    }
    @Test fun manualBufferSnoozeRevalidatesCurrentPreferenceWithoutDuplicate(){
        val earlier = Instant.parse("2027-01-12T09:15:00Z")
        val deferred = Instant.parse("2027-01-12T09:20:00Z")
        val snooze = NoticeRecord(NoticeIdentity(event.id,day,earlier),deferred,snoozed=true,manualTravel=true)
        val configured = prefs.copy(travelLead=45)
        assertEquals(listOf(snooze),restored(records=listOf(snooze,snooze),config=configured,at=earlier.plusSeconds(60)).map { it.record })
        assertTrue(restored(records=listOf(snooze),config=prefs,at=earlier.plusSeconds(60)).isEmpty())
        val stillGeneric = restored(records=listOf(snooze),config=prefs.copy(secondLead=45),at=earlier.plusSeconds(60))
        assertEquals(false,stillGeneric.single().record.manualTravel)
    }

    @Test fun floatingAndAllDayUseTheNewWallClockButLockedEventsStayAbsolute() {
        val eastern = ZoneId.of("America/New_York")
        assertEquals(Instant.parse("2027-01-12T14:45:00Z"), originalNoticeTimes(event, day, prefs, eastern).single())
        val locked = event.copy(zoneId = "UTC")
        assertEquals(original, originalNoticeTimes(locked, day, prefs, eastern).single())
        val allDay = event.copy(start = null, end = null)
        assertEquals(Instant.parse("2027-01-12T14:00:00Z"), originalNoticeTimes(allDay, day, prefs, eastern).single())
        assertFalse(record.copy(snoozed = false, originalZone = zone).usesCurrentClock(eastern))
        assertTrue(record.copy(snoozed = false, originalZone = zone).usesCurrentClock(zone))
        assertTrue(record.copy(snoozed = false).usesCurrentClock(eastern))
        assertTrue(record.copy(originalZone = zone).usesCurrentClock(eastern))
    }

    @Test fun acceptedSnoozeKeepsElapsedDueAndSuppressesRebasedOriginal() {
        val eastern = ZoneId.of("America/New_York")
        val zoned = record.copy(originalZone = zone)
        val rebased = Instant.parse("2027-01-12T14:45:00Z")
        val freshDuplicate = zoned.copy(identity = zoned.identity.copy(originalAt = rebased),
            originalZone = eastern) // A record from that zone still needs a valid elapsed due.
        val restored = restoreNoticeSnoozes(listOf(zoned, zoned, freshDuplicate), listOf(event), prefs, now, eastern).single()
        assertEquals(due, restored.record.due)
        assertEquals(original, restored.record.identity.originalAt)
        assertEquals(rebased, restored.currentOriginal.originalAt)
        assertEquals(event.id, restored.currentOriginal.eventId)
        val back = restoreNoticeSnoozes(listOf(restored.record), listOf(event), prefs, now, zone).single()
        assertEquals(original, back.currentOriginal.originalAt)
        assertEquals(due, back.record.due)
    }

    @Test fun rebaseDoesNotBypassQuietHoursOrChangedPreferences() {
        val eastern = ZoneId.of("America/New_York")
        val existing = record.copy(originalZone = zone)
        assertTrue(restoreNoticeSnoozes(listOf(existing), listOf(event),
            prefs.copy(quietStart = 270, quietEnd = 300), now, eastern).isEmpty())
        assertTrue(restoreNoticeSnoozes(listOf(existing), listOf(event),
            prefs.copy(firstLead = 30), now, eastern).isEmpty())
        assertTrue(restoreNoticeSnoozes(listOf(existing), listOf(event.copy(start = 615)),
            prefs, now, eastern).isEmpty())
    }
}
