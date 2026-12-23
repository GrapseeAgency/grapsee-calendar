package com.grapsee.calendar

import android.util.AtomicFile
import java.io.File
import java.io.InputStream
import java.nio.charset.CodingErrorAction
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale
import java.util.UUID

private const val DATA_LIMIT = 4 * 1024 * 1024
private const val EVENT_LIMIT = 5000
private val dayFormat = DateTimeFormatter.ofPattern("uuuuMMdd",Locale.ROOT).withResolverStyle(ResolverStyle.STRICT)
private val timeFormat = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss",Locale.ROOT).withResolverStyle(ResolverStyle.STRICT)
private val weekday = listOf("MO","TU","WE","TH","FR","SA","SU")

internal fun InputStream.readCalendarFile(): String {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val n = read(buffer)
        if (n < 0) break
        require(output.size()+n<=DATA_LIMIT) { "Choose an iCalendar file under 4 MB." }
        output.write(buffer,0,n)
    }
    return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(output.toByteArray())).toString().removePrefix("\uFEFF")
}

internal fun selectedCalendarEvents(saved:List<Entry>, selection:CalendarDataSelection):List<Entry> {
    val matching=saved.filter { it.bucketId in selection.calendarIds }
    val constrained=selection.start!=null || selection.end!=null
    val from=selection.start?:CALENDAR_FIRST_DAY; val to=selection.end?:CALENDAR_LAST_DAY
    require(from in CALENDAR_FIRST_DAY..CALENDAR_LAST_DAY && to in from..CALENDAR_LAST_DAY) { "Choose a valid date range." }
    val chosen = if(!constrained) matching else matching.asSequence().flatMap { e ->
        effectiveEventDates(e,from,to).map { day ->
            if(e.repeat==null) e else standaloneExportOccurrence(e,day)
        }
    }.take(EVENT_LIMIT+1).toList()
    require(chosen.size<=EVENT_LIMIT) { "Choose a smaller date range to export at most $EVENT_LIMIT entries." }
    return chosen.map { e -> e.copy(notes=if(selection.includeNotes)e.notes else "",
        location=if(selection.includeDetails)e.location else "",url=if(selection.includeDetails)e.url else "") }.sortedWith(Entry.order)
}

/**
 * Date-filtered exports contain one record per authored occurrence. A locked
 * series has a fixed elapsed interval; yesterday's civil end minute can
 * describe a different instant (or no instant) across a clock transition.
 */
private fun standaloneExportOccurrence(series:Entry,day:LocalDate):Entry {
    val result=series.copy(
        id=UUID.nameUUIDFromBytes("calendar-export:${series.id}:$day".encodeToByteArray()).toString(),
        day=day,repeat=null,occurrenceDay=null,seriesStartDay=null,
    )
    val sourceZone=series.zoneId?.let(::calendarZone) ?: return result
    val interval=requireNotNull(lockedEventInterval(series,day)) { "Could not resolve the selected occurrence." }
    fun exactSingleDay(zone:ZoneId):Entry? {
        val start=interval.first.atZone(zone)
        val end=interval.second.atZone(zone)
        val civilDay=start.toLocalDate()
        if(civilDay!=end.toLocalDate() || civilDay !in CALENDAR_FIRST_DAY..CALENDAR_LAST_DAY ||
            start.second!=0 || end.second!=0 || start.nano!=0 || end.nano!=0) return null
        val starts=start.hour*60+start.minute
        val ends=end.hour*60+end.minute
        if(ends<=starts) return null
        val row=result.copy(day=civilDay,start=starts,end=ends,zoneId=zone.id)
        // In a fall overlap the same clock time can be two instants. Our
        // persisted civil model resolves to the first; verify both endpoints
        // before emitting it as a standalone record.
        return row.takeIf { lockedEventInterval(it)==interval }
    }
    return exactSingleDay(sourceZone) ?: exactSingleDay(calendarZone("UTC"))
        ?: throw IllegalArgumentException("A selected occurrence spans dates after a clock change. Export the whole series instead.")
}

internal fun makeCalendarFile(saved:List<Entry>, selection:CalendarDataSelection):ByteArray {
    val chosen=selectedCalendarEvents(saved,selection)
    require(chosen.isNotEmpty()) { "There are no saved events in that selection." }
    return if(selection.json) Codec.encode(chosen).encodeToByteArray()
    else CalendarExport.calendar(chosen,selection.includeNotes,selection.includeDetails)
}

