package com.grapsee.calendar

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class CalendarAlertDigestTest {
    private val utc=ZoneId.of("UTC")
    private val today=LocalDate.of(2027,1,12)
    private val now=Instant.parse("2027-01-12T07:00:00Z")
    @Test fun nextDateUsesLocalClockAndNeverRepeatsDeliveredDate() {
        assertEquals(DigestSlot(today,Instant.parse("2027-01-12T08:00:00Z")),
            nextDigestSlot(now,utc,480,null,null,null))
        assertEquals(today.plusDays(1),nextDigestSlot(now.plusSeconds(7200),utc,480,null,null,null)?.date)
        assertEquals(today.plusDays(1),nextDigestSlot(now,utc,480,null,null,today)?.date)
        assertEquals(today.plusDays(3),nextDigestSlot(now,utc,480,null,null,today.plusDays(2))?.date)
    }
    @Test fun respectsQuietHoursIncludingOvernightAndDstGap() {
        assertNull(nextDigestSlot(now,utc,360,1320,420,null))
        assertNotNull(nextDigestSlot(now,utc,480,1320,420,null))
        assertNull(nextDigestSlot(now,utc,-1,null,null,null))
        val ny=ZoneId.of("America/New_York")
        val beforeGap=Instant.parse("2027-03-14T06:00:00Z")
        val shifted=nextDigestSlot(beforeGap,ny,150,null,null,null)
        assertEquals(Instant.parse("2027-03-14T07:30:00Z"),shifted?.due)
        assertEquals(LocalDate.of(2027,3,15),nextDigestSlot(beforeGap,ny,150,180,240,null)?.date)
    }
    @Test fun countUsesActualLocalSavedAndLockedDatesAndMutedCalendarFilters() {
        val first=Entry("digest-1","Normal",today,600,660,"")
        val zone=Entry("digest-2","Locked",today.minusDays(1),1380,1430,"",
            zoneId="America/New_York").validate()
        val repeated=Entry("digest-3","Daily",today.minusDays(2),720,750,"",
            repeat=CalendarRepeat(RepeatUnit.DAYS)).validate()
        val muted=Entry("digest-4","Muted",today,null,null,"",calendarId="work")
        assertEquals(3,eventCountForDigest(listOf(first,zone,repeated,muted),today,utc,
            NoticePreferences(mutedCalendarIds=setOf("work"))))
        assertEquals(0,eventCountForDigest(emptyList(),today,utc,NoticePreferences()))
    }
}
