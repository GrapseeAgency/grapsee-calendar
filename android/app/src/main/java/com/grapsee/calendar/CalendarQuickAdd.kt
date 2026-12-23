package com.grapsee.calendar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.util.UUID

internal enum class QuickPart { WHEN, LOCATION, CATEGORY }
internal data class QuickRange(val range: IntRange, val part: QuickPart)
internal data class QuickParse(val entry: Entry? = null, val issue: String? = null,
    val highlights: List<QuickRange> = emptyList())

private val quickWeekdayNames = mapOf(
    "mon" to 1, "monday" to 1, "tue" to 2, "tues" to 2, "tuesday" to 2,
    "wed" to 3, "wednesday" to 3, "thu" to 4, "thur" to 4, "thurs" to 4, "thursday" to 4,
    "fri" to 5, "friday" to 5, "sat" to 6, "saturday" to 6, "sun" to 7, "sunday" to 7)
private val quickWeekToken = "(?:monday|mon|tuesday|tues|tue|wednesday|wed|thursday|thurs|thur|thu|friday|fri|saturday|sat|sunday|sun)"
private val quickMonthToken = "(?:january|jan|february|feb|march|mar|april|apr|may|june|jun|july|jul|august|aug|september|sept|sep|october|oct|november|nov|december|dec)"
private val quickTimeBody = """(?:[0-9]{1,2}(?::[0-9]{2})?\s*(?:am|pm)|[0-9]{1,2}:[0-9]{2})"""
private fun qr(pattern: String)=Regex(pattern,RegexOption.IGNORE_CASE)
private data class QuickClock(val hour: Int,val minute: Int,val meridiem: String?,val hasColon: Boolean)
private fun readQuickClock(raw: String): QuickClock? {
    val m=qr("""^\s*([0-9]{1,2})(?::([0-9]{2}))?\s*(am|pm)?\s*$""").matchEntire(raw) ?: return null
    val hour=m.groupValues[1].toInt()
    val minute=m.groupValues[2].toIntOrNull() ?: 0
    if(minute !in 0..59)return null
    val suffix=m.groupValues[3].lowercase(Locale.ROOT).takeIf { it.isNotBlank() }
    return QuickClock(hour,minute,suffix,m.groupValues[2].isNotBlank())
}
private fun QuickClock.minutes(inherit: String?=null): Int? {
    val suffix=meridiem ?: inherit
    if(suffix!=null) {
        if(hour !in 1..12)return null
        return (hour%12 + if(suffix=="pm")12 else 0)*60+minute
    }
    return if(hasColon && hour in 0..23)hour*60+minute else null
}

