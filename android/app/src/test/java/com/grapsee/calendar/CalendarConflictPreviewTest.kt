package com.grapsee.calendar

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class CalendarConflictPreviewTest {
    private val day = LocalDate.of(2027,1,12)
    private val utc = ZoneId.of("UTC")
    private fun draft(rule: CalendarRepeat? = CalendarRepeat(RepeatUnit.WEEKS), from: LocalDate = day) =
        Entry.create("Proposed", from, 600,660,"", id="draft",repeat=rule)
    private fun existing(day: LocalDate, start:Int=630,end:Int=690,id:String="busy", zone:String?=null,repeat:CalendarRepeat?=null) =
        Entry.create("Saved",day,start,end,"",id=id,zoneId=zone,repeat=repeat)
    private fun preview(draft:Entry, others:List<Entry>, today:LocalDate=day) =
        calendarConflictPreview(draft,others,today,utc)

    @Test fun futureWeeklyOverlapUsesActualOccurrenceNotAnchor() {
        val d=draft()
        val busy=existing(day.plusWeeks(2))
        assertTrue(calendarConflicts(d,listOf(busy),utc).isEmpty())
        val hit=preview(d,listOf(busy))!!
        assertEquals(day.plusWeeks(2),hit.occurrence.day)
        assertEquals(day,hit.occurrence.seriesStartDay)
        assertEquals(listOf(busy),hit.commitments)
    }

    @Test fun earliestAffectedOccurrenceAndExistingRecurrence() {
        val d=draft()
        val repeated=existing(day.plusWeeks(1),id="repeat",repeat=CalendarRepeat(RepeatUnit.WEEKS))
        val later=existing(day.plusWeeks(3),id="later")
        val hit=preview(d,listOf(later,repeated))!!
        assertEquals(day.plusWeeks(1),hit.occurrence.day)
        assertEquals("repeat",hit.commitments.single().id)
    }

    @Test fun limitedRepeatAndTouchingIntervalsAreNotFalseConflicts() {
        assertNull(preview(draft(CalendarRepeat(RepeatUnit.WEEKS,count=2)),listOf(existing(day.plusWeeks(2)))))
        assertNull(preview(draft(),listOf(existing(day.plusWeeks(1),660,690))))
        assertNull(preview(draft(null),listOf(existing(day.plusWeeks(1)))))
        assertNull(preview(draft(CalendarRepeat(RepeatUnit.DAYS)),listOf(existing(day.plusDays(90)))))
    }

    @Test fun oldSeriesPreviewsCurrentWindowAndExcludesOwnSavedRecord() {
        val anchor=day.minusWeeks(100)
        val d=draft(from=anchor)
        val busy=existing(day.plusWeeks(1))
        val hit=preview(d,listOf(d,busy))!!
        assertEquals(day.plusWeeks(1),hit.occurrence.day)
        assertEquals("busy",hit.commitments.single().id)
        assertNull(preview(d,listOf(d)))
    }

    @Test fun timezoneAndAllDayOccupancyUseActualInstants() {
        val d=Entry.create("Proposed",day,60,120,"",id="draft",
            zoneId="Asia/Dhaka",repeat=CalendarRepeat(RepeatUnit.WEEKS))
        val saved=existing(day.plusWeeks(1).minusDays(1),1155,1200,zone="UTC")
        assertEquals(day.plusWeeks(1),preview(d,listOf(saved))!!.occurrence.day)
        val allDay=Entry.create("All day",day.plusWeeks(1).minusDays(1),null,null,"",id="all")
        assertEquals("all",preview(d,listOf(allDay))!!.commitments.single().id)
    }

    @Test fun limitsKeepAnchorWarningsAndDoNotClaimFutureClearance() {
        val d=draft()
        val large=(1..101).map { existing(day.plusWeeks(1),id="busy$it") }
        assertFalse(calendarCanPreviewRepeats(large,d.id,d.repeat))
        assertNull(preview(d,large))
        assertEquals(day,preview(d,large+existing(day,id="anchor"))!!.occurrence.day)
        val costly=(1..3).map { existing(day,id="count$it",repeat=CalendarRepeat(RepeatUnit.DAYS,count=10000)) }
        assertFalse(calendarCanPreviewRepeats(costly,d.id,d.repeat))
    }
}