private data class IcsStamp(val date:LocalDate,val minute:Int?,val zone:String?)
private fun icsTimestamp(value:String,params:Map<String,String>):IcsStamp {
    if(params["VALUE"]=="DATE"||value.length==8) {
        require(value.matches(Regex("[0-9]{8}")) && params["TZID"]==null){"Invalid all-day date."}
        return IcsStamp(LocalDate.parse(value,dayFormat),null,null)
    }
    val utc=value.endsWith("Z")
    require(!utc||params["TZID"]==null){"An event has conflicting time zones."}
    val whenLocal=LocalDateTime.parse(value.removeSuffix("Z"),timeFormat)
    require(whenLocal.second==0){"Calendar imports use whole-minute event times."}
    val zone=if(utc)"UTC" else params["TZID"]
    zone?.let(::calendarZone)
    return IcsStamp(whenLocal.toLocalDate(),whenLocal.hour*60+whenLocal.minute,zone)
}
private fun unescapeCalendar(value:String):String = buildString {
    var i=0
    while(i<value.length) {
        val c=value[i++]
        if(c!='\\'||i==value.length) {append(c);continue}
        val next=value[i++]
        append(when(next){'n','N'->'\n';'\\',',',';'->next;else->throw IllegalArgumentException("Unsupported calendar text escape.")})
    }
}
private fun icsRepeat(raw:String, start:IcsStamp):CalendarRepeat {
    val values=linkedMapOf<String,String>()
    raw.split(';').forEach { item ->
        val part=item.split('=',limit=2)
        require(part.size==2 && values.put(part[0],part[1])==null){"Invalid repeat rule."}
    }
    require(values.keys.all{it in setOf("FREQ","INTERVAL","COUNT","UNTIL","BYDAY","WKST")}){"This file contains a repeat rule Calendar does not support."}
    require(values["WKST"].let{it==null||it=="MO"}){"Only Monday-anchored repeat rules are supported."}
    val unit=when(values["FREQ"]) {
        "DAILY"->RepeatUnit.DAYS;"WEEKLY"->RepeatUnit.WEEKS;"MONTHLY"->RepeatUnit.MONTHS;"YEARLY"->RepeatUnit.YEARS
        else->throw IllegalArgumentException("Unsupported repeat frequency.")
    }
    val byDay=values["BYDAY"]
    val days=when {
        byDay==null -> emptySet()
        unit==RepeatUnit.WEEKS -> byDay.split(',').map{ weekday.indexOf(it)+1 }.also{require(it.none{n->n==0}){"Unknown repeat weekday."}}.toSet()
        unit==RepeatUnit.MONTHS -> {
            val anchor=start.date.dayOfWeek.value
            require(byDay=="${(start.date.dayOfMonth-1)/7+1}${weekday[anchor-1]}"){"Unsupported monthly repeat position."}
            setOf(anchor)
        }
        else -> throw IllegalArgumentException("Unsupported repeat weekday selection.")
    }
    val until=values["UNTIL"]?.let {
        val u=icsTimestamp(it,emptyMap())
        if(it.endsWith("Z") && u.minute!=null && start.zone!=null) {
            u.date.atTime(u.minute/60,u.minute%60).toInstant(ZoneOffset.UTC)
                .atZone(calendarZone(start.zone)).toLocalDate()
        } else u.date
    }
    return CalendarRepeat(unit,values["INTERVAL"]?.toInt()?:1,days,until,values["COUNT"]?.toInt()).validate(start.date)
}

