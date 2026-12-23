package com.grapsee.calendar

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class CalendarDeviceProjectionTest {
    private val utc=ZoneId.of("UTC")
    private val dhaka=ZoneId.of("Asia/Dhaka")
    private val newYork=ZoneId.of("America/New_York")
    private val date=LocalDate.of(2027,1,12)
    private fun event(zone:String?="UTC",day:LocalDate=date,start:Int?=120,end:Int?=180,repeat:CalendarRepeat?=null)=
        Entry("cb4736b1-1d38-4a28-ac40-e043b4fcdaa5","Synthetic event",day,start,end,"",zoneId=zone,repeat=repeat)
    @Test fun lockedDateMovesBackwardWithoutRewritingSource(){
        val source=event()
        val rows=projectDeviceOccurrences(listOf(source),date.minusDays(1),date,newYork)
        assertEquals(1,rows.size)
        with(rows.single()){
            assertEquals(date.minusDays(1),day);assertEquals(21*60,start);assertEquals(22*60,end)
            assertEquals(source.id,id);assertEquals(date,occurrenceDay);assertEquals(date,seriesStartDay)
            assertEquals(source.id,sourceOccurrenceKey)
            assertTrue(runCatching{validate()}.isFailure)
            assertTrue(runCatching{lockedEventInterval(this)}.isFailure)
        }
        assertEquals(date,source.day);assertEquals(120,source.start)
        assertEquals(date.minusDays(1),eventDeviceStartDay(source,newYork))
    }
    @Test fun displayRowsCannotBeSerializedOrExportedAsSavedEvents(){
        val source=event(start=17*60+30,end=19*60)
        val displayed=projectDeviceOccurrence(source,date,dhaka).first()
        assertTrue(runCatching{Codec.encode(listOf(displayed))}.isFailure)
        assertTrue(runCatching{CalendarExport.bytes(displayed)}.isFailure)
        assertEquals(listOf(source),Codec.decode(Codec.encode(listOf(source))))
        assertTrue(CalendarExport.bytes(source).isNotEmpty())
    }
    @Test fun movesForwardAcrossExtremeZoneBoundary(){
        val source=event("Etc/GMT+12",date,23*60,23*60+30)
        val zone=ZoneId.of("Pacific/Kiritimati")
        val visible=projectDeviceOccurrences(listOf(source),date.plusDays(1),date.plusDays(2),zone).single()
        assertEquals(date.plusDays(2),visible.day);assertEquals(60,visible.start);assertEquals(90,visible.end)
        assertEquals(date,visible.occurrenceDay)
    }
    @Test fun midnightSpanningEventProducesTwoUniqueStableUiSegments(){
        val source=event(start=17*60+30,end=19*60)
        val rows=projectDeviceOccurrences(listOf(source),date,date.plusDays(1),dhaka)
        assertEquals(listOf(date,date.plusDays(1)),rows.map{it.day})
        assertEquals(listOf(23*60+30,0),rows.map{it.start})
        assertEquals(listOf(1440,60),rows.map{it.end})
        assertEquals(2,rows.map{it.occurrenceKey}.distinct().size)
        assertEquals(1,rows.map{it.sourceOccurrenceKey}.distinct().size)
        assertEquals(rows.last(),projectDeviceOccurrences(listOf(source),date.plusDays(1),date.plusDays(1),dhaka).single())
    }
    @Test fun midnightEndIsExclusive(){
        val source=event(start=17*60,end=18*60)
        assertTrue(projectDeviceOccurrences(listOf(source),date.plusDays(1),date.plusDays(1),dhaka).isEmpty())
        assertEquals(1440,projectDeviceOccurrences(listOf(source),date,date,dhaka).single().end)
    }
    @Test fun floatingAndAllDayDatesRemainAbsolutelyUnchangedAcrossZones(){
        val floating=event(zone=null)
        val allDay=event(zone=null,start=null,end=null)
        for(zone in listOf(utc,dhaka,newYork)){
            assertEquals(floating,projectDeviceOccurrences(listOf(floating),date,date,zone).single())
            assertEquals(allDay,projectDeviceOccurrences(listOf(allDay),date,date,zone).single())
        }
    }
    @Test fun recurrenceDateAndCountRemainAuthored(){
        val source=event(repeat=CalendarRepeat(RepeatUnit.DAYS,count=2))
        val first=projectDeviceOccurrences(listOf(source),date.minusDays(1),date.plusDays(2),newYork)
        assertEquals(listOf(date.minusDays(1),date),first.map{it.day})
        assertEquals(listOf(date,date.plusDays(1)),first.map{it.occurrenceDay})
        assertEquals(listOf(source.id,source.id+"@"+date.plusDays(1)),first.map{it.sourceOccurrenceKey})
        assertEquals(date,source.day)
    }
    @Test fun springGapAndAutumnFoldNeverMakeNegativeOrStretchedSegments(){
        val spring=LocalDate.of(2027,3,14)
        val springRows=projectDeviceOccurrences(listOf(event(day=spring,start=6*60+30,end=7*60+30)),spring,spring,newYork)
        assertEquals(listOf(90,180),springRows.map{it.start})
        assertEquals(listOf(120,210),springRows.map{it.end})
        assertEquals(60,springRows.sumOf{it.end!!-it.start!!})
        val fall=LocalDate.of(2027,11,7)
        val fallRows=projectDeviceOccurrences(listOf(event(day=fall,start=5*60+30,end=6*60+30)),fall,fall,newYork)
        assertEquals(2,fallRows.size)
        assertTrue(fallRows.all{it.end!!>it.start!!})
        assertEquals(60,fallRows.sumOf{it.end!!-it.start!!})
        assertEquals(2,fallRows.map{it.occurrenceKey}.distinct().size)
    }
    @Test fun sourceZoneSpringGapRecurringOccurrenceRemainsSkipped(){
        val start=LocalDate.of(2027,3,13)
        val source=event("America/New_York",start,150,180,CalendarRepeat(RepeatUnit.DAYS,count=2))
        val slots=projectDeviceOccurrences(listOf(source),start,start.plusDays(3),utc)
        assertEquals(listOf(start,start.plusDays(2)),slots.map{it.occurrenceDay})
    }
}