/** Local deterministic grammar. Unrecognized natural language is title text, except unsupported scheduling operators. */
internal fun parseCalendarQuickAdd(raw: String, today: LocalDate, selected: LocalDate, workspace: CalendarWorkspace,
    id: String = UUID.randomUUID().toString()): QuickParse {
    if(raw.isBlank())return QuickParse(issue="Enter an event title and optional scheduling details.")
    if(raw.length>1000)return QuickParse(issue="Keep quick-add text under 1,001 characters.")
    val used=BooleanArray(raw.length)
    val marks=mutableListOf<QuickRange>()
    fun available(range:IntRange)=range.all { !used[it] }
    fun consume(range:IntRange, part:QuickPart) {
        range.forEach {used[it]=true};marks+=QuickRange(range,part)
    }
    fun find(pattern:String)=qr(pattern).findAll(raw).filter { available(it.range) }.toList()
    fun fail(message:String)=QuickParse(issue=message,highlights=marks.toList())
    val tags=find("""(?<!\S)[#/][\p{L}\p{N}_-]+(?![\p{L}\p{N}_-])""")
    if(tags.size>1)return fail("Choose only one calendar tag.")
    val tag=tags.firstOrNull()
    val bucket=if(tag==null)workspace.bucket(workspace.defaultCalendarId) else {
        val name=tag.value.drop(1).lowercase(Locale.ROOT)
        workspace.calendars.firstOrNull {
            it.id.equals(name,true) || it.name.lowercase(Locale.ROOT).replace(' ','-')==name
        } ?: workspace.calendars.firstOrNull {it.category.wire==name}
        ?: return fail("Unknown calendar tag ${tag.value}. Choose a saved calendar tag.")
    }
    tag?.let { consume(it.range,QuickPart.CATEGORY) }

    var repeatSet: Set<Int>?=null
    var repeatUnit: RepeatUnit?=null
    val weekdayRules=find("""\bevery\s+($quickWeekToken(?:\s*(?:,\s*(?:and\s+)?|and\s+|&\s*)$quickWeekToken)*)\b""")
    val simpleRules=find("""\bevery\s+(day|week)\b""")
    if(weekdayRules.size+simpleRules.size>1)return fail("Choose just one repeat rule.")
    weekdayRules.firstOrNull()?.let { match ->
        repeatSet=qr("""\b$quickWeekToken\b""").findAll(match.groupValues[1])
            .mapNotNull { quickWeekdayNames[it.value.lowercase(Locale.ROOT)] }.toSet()
        if(repeatSet.isNullOrEmpty())return fail("Choose a valid weekday for repeat.")
        repeatUnit=RepeatUnit.WEEKS;consume(match.range,QuickPart.WHEN)
    }
    simpleRules.firstOrNull()?.let { match ->
        repeatUnit=if(match.groupValues[1].equals("day",true))RepeatUnit.DAYS else RepeatUnit.WEEKS
        consume(match.range,QuickPart.WHEN)
    }
    if(find("""\bevery\s+""").isNotEmpty())return fail("Use every day, every week, or every Mon, Wed, Fri.")

    val dates=mutableListOf<Pair<IntRange,LocalDate>>()
    find("""\b(today|tomorrow)\b""").forEach {
        dates += it.range to if(it.value.equals("today",true))today else today.plusDays(1)
    }
    find("""\bnext\s+($quickWeekToken)\b""").forEach {
        val weekday=quickWeekdayNames[it.groupValues[1].lowercase(Locale.ROOT)]!!
        dates+=it.range to today.with(TemporalAdjusters.next(DayOfWeek.of(weekday)))
    }
    find("""\b($quickMonthToken)\s+([0-9]{1,2})(?:st|nd|rd|th)?(?:,?\s+([0-9]{4}))?\b""").forEach {
        val label=it.groupValues[1].take(3).uppercase(Locale.ROOT)
        val month=Month.values().first { m -> m.name.startsWith(label) }
        val n=it.groupValues[2].toInt()
        val year=it.groupValues[3].toIntOrNull()
        val initial=runCatching { LocalDate.of(year ?: today.year,month,n) }.getOrNull()
            ?: return fail("That date does not exist.")
        val actual=if(year==null && initial<today)
            runCatching { LocalDate.of(today.year+1,month,n) }.getOrNull() ?: return fail("That date does not exist.")
        else initial
        dates+=it.range to actual
    }
    find("""\b([0-9]{4}-[0-9]{2}-[0-9]{2})\b""").forEach {
        val actual=runCatching {LocalDate.parse(it.value)}.getOrNull() ?: return fail("That date does not exist.")
        dates+=it.range to actual
    }
    if(dates.size>1)return fail("Choose only one start date.")
    dates.firstOrNull()?.let {consume(it.first,QuickPart.WHEN)}
    if(find("""\bnext\s+(?:week|month|year)\b|\b[0-9]{1,2}/[0-9]{1,2}(?:/[0-9]{2,4})?\b""").isNotEmpty())
        return fail("Use an explicit date such as Jan 24 or 2027-01-24.")
    var date=dates.firstOrNull()?.second ?: selected
    if(repeatSet!=null && date.dayOfWeek.value !in repeatSet!!) {
        if(dates.isNotEmpty())return fail("The start date must be one of the selected repeat weekdays.")
        date=(0L..6L).asSequence().map {selected.plusDays(it)}.first {it.dayOfWeek.value in repeatSet!!}
    }

    var start: Int?=null
    var end: Int?=null
    val allDayTokens=find("""\ball[ -]day\b""")
    if(allDayTokens.size>1)return fail("Specify all-day only once.")
    allDayTokens.firstOrNull()?.let {consume(it.range,QuickPart.WHEN)}
    val ranges=find("""(?<![\p{L}\p{N}:])(?:at\s+)?([0-9]{1,2}(?::[0-9]{2})?\s*(?:am|pm)?)\s*(?:[-–—]|\bto\b)\s*($quickTimeBody)(?![\p{L}\p{N}:])""")
    if(ranges.size>1)return fail("Choose a single event time range.")
    ranges.firstOrNull()?.let {
        val a=readQuickClock(it.groupValues[1]) ?: return fail("Choose a valid start time.")
        val b=readQuickClock(it.groupValues[2]) ?: return fail("Choose a valid end time.")
        start=a.minutes(if(!a.hasColon)b.meridiem else null) ?: return fail("Specify AM or PM, or use a 24-hour time.")
        end=b.minutes() ?: return fail("Choose a valid end time.")
        if(end!!<=start!!)return fail("The end must be after the start on the same day; specify AM/PM explicitly.")
        consume(it.range,QuickPart.WHEN)
    }
    val singles=find("""(?<![\p{L}\p{N}:])(?:at\s+)?($quickTimeBody)(?![\p{L}\p{N}:])""")
    if(singles.size>1 || (singles.isNotEmpty() && start!=null))return fail("Choose one event time or one start/end range.")
    singles.firstOrNull()?.let {
        start=readQuickClock(it.groupValues[1])?.minutes() ?: return fail("Choose a valid time.")
        end=start!!+workspace.defaultDuration
        if(end!!>1439)return fail("This would end the next day. Choose an earlier start or an explicit end time.")
        consume(it.range,QuickPart.WHEN)
    }
    if(allDayTokens.isNotEmpty() && start!=null)return fail("All-day events cannot also have a start time.")
    if(find("""\bat\s+(?:\d{1,2}(?:\s|$)|noon\b|midnight\b)""").isNotEmpty())
        return fail("Specify the time as 1pm or 13:00.")

    fun remainder()=buildString(raw.length){raw.forEachIndexed { i,c -> append(if(used[i])' ' else c) }}
    // Keep literal location text only. No contacts lookup or meeting link is created.
    val locationMatch=qr("""\bat\s+(\S.*)""").find(remainder())
    var location=""
    if(locationMatch!=null) {
        location=locationMatch.groupValues[1].trim().replace(Regex("""\s+""")," ")
        if(location.isNotBlank()) {
            val endIndex=locationMatch.range.last.let { last -> (last downTo locationMatch.range.first).first { !used[it] && !raw[it].isWhitespace() } }
            val locationRange=locationMatch.range.first..endIndex
            locationRange.forEach {if(!used[it])used[it]=true}
            marks+=QuickRange(locationRange,QuickPart.LOCATION)
        }
    }
    val title=remainder().trim().replace(Regex("""\s+""")," ").trim(' ', ',', ';')
    if(title.isBlank())return fail("Add an event title before its schedule.")
    if(title.length>160)return fail("Keep the event title under 161 characters.")
    if(location.length>240)return fail("Keep the location under 241 characters.")
    val repeat=repeatUnit?.let { unit ->
        CalendarRepeat(unit,weekdays=if(unit==RepeatUnit.WEEKS)repeatSet?:setOf(date.dayOfWeek.value) else emptySet())
    }
    val entry=runCatching { Entry(id,title,date,start,end,"",bucket.category,location=location,
        calendarId=bucket.id,repeat=repeat).validate() }
    return entry.fold({QuickParse(it,highlights=marks.toList())},{fail(it.message ?: "Check event date and time.")})
}

