package com.grapsee.calendar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JavaTextStyle
import java.util.Locale
import kotlinx.coroutines.delay

private data class ScheduleInk(
    val surface: Color, val card: Color, val ink: Color, val muted: Color,
    val line: Color, val chip: Color, val blue: Color, val blueSoft: Color
)
private fun scheduleInk() = ScheduleInk(TactileIvory, TactileCream, TactileInk,
    TactileMuted, TactileBorder, Color(0xFFEFEAE1), TactileCobalt, Color(0xFFE4EAF9))

private val scheduleRadius = RoundedCornerShape(10.dp)
private val scheduleLocale get() = Locale.getDefault()
private fun displayDate(day: LocalDate, pattern: String = "MMM d, yyyy") =
    day.format(DateTimeFormatter.ofPattern(pattern, scheduleLocale))
private fun displayWeekday(n: Int, short: Boolean = false) =
    DayOfWeek.of(n).getDisplayName(if (short) JavaTextStyle.SHORT else JavaTextStyle.FULL, scheduleLocale)

@Composable private fun ScheduleText(
    text: String, colors: ScheduleInk, size: Int = 12, bold: Boolean = false,
    muted: Boolean = false, modifier: Modifier = Modifier
) = Text(text, modifier, color = if (muted) colors.muted else colors.ink,
    fontSize = size.sp, lineHeight = (size + 4).sp,
    fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal)

@Composable private fun ScheduleIcon(kind: String, color: Color, modifier: Modifier = Modifier.size(16.dp)) {
    Canvas(modifier) {
        val s = size.minDimension
        val ox = (size.width - s) / 2
        val oy = (size.height - s) / 2
        fun pos(x: Float, y: Float) = Offset(ox + x * s, oy + y * s)
        fun line(x: Float, y: Float, x2: Float, y2: Float) =
            drawLine(color, pos(x,y),pos(x2,y2), strokeWidth = s*.075f, cap=StrokeCap.Round)
        when(kind) {
            "search" -> {
                drawCircle(color, s*.29f, pos(.4f,.4f), style=Stroke(s*.075f))
                line(.63f,.63f,.89f,.89f)
            }
            "check" -> { line(.17f,.52f,.39f,.74f);line(.39f,.74f,.83f,.22f) }
            "close" -> { line(.28f,.28f,.72f,.72f);line(.28f,.72f,.72f,.28f) }
            "chevron" -> { line(.34f,.17f,.65f,.5f);line(.65f,.5f,.34f,.83f) }
            "step" -> {
                line(.28f,.37f,.50f,.15f);line(.50f,.15f,.72f,.37f)
                line(.28f,.63f,.50f,.85f);line(.50f,.85f,.72f,.63f)
            }
            "calendar" -> {
                line(.12f,.20f,.88f,.20f);line(.12f,.20f,.12f,.88f)
                line(.88f,.20f,.88f,.88f);line(.12f,.88f,.88f,.88f)
                line(.12f,.40f,.88f,.40f);line(.3f,.12f,.3f,.30f);line(.7f,.12f,.7f,.30f)
                for(x in listOf(.32f,.50f,.68f)) for(y in listOf(.57f,.72f)) drawCircle(color,s*.04f,pos(x,y))
            }
        }
    }
}
@Composable private fun ScheduleDivider(colors: ScheduleInk, inset: Int = 0) {
    Box(Modifier.fillMaxWidth().padding(start = inset.dp).height(.6.dp).background(colors.line))
}
@Composable private fun ScheduleCard(colors: ScheduleInk, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().shadow(1.dp,scheduleRadius).clip(scheduleRadius)
        .background(colors.card).border(.7.dp, colors.line, scheduleRadius), content=content)
}