/** Imports the supported local, single-day subset. An unsupported event rejects the file before writes. */
internal fun importCalendarIcs(raw:String):List<Entry> {
    val lines=mutableListOf<String>()
    raw.lineSequence().forEach { row ->
        if(row.startsWith(" ")||row.startsWith("\t")){
            require(lines.isNotEmpty() && lines.last().length+row.length<=65536){"Invalid folded calendar line."}
            lines[lines.lastIndex]=lines.last()+row.drop(1)
        } else if(row.isNotBlank()) lines+=row.trimEnd('\r')
    }
    require(lines.firstOrNull()=="BEGIN:VCALENDAR" && lines.lastOrNull()=="END:VCALENDAR"){"Choose a valid .ics calendar."}
    val result=mutableListOf<Entry>()
    val stack=ArrayDeque<String>()
    var attrs=mutableMapOf<String,Pair<String,Map<String,String>>>()
    fun value(name:String)=attrs[name]?.first
    fun record() {
        val uid=requireNotNull(value("UID")?.takeIf(String::isNotBlank)){"An event has no identifier."}
        require(uid.length<=1024)
        val date=requireNotNull(attrs["DTSTART"]){"An event has no start date."}.let{icsTimestamp(it.first,it.second)}
        val end=attrs["DTEND"]?.let{icsTimestamp(it.first,it.second)}
        require(value("DURATION")==null||end!=null){"Import needs an explicit start and end time."}
        require(listOf("EXDATE","RDATE","RECURRENCE-ID").all{value(it)==null}){"This file contains recurrence exceptions that Calendar cannot import safely."}
        if(date.minute==null) require(end==null||end.minute==null&&end.date==date.date.plusDays(1)){"Multi-day all-day imports are not supported."}
        else require(end!=null&&end.date==date.date&&end.zone==date.zone&&end.minute!=null&&end.minute>date.minute){"Only timed entries ending on the same day and in the same zone can be imported."}
        val id=runCatching{UUID.fromString(uid).toString()}.getOrElse{UUID.nameUUIDFromBytes(("calendar-import:"+uid).encodeToByteArray()).toString()}
        val title=unescapeCalendar(value("SUMMARY")?:"Untitled event").replace('\n',' ').trim()
        val rule=value("RRULE")?.let{icsRepeat(it,date)}
        result+=Entry(id,title,date.date,date.minute,end?.minute,
            unescapeCalendar(value("DESCRIPTION").orEmpty()),location=unescapeCalendar(value("LOCATION").orEmpty()),
            url=value("URL").orEmpty(),zoneId=date.zone,repeat=rule).validate()
        require(result.size<=EVENT_LIMIT){"Import is limited to $EVENT_LIMIT entries."}
    }
    lines.forEach { line ->
        val split=line.indexOf(':')
        require(split>0){"Invalid iCalendar line."}
        val lhs=line.substring(0,split).split(';'); val name=lhs[0].uppercase(Locale.ROOT)
        val value=line.substring(split+1)
        when(name) {
            "BEGIN"-> { stack.addLast(value); if(value=="VEVENT"){ require(stack.size==2); attrs=mutableMapOf() } }
            "END"-> { require(stack.lastOrNull()==value){"Calendar component is not closed correctly."}
                if(value=="VEVENT")record()
                stack.removeLast() }
            else->if(stack.lastOrNull()=="VEVENT" && name in setOf("UID","DTSTART","DTEND","DURATION","SUMMARY","DESCRIPTION","LOCATION","URL","RRULE","EXDATE","RDATE","RECURRENCE-ID")){
                val params=lhs.drop(1).associate {
                    val p=it.split('=',limit=2);require(p.size==2){"Invalid calendar parameter."};p[0].uppercase(Locale.ROOT) to p[1].removeSurrounding("\"")
                }
                require(attrs.put(name,value to params)==null){"Duplicate supported property in an imported event."}
            }
        }
    }
    require(stack.isEmpty() && result.isNotEmpty()){"No supported events were found."}
    require(result.map{it.id}.toSet().size==result.size){"The file contains repeated event identifiers or recurrence exceptions."}
    return result.sortedWith(Entry.order)
}

/** Event-only backups, scoped to the same app-private directory as this workspace. */
internal class CalendarLocalBackups(private val directory:File) {
    private val key=Regex("[0-9]{8}T[0-9]{6}-[a-f0-9]{8}\\.json")
    private val dateTime=DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss",Locale.ROOT)
    private val display=DateTimeFormatter.ofPattern("MMM d, uuuu • h:mm a")
    private fun files(): List<File> {
        if (!directory.exists()) return emptyList()
        return requireNotNull(directory.listFiles()) { "Could not list private backups." }
            .filter { it.isFile && key.matches(it.name) }.sortedByDescending { it.name }
    }
    fun list()=files().map { f ->
        CalendarBackupPoint(f.name,runCatching{LocalDateTime.parse(f.name.substringBefore('-'),dateTime).format(display)}.getOrDefault("Local backup"))
    }
    @Synchronized fun save(events:List<Entry>): CalendarBackupPoint {
        val payload=Codec.encode(events).encodeToByteArray()
        require(payload.size<=DATA_LIMIT){"Calendar data is too large for a local snapshot."}
        require(directory.isDirectory||directory.mkdirs()){"Could not create private backup storage."}
        val id=LocalDateTime.now().format(dateTime)+"-"+UUID.randomUUID().toString().take(8)+".json"
        val file=AtomicFile(File(directory,id))
        val writer=file.startWrite()
        try {writer.write(payload);file.finishWrite(writer)} catch(e:Exception){file.failWrite(writer);throw e}
        // AtomicFile.finishWrite can log filesystem errors without throwing. A
        // safety snapshot is only successful if the committed payload is readable.
        require(file.openRead().use { it.readCalendarFile() }.encodeToByteArray().contentEquals(payload)) {
            "Could not verify the private backup."
        }
        val existing = files()
        val evicted = evictCalendarBackups(existing.map { it.name }, id)
        existing.filter { it.name in evicted }.forEach { AtomicFile(it).delete() }
        require(file.baseFile.isFile) { "The private backup was not retained." }
        return CalendarBackupPoint(id,LocalDateTime.parse(id.substringBefore('-'),dateTime).format(display))
    }
    @Synchronized fun restore(point:CalendarBackupPoint):List<Entry> {
        require(key.matches(point.key)){"Invalid backup selection."}
        return AtomicFile(File(directory,point.key)).openRead().use{Codec.decode(it.readCalendarFile())}
    }
    @Synchronized fun ensureToday(events:List<Entry>) {
        val prefix=LocalDate.now().format(dayFormat)
        if(events.isNotEmpty()&&files().none{it.name.startsWith(prefix)})save(events)
    }
}