private data class QuickColors(val background:Color,val field:Color,val ink:Color,val muted:Color,val line:Color,val blue:Color,
    val whenTint:Color,val locationTint:Color,val tagTint:Color)
@Composable private fun quickColors()=if(calendarDarkTheme())
    QuickColors(Color(0xFF272623),Color(0xFF33312E),Color(0xFFF0EFEA),Color(0xFFAAA7A0),Color(0xFF4C4841),
        Color(0xFF2E63C6),Color(0xFF3A4D68),Color(0xFF5C4B35),Color(0xFF354A64))
    else QuickColors(Color(0xFFFBF9F5),Color.White,Color(0xFF141713),Color(0xFF68665D),Color(0xFFDAD6CD),
        Color(0xFF265ECB),Color(0xFFDCE6F8),Color(0xFFF8EDD0),Color(0xFFE1EAFE))
@Composable private fun QuickText(text:String,c:QuickColors,size:Int=12,bold:Boolean=false,muted:Boolean=false,modifier:Modifier=Modifier) =
    Text(text,modifier,color=if(muted)c.muted else c.ink,fontSize=size.sp,lineHeight=(size+4).sp,
        fontWeight=if(bold)FontWeight.SemiBold else FontWeight.Normal)

@Composable private fun QuickMark(kind:String,c:QuickColors,modifier:Modifier=Modifier.size(12.dp)) {
    Canvas(modifier) {
        val d=size.minDimension
        fun p(x:Float,y:Float)=Offset(x*d,y*d)
        fun line(x:Float,y:Float,xx:Float,yy:Float)=drawLine(c.muted,p(x,y),p(xx,yy),strokeWidth=.075f*d,cap=StrokeCap.Round)
        when(kind) {
            "clock"->{drawCircle(c.muted,.4f*d,p(.5f,.5f),style=Stroke(.075f*d));line(.5f,.2f,.5f,.5f);line(.5f,.5f,.72f,.65f)}
            "pin"->{drawCircle(c.muted,.32f*d,p(.5f,.34f),style=Stroke(.075f*d));drawCircle(c.muted,.10f*d,p(.5f,.34f),style=Stroke(.07f*d));line(.25f,.56f,.5f,.94f);line(.75f,.56f,.5f,.94f)}
            "return"->{line(.9f,.15f,.9f,.62f);line(.9f,.62f,.15f,.62f);line(.15f,.62f,.42f,.39f);line(.15f,.62f,.42f,.85f)}
            "sparkle"->{line(.5f,.04f,.5f,.96f);line(.04f,.5f,.96f,.5f);line(.22f,.22f,.78f,.78f);line(.22f,.78f,.78f,.22f)}
        }
    }
}
@Composable internal fun CalendarQuickAddPanel(today:LocalDate,selected:LocalDate,workspace:CalendarWorkspace,
    onCancel:()->Unit,onCreate:(Entry)->Unit) {
    val c=quickColors()
    var text by rememberSaveable { mutableStateOf("") }
    val entryId=rememberSaveable {UUID.randomUUID().toString()}
    val parsed=remember(text,today,selected,workspace){parseCalendarQuickAdd(text,today,selected,workspace,entryId)}
    val entry=parsed.entry
    fun create() { entry?.let(onCreate) }
    val radius=RoundedCornerShape(11.dp)
    val hints=listOf("Lunch tomorrow at 1pm","Gym every Mon, Wed, Fri 6pm #personal",
        "Deep Work 9-11am tomorrow /focus","All-day Flight to NYC Jan 24")
    Dialog(onDismissRequest=onCancel,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        val view=LocalView.current
        SideEffect { (view.parent as? DialogWindowProvider)?.window?.setDimAmount(.02f) }
        BoxWithConstraints(Modifier.fillMaxSize().imePadding(),contentAlignment=Alignment.TopCenter) {
            val top=if(maxHeight<550.dp || LocalDensity.current.fontScale>1.2f)8.dp else 27.dp
            val bodyMax=(maxHeight-top-15.dp).coerceAtLeast(100.dp)
            Column(Modifier.padding(horizontal=13.dp).padding(top=top).fillMaxWidth().widthIn(max=600.dp)
                .heightIn(max=bodyMax).shadow(3.dp,radius).clip(radius).background(c.background)
                .border(.8.dp,c.line,radius).testTag("calendar-quick-add")
                .onPreviewKeyEvent { event ->
                    if(event.type==KeyEventType.KeyDown && event.key==Key.Escape){onCancel();true}
                    else if(event.type==KeyEventType.KeyDown && event.key==Key.Enter){create();true}else false
                }) {
                Row(Modifier.fillMaxWidth().padding(horizontal=11.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                    QuickMark("sparkle",c,Modifier.size(14.dp));Spacer(Modifier.width(6.dp))
                    QuickText("Natural Language Quick Add",c,12,muted=true,modifier=Modifier.weight(1f))
                    Row(Modifier.clip(RoundedCornerShape(4.dp)).clickable(role=Role.Button,onClick=onCancel)
                        .testTag("quick-add-cancel"),verticalAlignment=Alignment.CenterVertically) {
                        Box(Modifier.clip(RoundedCornerShape(4.dp)).border(.7.dp,c.line,RoundedCornerShape(4.dp))
                            .padding(horizontal=5.dp,vertical=2.dp)) {QuickText("ESC",c,10)}
                        Spacer(Modifier.width(5.dp));QuickText("•  Cancel",c,12)
                    }
                }
                Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()).padding(horizontal=11.dp)
                    .padding(bottom=11.dp),verticalArrangement=Arrangement.spacedBy(11.dp)) {
                    BasicTextField(text,{text=it.take(1000)},Modifier.fillMaxWidth().heightIn(min=86.dp)
                        .shadow(1.dp,RoundedCornerShape(9.dp)).background(c.field,RoundedCornerShape(9.dp))
                        .border(.8.dp,c.line,RoundedCornerShape(9.dp)).padding(10.dp)
                        .testTag("quick-add-input").semantics{contentDescription="Describe an event"},
                        textStyle=TextStyle(color=c.ink,fontSize=15.sp,lineHeight=23.sp),
                        cursorBrush=SolidColor(c.blue),keyboardOptions=KeyboardOptions(imeAction=ImeAction.Done),
                        keyboardActions=KeyboardActions(onDone={create()}),
                        visualTransformation=VisualTransformation { original ->
                            val result=AnnotatedString.Builder(original.text)
                            parsed.highlights.forEach { mark ->
                                val first=mark.range.first.coerceIn(0,original.length)
                                val last=(mark.range.last+1).coerceIn(first,original.length)
                                result.addStyle(SpanStyle(background=when(mark.part) {
                                    QuickPart.WHEN->c.whenTint;QuickPart.LOCATION->c.locationTint;QuickPart.CATEGORY->c.tagTint
                                }),first,last)
                            }
                            TransformedText(result.toAnnotatedString(),OffsetMapping.Identity)
                        },decorationBox={inner->
                            Box {if(text.isBlank())QuickText("Describe an event…",c,15,muted=true);inner()}
                        })
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(c.background)
                        .border(.7.dp,c.line,RoundedCornerShape(9.dp)).padding(10.dp).testTag("quick-add-preview"),
                        verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        QuickText("INTERPRETED EVENT PREVIEW",c,10,muted=true)
                        if(entry==null) QuickText(parsed.issue.orEmpty(),c,12,muted=true)
                        else {
                            QuickText(entry.title,c,13,bold=true)
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                QuickMark("clock",c);Spacer(Modifier.width(5.dp))
                                val date=entry.day.format(DateTimeFormatter.ofPattern("EEEE, MMM d, yyyy",Locale.getDefault()))
                                val schedule=if(entry.start!=null && entry.end!=null)
                                    "$date • ${calendarTime(entry.start,workspace.clock24)} – ${calendarTime(entry.end,workspace.clock24)}"
                                else "$date • All-day"
                                QuickText(schedule,c,11,modifier=Modifier.weight(1f))
                                val minutes=entry.end?.let{it-(entry.start?:it)}
                                if(minutes!=null)QuickText("${minutes/60}h ${minutes%60}m",c,10,muted=true)
                            }
                            if(entry.location.isNotBlank())Row(verticalAlignment=Alignment.CenterVertically) {
                                QuickMark("pin",c);Spacer(Modifier.width(5.dp));QuickText(entry.location,c,11)
                            }
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                val dotColor=when(entry.category) {EventCategory.WORK->c.blue;EventCategory.PERSONAL->Color(0xFF399B68)
                                    EventCategory.FOCUS->Color(0xFF9163BF);EventCategory.GENERAL->c.muted}
                                Box(Modifier.size(9.dp).background(dotColor,CircleShape));Spacer(Modifier.width(6.dp))
                                QuickText(workspace.bucket(entry.bucketId).name,c,11)
                            }
                            entry.repeat?.let { rule ->
                                val details=if(rule.unit==RepeatUnit.WEEKS && rule.weekdays.isNotEmpty())
                                    "Repeats every "+rule.weekdays.sorted().joinToString(", "){DayOfWeek.of(it).getDisplayName(java.time.format.TextStyle.SHORT,Locale.getDefault())}
                                else "Repeats daily"
                                QuickText(details,c,11,muted=true)
                            }
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                QuickMark("return",c);Spacer(Modifier.width(6.dp));QuickText("Press Enter or tap Create Event",c,11,muted=true)
                            }
                        }
                    }
                    Column(verticalArrangement=Arrangement.spacedBy(5.dp)) {
                        QuickText("SYNTAX HINTS & SHORTCUTS",c,10,muted=true)
                        hints.forEach {hint ->
                            Box(Modifier.clip(RoundedCornerShape(6.dp)).border(.7.dp,c.line,RoundedCornerShape(6.dp))
                                .clickable(role=Role.Button){text=hint}.padding(horizontal=8.dp,vertical=3.dp)) {
                                QuickText(hint,c,11)
                            }
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(.7.dp).background(c.line))
                Row(Modifier.fillMaxWidth().padding(horizontal=11.dp,vertical=9.dp),verticalAlignment=Alignment.CenterVertically) {
                    QuickText("ESC cancel • Enter create",c,10,muted=true,modifier=Modifier.weight(1f))
                    Spacer(Modifier.width(7.dp))
                    Box(Modifier.clip(RoundedCornerShape(7.dp)).background(if(entry!=null)c.blue else c.line)
                        .clickable(enabled=entry!=null,role=Role.Button,onClick=::create).testTag("quick-add-create")
                        .heightIn(min=26.dp).padding(horizontal=8.dp,vertical=5.dp),contentAlignment=Alignment.Center) {
                        Text("Create Event [↵ Enter]",color=if(entry!=null)Color.White else c.muted,
                            fontSize=11.sp,lineHeight=15.sp,fontWeight=FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