@Composable private fun ScheduleSheet(
    title: String, tag: String, heightFraction: Float, colors: ScheduleInk,
    onClose: () -> Unit, onDone: () -> Unit, content: @Composable ColumnScope.() -> Unit
) {
    TactileLayer(onDismissRequest=onClose,bottom=true) {
            val taller = maxHeight < 620.dp || LocalDensity.current.fontScale > 1.15f
            val frac = if (taller) .95f else heightFraction
            val panelShape = TactileCorners
            Column(Modifier.align(Alignment.BottomCenter).padding(horizontal=12.dp).widthIn(max=640.dp).fillMaxWidth().fillMaxHeight(frac)
                .tactileCard(panelShape).testTag(tag)) {
                Box(Modifier.fillMaxWidth().height(11.dp),contentAlignment=Alignment.Center) {
                    Box(Modifier.width(32.dp).height(4.dp).background(colors.line,CircleShape))
                }
                Row(Modifier.fillMaxWidth().heightIn(min=40.dp).padding(horizontal=14.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).heightIn(min=42.dp).clickable(role=Role.Button,onClick=onClose)
                        .testTag("$tag-cancel"), contentAlignment=Alignment.CenterStart) {
                        ScheduleText("Cancel",colors,12,muted=true)
                    }
                    ScheduleText(title,colors,17,bold=true,modifier=Modifier.weight(3f).wrapContentWidth(Alignment.CenterHorizontally))
                    Box(Modifier.weight(1f).heightIn(min=42.dp).clickable(role=Role.Button,onClick=onDone)
                        .testTag("$tag-done"), contentAlignment=Alignment.CenterEnd) {
                        Text("Done",color=colors.blue,fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.SemiBold)
                    }
                }
                content()
            }
    }
}

private data class ZoneChoice(val id: String, val title: String, val sub: String = "")
private val scheduleZones = listOf(
    ZoneChoice("Asia/Dhaka","Dhaka, Bangladesh","Bangladesh Standard Time"),
    ZoneChoice("America/New_York","Eastern Time (US & Canada)","New York, USA"),
    ZoneChoice("UTC","Coordinated Universal Time"),
    ZoneChoice("Europe/London","London, UK"),
    ZoneChoice("Asia/Dubai","Dubai, UAE"),
    ZoneChoice("Asia/Singapore","Singapore"),
    ZoneChoice("Asia/Tokyo","Tokyo, Japan"),
    ZoneChoice("America/Los_Angeles","Pacific Time (US & Canada)","Los Angeles, USA"),
    ZoneChoice("Europe/Paris","Paris, France"),
    ZoneChoice("Asia/Kolkata","Kolkata, India"),
    ZoneChoice("Asia/Kathmandu","Kathmandu, Nepal"),
    ZoneChoice("Australia/Sydney","Sydney, Australia"),
)
private fun zoneTitle(id: String) = id.substringAfterLast('/').replace('_',' ')
private fun zoneOffset(z: ZonedDateTime): String {
    val n=z.offset.totalSeconds/60
    val absolute=kotlin.math.abs(n)
    return "GMT" + (if(n<0) "-" else "+") + (absolute/60).toString() +
        if(absolute%60==0) "" else ":" + (absolute%60).toString().padStart(2,'0')
}

