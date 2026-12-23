package com.grapsee.calendar

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/**
 * View-only projection. Saved entries remain in authored local civil dates and
 * optional locked event zones. A locked occurrence may be visible on multiple
 * device dates (or wall-time segments at a device DST transition).
 *
 * Every locked projection carries its original occurrence day and series
 * anchor, so the existing codec/export guards refuse to persist it.
 */
internal fun projectDeviceOccurrence(event: Entry, occurrenceDay: LocalDate, deviceZone: ZoneId): List<Entry> {
    require(event.displaySegment==null && event.occurrenceDay==null && event.seriesStartDay==null) {"Project a saved series only."}
    if(event.zoneId==null || event.start==null) {
        return listOf(if(occurrenceDay==event.day)event else event.copy(day=occurrenceDay,occurrenceDay=occurrenceDay,seriesStartDay=event.day))
    }
    val (begin,end)=lockedEventInterval(event,occurrenceDay) ?: return emptyList()
    val first=begin.atZone(deviceZone).toLocalDate()
    val last=end.minusNanos(1).atZone(deviceZone).toLocalDate()
    val result=mutableListOf<Entry>()
    var date=first
    var index=0
    // Split at actual device day boundaries (23/25h etc), not fixed 24h instants.
    while(date<=last){
        val floor=date.atStartOfDay(deviceZone).toInstant()
        val ceiling=date.plusDays(1).atStartOfDay(deviceZone).toInstant()
        var cursor=maxOf(begin,floor)
        val stop=minOf(end,ceiling)
        while(cursor<stop){
            val offset=deviceZone.rules.getOffset(cursor)
            // Split at the offset transition so a fixed civil-time grid never
            // draws a backwards or incorrectly stretched event across a fold/gap.
            val transition=deviceZone.rules.nextTransition(cursor)?.instant
            val pieceEnd=if(transition!=null&&transition<stop)transition else stop
            val startMinute=wallMinute(cursor,date,offset,roundUp=false).coerceIn(0,1439)
            val endMinute=wallMinute(pieceEnd,date,offset,roundUp=true).coerceIn(startMinute+1,1440)
            result+=event.copy(day=date,start=startMinute,end=endMinute,occurrenceDay=occurrenceDay,
                seriesStartDay=event.day,displaySegment=index++)
            cursor=pieceEnd
        }
        date=date.plusDays(1)
    }
    return result
}
private fun wallMinute(instant:Instant,date:LocalDate,offset:ZoneOffset,roundUp:Boolean):Int{
    val wall=LocalDateTime.ofInstant(instant,offset)
    val seconds=ChronoUnit.SECONDS.between(date.atStartOfDay(),wall)
    return if(roundUp)Math.floorDiv(seconds+59,60).toInt() else Math.floorDiv(seconds,60).toInt()
}

/** Window in the device zone. Rule expansion remains in the authored zone. */
internal fun projectDeviceOccurrences(events:List<Entry>,from:LocalDate,to:LocalDate,deviceZone:ZoneId):List<Entry>{
    if(from>to)return emptyList()
    return events.asSequence().flatMap{event->
        // The maximum IANA zone offset difference is under two civil days.
        // Three days on each side also cover a same-day event spanning an offset transition.
        val padding=if(event.zoneId==null)0L else 3L
        effectiveEventDates(event,from.minusDays(padding),to.plusDays(padding)).flatMap{day->
            projectDeviceOccurrence(event,day,deviceZone).asSequence()
        }
    }.filter{it.day in from..to}.sortedWith(Entry.order).toList()
}

/** First actual device date for a saved locked event; source date otherwise. */
internal fun eventDeviceStartDay(event:Entry,deviceZone:ZoneId):LocalDate =
    if(event.zoneId!=null && event.start!=null) lockedEventInterval(event,event.day)?.first?.atZone(deviceZone)?.toLocalDate() ?: event.day
    else event.day

/** First later visible occurrence of a saved series, including locked-zone
 * boundary spillover. Agenda/search keep their bounded detailed window. */
internal fun firstDeviceOccurrenceAfter(event: Entry, after: LocalDate, deviceZone: ZoneId): List<Entry> {
    val floor = after.plusDays(1)
    if (floor > CALENDAR_LAST_DAY) return emptyList()
    return effectiveEventDates(event, floor.minusDays(if (event.zoneId == null) 0L else 3L), CALENDAR_LAST_DAY)
        .map { day -> projectDeviceOccurrence(event, day, deviceZone).filter { it.day >= floor && it.day <= CALENDAR_LAST_DAY } }
        .firstOrNull { it.isNotEmpty() }.orEmpty()
}