@Composable internal fun CalendarTimeZonePanel(zoneId: String?, onClose: () -> Unit, onDone: (String?) -> Unit) {
    val colors=scheduleInk()
    val sys=remember { ZoneId.systemDefault().id }
    val defaultZone=remember(sys) { sys.takeIf { it in ZoneId.getAvailableZoneIds() } ?: "UTC" }
    var chosen by rememberSaveable(zoneId) { mutableStateOf(zoneId ?: defaultZone) }
    var locked by rememberSaveable(zoneId) { mutableStateOf(zoneId!=null) }
    var search by rememberSaveable { mutableStateOf("") }
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) { while(true) { delay(15000);now=Instant.now() } }
    val clock24=LocalCalendarWorkspace.current.clock24
    val known=remember {
        val curated=scheduleZones.associateBy { it.id }
        val all=ZoneId.getAvailableZoneIds().sorted().filterNot {
            it.startsWith("Etc/") || it.startsWith("SystemV/") || !it.contains('/')
        }.map { id -> curated[id] ?: ZoneChoice(id, zoneTitle(id), id.replace('_',' ')) }
        (scheduleZones + listOf(ZoneChoice(defaultZone,zoneTitle(defaultZone))) + all).distinctBy { it.id }
    }
    val matches=remember(search,known) {
        val term=search.trim()
        if(term.isEmpty()) emptyList() else known.filter {
            val key=it.title+" "+it.sub+" "+it.id.replace('_',' ')
            term.split(Regex("\\s+")).all { word -> key.contains(word,true) }
        }
    }
    val suggested=remember(defaultZone,chosen,known) {
        (listOf(chosen,defaultZone,"America/New_York","UTC").distinct().take(4))
            .map { id -> known.find { it.id==id } ?: ZoneChoice(id,zoneTitle(id)) }
    }
    val popular=scheduleZones.filterNot { it.id in suggested.map(ZoneChoice::id) }
    ScheduleSheet("Select Time Zone","calendar-time-zone",.67f,colors,onClose,{onDone(if(locked) chosen else null)}) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal=14.dp)
            .padding(top=7.dp,bottom=16.dp)) {
            ScheduleCard(colors) {
                Column(Modifier.padding(horizontal=10.dp,vertical=7.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        ScheduleIcon("search",colors.muted,Modifier.size(13.dp))
                        Spacer(Modifier.width(7.dp))
                        ScheduleText("Search city or time zone...",colors,12,muted=true)
                    }
                    Row(Modifier.heightIn(min=24.dp).fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        ScheduleIcon("search",colors.muted,Modifier.size(13.dp));Spacer(Modifier.width(7.dp))
                        BasicTextField(search,{search=it},Modifier.weight(1f).testTag("time-zone-search")
                            .semantics { contentDescription="Search city or time zone" },singleLine=true,
                            textStyle=TextStyle(color=colors.ink,fontSize=13.sp,lineHeight=17.sp),
                            cursorBrush=SolidColor(colors.blue))
                        if(search.isNotBlank()) Box(Modifier.size(26.dp).clickable(role=Role.Button){search=""}.semantics {
                            contentDescription="Clear search"
                        },contentAlignment=Alignment.Center) {
                            Box(Modifier.size(14.dp).background(colors.line,CircleShape),contentAlignment=Alignment.Center){
                                ScheduleIcon("close",colors.surface,Modifier.size(11.dp))
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(13.dp))
            ScheduleCard(colors) {
                Row(Modifier.fillMaxWidth().toggleable(value=locked,role=Role.Switch,onValueChange={locked=it})
                    .semantics { contentDescription="Lock event to specific time zone" }
                    .testTag("time-zone-lock").padding(horizontal=10.dp,vertical=7.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        ScheduleText("Lock event to specific time zone",colors,12,bold=true)
                        ScheduleText("Event time stays fixed regardless of device location",colors,11,muted=true)
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.width(42.dp).height(26.dp).background(if(locked)colors.blue else colors.line,CircleShape)) {
                        Box(Modifier.align(if(locked)Alignment.CenterEnd else Alignment.CenterStart).padding(2.dp)
                            .size(22.dp).shadow(1.dp,CircleShape).background(Color.White,CircleShape))
                    }
                }
            }
            @Composable fun group(heading: String, items: List<ZoneChoice>) {
                Spacer(Modifier.height(14.dp))
                ScheduleText(heading,colors,11,muted=true,modifier=Modifier.padding(start=10.dp,bottom=6.dp))
                ScheduleCard(colors) {
                    items.forEachIndexed { i,c ->
                        if(i>0) ScheduleDivider(colors,10)
                        val whenHere=now.atZone(ZoneId.of(c.id))
                        val abbreviation=whenHere.format(DateTimeFormatter.ofPattern("z",scheduleLocale))
                        val meta=listOf(c.sub.takeIf { it.isNotBlank() }, abbreviation+" ("+zoneOffset(whenHere)+")")
                            .filterNotNull().joinToString(" • ")
                        val time=whenHere.format(DateTimeFormatter.ofPattern(if(clock24)"HH:mm" else "h:mm a",scheduleLocale))
                        Row(Modifier.fillMaxWidth().heightIn(min=42.dp).clickable(role=Role.RadioButton) {
                            chosen=c.id;locked=true
                        }.semantics { selected=chosen==c.id }.testTag("time-zone-${c.id}").padding(horizontal=10.dp,vertical=6.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            if(chosen==c.id) {
                                Box(Modifier.size(14.dp).background(colors.blue,CircleShape),contentAlignment=Alignment.Center) {
                                    ScheduleIcon("check",Color.White,Modifier.size(12.dp))
                                }; Spacer(Modifier.width(9.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                ScheduleText(c.title,colors,12,bold=true)
                                ScheduleText(meta,colors,10,muted=true)
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(horizontalAlignment=Alignment.End) {
                                ScheduleText(time,colors,12,bold=true)
                                if(c.id==sys) ScheduleText("Current local time",colors,10,muted=true)
                            }
                        }
                    }
                }
            }
            val resultIds=matches.map(ZoneChoice::id).toSet()
            val matchingSuggested=if(search.isBlank()) suggested else
                (matches.take(20) + suggested).distinctBy(ZoneChoice::id)
            if(search.isNotBlank() && matches.isEmpty()) ScheduleText("No matching time zones.",colors,12,muted=true,
                    modifier=Modifier.padding(10.dp))
            group("CURRENT & SUGGESTED",matchingSuggested)
            group("POPULAR TIME ZONES",popular.filterNot { search.isNotBlank() && it.id in resultIds })
        }
    }
}

private fun ordinal(n: Int) = when(n) { 1->"first";2->"second";3->"third";4->"fourth";else->"fifth" }
private fun repeatUnitWord(unit: RepeatUnit, interval: Int = 1): String {
    val singular=when(unit){RepeatUnit.DAYS->"day";RepeatUnit.WEEKS->"week";RepeatUnit.MONTHS->"month";RepeatUnit.YEARS->"year"}
    return singular + if(interval==1) "" else "s"
}
@Composable private fun RepeatPicker(label: String, options: List<String>, selectedOption: (Int)->Unit,
    colors: ScheduleInk, modifier: Modifier = Modifier, selectedIndex: Int = -1,
    title: String = "Repeat option") {
    var open by rememberSaveable { mutableStateOf(false) }
    Row(modifier.clip(RoundedCornerShape(7.dp)).border(.7.dp,colors.line,RoundedCornerShape(7.dp))
        .clickable(role=Role.Button){open=true}.padding(horizontal=8.dp,vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically) {
        ScheduleText(label,colors,12)
        Spacer(Modifier.width(7.dp)); ScheduleIcon("step",colors.muted,Modifier.size(11.dp))
    }
    if(open) TactileModal(onDismissRequest={open=false}) {
        TactileHeader(title)
        options.forEachIndexed { index,option ->
            val chosen=selectedIndex==index
            TactileOption(title=option,glyph=if(title=="Repeat unit")TactileGlyph.Clock else TactileGlyph.Calendar,
                cue=if(chosen)TactileCue.Check else TactileCue.None,selected=chosen,
                onClick={open=false;selectedOption(index)})
            if(index<options.lastIndex)Spacer(Modifier.height(8.dp))
        }
        Spacer(Modifier.height(12.dp))
        TactileAction("Cancel",{open=false})
    }
}

@Composable internal fun CalendarRepeatPanel(day: LocalDate, rule: CalendarRepeat?, onClose: () -> Unit, onDone: (CalendarRepeat?) -> Unit) {
    val colors=scheduleInk()
    var choice by rememberSaveable(day,rule) { mutableStateOf(
        if (rule==null) "NONE" else if (rule.interval!=1 ||
            rule.unit==RepeatUnit.MONTHS && rule.weekdays.isEmpty() ||
            rule.unit==RepeatUnit.WEEKS && rule.weekdays.size>1) "CUSTOM" else rule.unit.name
    ) }
    var interval by rememberSaveable(day,rule) { mutableIntStateOf(rule?.interval ?: 1) }
    var unitName by rememberSaveable(day,rule) { mutableStateOf(rule?.unit?.name ?: RepeatUnit.WEEKS.name) }
    var monthlyOrdinal by rememberSaveable(day,rule) {
        mutableStateOf(rule?.unit==RepeatUnit.MONTHS && rule.weekdays.isNotEmpty())
    }
    var days by rememberSaveable(day,rule) { mutableStateOf(rule?.weekdays?.sorted()?.joinToString(",") ?: day.dayOfWeek.value.toString()) }
    var endMode by rememberSaveable(day,rule) { mutableStateOf(if(rule?.until!=null)"DATE" else if(rule?.count!=null)"COUNT" else "NEVER") }
    var endDate by rememberSaveable(day,rule) { mutableStateOf((rule?.until?.coerceAtLeast(day) ?: day.plusMonths(3).coerceAtMost(LocalDate.of(2100,12,31))).toString()) }
    var count by rememberSaveable(day,rule) { mutableIntStateOf(rule?.count ?: 10) }
    var details by rememberSaveable { mutableStateOf(true) }
    var countDialog by rememberSaveable { mutableStateOf(false) }
    var dateDialog by rememberSaveable { mutableStateOf(false) }
    var editingInterval by rememberSaveable { mutableStateOf(false) }
    var countText by rememberSaveable { mutableStateOf("") }
    val unit=RepeatUnit.valueOf(unitName)
    val weekdays=days.split(",").mapNotNull(String::toIntOrNull).toSet()+day.dayOfWeek.value
    val until=LocalDate.parse(endDate)
    fun preset(which: String) {
        choice=which
        if(which=="NONE") return
        if(which=="CUSTOM"){details=true;return}
        unitName=which;interval=1;days=day.dayOfWeek.value.toString()
        monthlyOrdinal=which==RepeatUnit.MONTHS.name;details=true
    }
    fun custom() { choice="CUSTOM";details=true }
    fun chosenRule(): CalendarRepeat? {
        if(choice=="NONE") return null
        val relevant=when(unit) {
            RepeatUnit.WEEKS -> weekdays+day.dayOfWeek.value
            RepeatUnit.MONTHS -> if(monthlyOrdinal)setOf(day.dayOfWeek.value) else emptySet()
            else -> emptySet()
        }
        return CalendarRepeat(unit,interval,relevant,if(endMode=="DATE")until else null,if(endMode=="COUNT")count else null).validate(day)
    }
    ScheduleSheet("Repeat Rules","calendar-repeat-rules",.635f,colors,onClose,{onDone(chosenRule())}) {
        ScheduleDivider(colors)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal=14.dp)
            .padding(top=14.dp,bottom=14.dp)) {
            val rows=listOf(
                Triple("NONE","Does not repeat",""),
                Triple(RepeatUnit.DAYS.name,"Daily","Every day"),
                Triple(RepeatUnit.WEEKS.name,"Weekly","Every "+displayWeekday(day.dayOfWeek.value)),
                Triple(RepeatUnit.MONTHS.name,"Monthly","Every "+ordinal((day.dayOfMonth-1)/7+1)+" "+displayWeekday(day.dayOfWeek.value)),
                Triple(RepeatUnit.YEARS.name,"Yearly","Every "+displayDate(day,"MMMM d")),
                Triple("CUSTOM","Custom...","")
            )
            ScheduleCard(colors) {
                rows.forEachIndexed { i,(key,title,caption) ->
                    if(i>0)ScheduleDivider(colors,34)
                    Row(Modifier.fillMaxWidth().heightIn(min=33.dp).clickable(role=Role.RadioButton){preset(key)}
                        .testTag("repeat-preset-${key.lowercase()}").semantics { selected=choice==key }
                        .padding(horizontal=10.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
                        Box(Modifier.width(24.dp),contentAlignment=Alignment.CenterStart) {
                            if(choice==key)ScheduleIcon("check",colors.blue,Modifier.size(15.dp))
                        }
                        ScheduleText(title,colors,12,bold=true,modifier=Modifier.weight(1f))
                        if(caption.isNotBlank()) ScheduleText(caption,colors,12,muted=true,
                            modifier=Modifier.padding(start=6.dp))
                        if(key=="CUSTOM")ScheduleIcon("chevron",colors.muted)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            if(details) ScheduleCard(colors) {
                Column(Modifier.padding(10.dp)) {
                    ScheduleText("CUSTOM RULE DETAILS",colors,11,muted=true)
                    Spacer(Modifier.height(7.dp))
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        ScheduleText("Repeat every",colors,12,bold=true,modifier=Modifier.weight(1f))
                        Row(Modifier.testTag("repeat-interval").clip(RoundedCornerShape(7.dp))
                            .border(.7.dp,colors.line,RoundedCornerShape(7.dp)).clickable(role=Role.Button){
                                editingInterval=true; countText=interval.toString();countDialog=true
                            }.padding(horizontal=8.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
                            ScheduleText(interval.toString(),colors);Spacer(Modifier.width(7.dp))
                            ScheduleIcon("step",colors.muted,Modifier.size(11.dp))
                        }
                        Spacer(Modifier.width(7.dp))
                        RepeatPicker(repeatUnitWord(unit)+"(s)",RepeatUnit.entries.map {repeatUnitWord(it,2)},
                            {unitName=RepeatUnit.entries[it].name;monthlyOrdinal=false;custom()},colors,
                            Modifier.testTag("repeat-unit"),selectedIndex=RepeatUnit.entries.indexOf(unit),title="Repeat unit")
                    }
                    if(unit==RepeatUnit.WEEKS || choice=="NONE") {
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                            listOf(7,1,2,3,4,5,6).forEach { number ->
                                val set=number in weekdays
                                Box(Modifier.size(29.dp).clip(CircleShape).background(if(set)colors.blue else colors.card)
                                    .border(.7.dp,if(set)colors.blue else colors.line,CircleShape)
                                    .clickable(role=Role.Checkbox) {
                                        val next=(if(number in weekdays && number!=day.dayOfWeek.value)weekdays-number else weekdays+number)+day.dayOfWeek.value
                                        days=next.sorted().joinToString(",");unitName=RepeatUnit.WEEKS.name;custom()
                                    }.semantics {selected=set;contentDescription=displayWeekday(number)}
                                    .testTag("repeat-weekday-$number"),contentAlignment=Alignment.Center){
                                    Text(displayWeekday(number,true).take(1),fontSize=12.sp,
                                        color=if(set)Color.White else colors.ink)
                                }
                            }
                        }
                    }
                    if(unit==RepeatUnit.MONTHS) {
                        Spacer(Modifier.height(7.dp))
                        RepeatPicker(if(monthlyOrdinal)ordinal((day.dayOfMonth-1)/7+1)+" "+displayWeekday(day.dayOfWeek.value)
                        else "Day "+day.dayOfMonth,listOf("Day "+day.dayOfMonth,ordinal((day.dayOfMonth-1)/7+1)+" "+displayWeekday(day.dayOfWeek.value)),
                        {monthlyOrdinal=it==1;custom()},colors,Modifier.testTag("repeat-monthly-pattern"),
                        selectedIndex=if(monthlyOrdinal)1 else 0,title="Monthly pattern")
                    }
                    Spacer(Modifier.height(9.dp))
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        ScheduleText("Ends",colors,12,bold=true,modifier=Modifier.width(45.dp))
                        Row(Modifier.weight(1f).clip(RoundedCornerShape(7.dp)).background(colors.chip),
                            verticalAlignment=Alignment.CenterVertically) {
                            listOf("NEVER","DATE","COUNT").forEach { key ->
                                val label=when(key) {"NEVER"->"Never";"DATE"->"On date";else->"After"}
                                val sub=when(key) {"DATE"->displayDate(until);"COUNT"->"$count occurrences";else->""}
                                Column(Modifier.weight(1f).padding(2.dp).clip(RoundedCornerShape(6.dp))
                                    .background(if(endMode==key)colors.card else Color.Transparent)
                                    .clickable(role=Role.RadioButton){endMode=key;if(choice=="NONE")custom()}
                                    .semantics {selected=endMode==key}.testTag("repeat-end-${key.lowercase()}")
                                    .heightIn(min=35.dp).padding(horizontal=2.dp,vertical=4.dp),
                                    verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
                                    Text(label,color=colors.ink,fontSize=12.sp,lineHeight=15.sp,fontWeight=if(endMode==key)FontWeight.SemiBold else FontWeight.Normal)
                                    if(sub.isNotBlank()) Text(sub,color=colors.muted,fontSize=10.sp,lineHeight=13.sp)
                                }
                            }
                        }
                    }
                    if(endMode=="DATE" || endMode=="COUNT") {
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).border(.7.dp,colors.line,RoundedCornerShape(8.dp))
                            .clickable(role=Role.Button) {
                                if(endMode=="DATE") { dateDialog=true } else {editingInterval=false;countText=count.toString();countDialog=true}
                            }.heightIn(min=28.dp).padding(horizontal=8.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
                            ScheduleText(if(endMode=="DATE")"End Date: "+displayDate(until,"MMMM d, yyyy") else "Occurrences: $count",
                                colors,12,modifier=Modifier.weight(1f))
                            ScheduleIcon(if(endMode=="DATE")"calendar" else "step",colors.ink)
                        }
                    }
                }
            }
            Spacer(Modifier.height(9.dp))
            val current=chosenRule()
            val summary=remember(current,day) {
                if(current==null) "This event will not repeat."
                else {
                    val occurrence=if(current.count!=null)current.count else if(current.until!=null)
                        repeatDates(day,current,day,current.until).size else null
                    val frequency=when {
                        current.unit==RepeatUnit.WEEKS && current.interval==1 && current.weekdays.isNotEmpty() ->
                            "every "+current.weekdays.sorted().joinToString(", "){displayWeekday(it)}
                        current.unit==RepeatUnit.MONTHS && current.weekdays.isNotEmpty() ->
                            "every "+(if(current.interval==1) "month" else current.interval.toString()+" months")+" on the "+ordinal((day.dayOfMonth-1)/7+1)+" "+displayWeekday(day.dayOfWeek.value)
                        else -> "every "+(if(current.interval==1)"" else current.interval.toString()+" ")+repeatUnitWord(current.unit,current.interval)
                    }
                    "Event will repeat $frequency starting ${displayDate(day)}" +
                        (if(current.until!=null)", until "+displayDate(current.until) else "") +
                        (if(occurrence!=null)" ($occurrence occurrences)." else ".")
                }
            }
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(colors.blueSoft).padding(10.dp)) {
                ScheduleText(summary,colors,11,modifier=Modifier.testTag("repeat-rule-summary"))
            }
        }
    }
    if(dateDialog) TactileDatePicker(
        initial=until,first=day,last=LocalDate.of(2100,12,31),
        onDismissRequest={dateDialog=false},
        onConfirm={value->endDate=value.coerceAtLeast(day).toString();dateDialog=false},title="Repeat end date")
    if(countDialog) {
        val maximum=if(editingInterval)366 else 10000
        val value=countText.toIntOrNull()?.takeIf { it in 1..maximum }
        TactileAlert(onDismissRequest={countDialog=false},
            title={Text(if(editingInterval)"Repeat interval" else "Number of occurrences",color=colors.ink)},
            text={
                Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    ScheduleText("Enter a value from 1 to "+if(editingInterval)"366" else "10,000",colors,12,muted=true)
                    BasicTextField(countText,{countText=it.filter(Char::isDigit).take(5)},singleLine=true,
                        textStyle=TextStyle(color=colors.ink,fontSize=16.sp,lineHeight=22.sp),
                        cursorBrush=SolidColor(colors.blue),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),
                        modifier=Modifier.fillMaxWidth().clip(scheduleRadius).background(colors.card)
                            .border(.75.dp,colors.line,scheduleRadius).padding(12.dp)
                            .testTag("repeat-number-input").semantics {
                                contentDescription=if(editingInterval)"Repeat interval" else "Number of occurrences"
                            })
                }
            },
            confirmButton={TactileAction("Done",{
                value?.let { selected ->
                    if(editingInterval){interval=selected;custom()} else count=selected
                    countDialog=false
                }
            },primary=true,enabled=value!=null)},
            dismissButton={TactileAction("Cancel",{countDialog=false})})
    }
}
