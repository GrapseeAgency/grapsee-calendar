package com.grapsee.calendar

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private data class EventPaper(
    val root: Color, val well: Color, val card: Color, val border: Color, val chip: Color,
    val ink: Color, val muted: Color, val blue: Color, val blueTint: Color, val red: Color,
    val profile: Color,
)
private val eventLight = EventPaper(Color(0xfffaf9f4), Color(0xfff8f5ef), Color(0xfffdfcf8), Color(0xffddd9d1),
    Color(0xfff0ede6), Color(0xff171815), Color(0xff565550), Color(0xff2758b4), Color(0xffe5ebfa),
    Color(0xff9d353e), Color(0xffdcd4c7))
private val eventDark = EventPaper(Color(0xff17191d), Color(0xff1e2025), Color(0xff25282e), Color(0xff40434a),
    Color(0xff33373e), Color(0xfff2f1ec), Color(0xffc5c4bd), Color(0xffbed0ff), Color(0xff293958),
    Color(0xffff9ba5), Color(0xff454138))

private val fullEventDate = DateTimeFormatter.ofPattern("EEEE, MMMM d, uuuu")
private val compactEventDate = DateTimeFormatter.ofPattern("EEEE, MMM d, uuuu")
private val narrowEventDate = DateTimeFormatter.ofPattern("MMM d, uuuu")
private val compactWhen = DateTimeFormatter.ofPattern("h:mm a")
private val eventInset = 13.5.dp
private val eventRadius = RoundedCornerShape(10.dp)
private fun eventHours(minute: Int): String = "%02d:%02d".format(Locale.ROOT, minute / 60, minute % 60)
private fun eventDuration(minutes: Int): String = listOfNotNull(
    if (minutes >= 60) "${minutes / 60}h" else null,
    if (minutes % 60 > 0 || minutes < 60) "${minutes % 60}m" else null,
).joinToString(" ")
@Composable private fun eventStripe(category: EventCategory): Color = calendarCategoryAccent(category,when (category) {
    EventCategory.WORK -> Color(0xff3569d7)
    EventCategory.PERSONAL -> Color(0xff32966a)
    EventCategory.FOCUS -> Color(0xff864fca)
    EventCategory.GENERAL -> Color(0xff797b74)
})
private fun zoneFor(event: Entry): String {
    val zone = event.zoneId?.let(ZoneId::of) ?: ZoneId.systemDefault()
    val minute = event.start ?: 12 * 60
    val display = event.day.atTime(minute / 60, minute % 60).atZone(zone)
    return DateTimeFormatter.ofPattern("z (O)").format(display)
}

internal fun encodeEditorRepeat(rule: CalendarRepeat?): String? = rule?.let {
    listOf(it.unit.name,it.interval.toString(),it.weekdays.sorted().joinToString(","),
        it.until?.toString().orEmpty(),it.count?.toString().orEmpty()).joinToString("|")
}
internal fun decodeEditorRepeat(raw: String?): CalendarRepeat? = raw?.split('|')?.let { v ->
    CalendarRepeat(RepeatUnit.valueOf(v[0]),v[1].toInt(),v[2].split(',').mapNotNull(String::toIntOrNull).toSet(),
        v[3].takeIf(String::isNotBlank)?.let(LocalDate::parse),v[4].toIntOrNull())
}
private fun eventRepeatLabel(rule: CalendarRepeat?,day: LocalDate): String {
    if(rule==null) return "Does not repeat"
    val freq=when(rule.unit) { RepeatUnit.DAYS->"day";RepeatUnit.WEEKS->"week";RepeatUnit.MONTHS->"month";RepeatUnit.YEARS->"year" }
    val name=if(rule.interval==1) "Every $freq" else "Every ${rule.interval} ${freq}s"
    val days = if(rule.unit==RepeatUnit.WEEKS) (rule.weekdays.ifEmpty{setOf(day.dayOfWeek.value)})
        .sorted().joinToString(", ") { java.time.DayOfWeek.of(it).getDisplayName(java.time.format.TextStyle.SHORT,Locale.getDefault()) }
        else ""
    return if(days.isBlank()) name else "$name • $days"
}
private fun noticeSummary(prefs: NoticePreferences,event: Entry,clock24:Boolean): String = when {
    !prefs.localEnabled -> "Local alerts off"
    event.bucketId in prefs.mutedCalendarIds -> "Muted for this calendar"
    event.start==null -> "On the event day at " + calendarTime(prefs.allDayMinute,clock24)
    else -> listOfNotNull(prefs.firstLead,prefs.secondLead).distinct().joinToString(" • ") {
        if(it==0) "At event time" else "${it}m before"
    }.ifEmpty { "No default alerts" }
}
private enum class EventMark { BACK, EDIT, EXPORT, PROFILE, CALENDAR, PIN, NOTES, REPEAT, BELL, PLUS, CHEVRON, FORWARD }
@Composable
private fun EventIcon(mark: EventMark, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(17.dp)) {
        val u = size.minDimension / 24
        val width = 1.65f * u
        fun p(x: Float, y: Float) = Offset(x * u, y * u)
        fun line(x: Float, y: Float, x2: Float, y2: Float) =
            drawLine(color, p(x, y), p(x2, y2), width, StrokeCap.Round)
        fun path(points: List<Pair<Float, Float>>, close: Boolean = false) {
            val outline = Path().apply {
                moveTo(points.first().first * u, points.first().second * u)
                points.drop(1).forEach { (x, y) -> lineTo(x * u, y * u) }
                if (close) this.close()
            }
            drawPath(outline, color, style = Stroke(width, cap = StrokeCap.Round))
        }
        when (mark) {
            EventMark.BACK -> path(listOf(15f to 4f, 7f to 12f, 15f to 20f))
            EventMark.CHEVRON -> path(listOf(6f to 9f, 12f to 15f, 18f to 9f))
            EventMark.FORWARD -> path(listOf(9f to 5f, 16f to 12f, 9f to 19f))
            EventMark.EDIT -> {
                path(listOf(4f to 17f, 16f to 5f, 19f to 8f, 7f to 20f, 3f to 21f), true)
                line(14f, 7f, 17f, 10f)
            }
            EventMark.EXPORT -> {
                path(listOf(8f to 9f, 5f to 9f, 5f to 21f, 19f to 21f, 19f to 9f, 16f to 9f))
                path(listOf(8f to 7f, 12f to 3f, 16f to 7f))
                line(12f, 3f, 12f, 15f)
            }
            EventMark.PROFILE -> {
                drawCircle(color, 4.2f * u, p(12f, 8f))
                val shoulders = Path().apply {
                    moveTo(4f * u, 21f * u)
                    cubicTo(4.8f * u, 16f * u, 8.2f * u, 13.1f * u, 12f * u, 13.1f * u)
                    cubicTo(15.8f * u, 13.1f * u, 19.2f * u, 16f * u, 20f * u, 21f * u)
                    close()
                }
                drawPath(shoulders, color)
            }
            EventMark.CALENDAR -> {
                path(listOf(4f to 6f, 20f to 6f, 20f to 21f, 4f to 21f), true)
                line(5f, 10f, 19f, 10f); line(8f, 4f, 8f, 8f); line(16f, 4f, 16f, 8f)
                for (y in listOf(13f, 17f)) for (x in listOf(8f, 12f, 16f)) drawCircle(color, 0.8f * u, p(x, y))
            }
            EventMark.PIN -> {
                val outline = Path().apply {
                    moveTo(12f * u, 22f * u)
                    cubicTo(9f * u, 19f * u, 4f * u, 15f * u, 4f * u, 10f * u)
                    cubicTo(4f * u, 0f, 20f * u, 0f, 20f * u, 10f * u)
                    cubicTo(20f * u, 15f * u, 15f * u, 19f * u, 12f * u, 22f * u)
                }
                drawPath(outline, color, style = Stroke(width))
                drawCircle(color, 2.6f * u, p(12f, 10f), style = Stroke(width))
            }
            EventMark.NOTES -> {
                path(listOf(5f to 3f, 19f to 3f, 19f to 21f, 5f to 21f), true)
                line(8f, 8f, 16f, 8f); line(8f, 12f, 16f, 12f); line(8f, 16f, 13f, 16f)
            }
            EventMark.REPEAT -> {
                path(listOf(3f to 11f, 3f to 7f, 6f to 5f, 19f to 5f, 16f to 2f))
                line(19f, 5f, 16f, 8f)
                path(listOf(21f to 13f, 21f to 17f, 18f to 19f, 5f to 19f, 8f to 22f))
                line(5f, 19f, 8f, 16f)
            }
            EventMark.BELL -> {
                path(listOf(4f to 17f, 6f to 14f, 7f to 7f, 10f to 4f, 14f to 4f, 17f to 7f, 18f to 14f, 20f to 17f), true)
                path(listOf(10f to 19f, 12f to 21f, 14f to 19f))
            }
            EventMark.PLUS -> { line(5f, 12f, 19f, 12f); line(12f, 5f, 12f, 19f) }
        }
    }
}

@Composable
private fun PaperCard(paper: EventPaper, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.fillMaxWidth().shadow(1.dp, eventRadius).clip(eventRadius).background(paper.card)
        .border(0.75.dp, paper.border, eventRadius), content = content)
}

@Composable
private fun PaperText(text: String, paper: EventPaper, strong: Boolean = false, muted: Boolean = false,
    modifier: Modifier = Modifier, size: Int = 12, maxLines: Int = Int.MAX_VALUE, scaled:Boolean=true) {
    Text(text, modifier, color = if (muted) paper.muted else paper.ink,
        fontSize = if(scaled)calendarEventSp(size) else size.sp,
        lineHeight = if(scaled)calendarEventSp(size + 4) else (size+4).sp, letterSpacing = 0.sp, maxLines = maxLines,
        overflow = if (maxLines == 1) TextOverflow.Ellipsis else TextOverflow.Clip,
        fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal)
}

@Composable
private fun PaperSection(paper: EventPaper, icon: EventMark, minHeight: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit) {
    PaperCard(paper, Modifier.heightIn(min = minHeight)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 10.5.dp),
            horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            EventIcon(icon, paper.muted, Modifier.padding(top = 1.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp), content = content)
        }
    }
}

@Composable
private fun PaperAction(text: String, modifier: Modifier = Modifier, color: Color, fill: Color,
    click: () -> Unit, enabled: Boolean = true, border: Color? = null, icon: EventMark? = null) {
    val shape = RoundedCornerShape(8.dp)
    Row(modifier.clip(shape).background(fill)
        .then(if (border != null) Modifier.border(0.75.dp, border, shape) else Modifier)
        .clickable(enabled = enabled, role = Role.Button, onClick = click)
        .padding(horizontal = 9.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            EventIcon(icon, color)
            if (text.isNotEmpty()) Spacer(Modifier.width(5.dp))
        }
        if (text.isNotEmpty()) Text(text, color = if (enabled) color else color.copy(alpha = 0.56f),
            fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = 0.sp)
    }
}

@Composable
private fun EventScreenFrame(
    paper: EventPaper, tag: String, content: @Composable ColumnScope.(Boolean) -> Unit,
) {
    val safe = WindowInsets.safeDrawing
    val safeTop = safe.asPaddingValues().calculateTopPadding()
    BoxWithConstraints(Modifier.fillMaxSize().testTag(tag).background(paper.root).windowInsetsPadding(safe)) {
        val compact = maxHeight < 665.dp || maxWidth > maxHeight
        val ornament = if (compact) 0.dp else (41.5.dp - safeTop).coerceIn(0.dp, 24.dp)
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.height(ornament))
            content(compact)
        }
    }
}

@Composable
private fun CalendarPill(label: String, color: Color, fill: Color, dot: Color? = null,
    onSelect: (() -> Unit)? = null, enabled: Boolean = true) {
    Row(Modifier.clip(RoundedCornerShape(8.dp)).background(fill)
        .then(if (onSelect != null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onSelect) else Modifier)
        .padding(horizontal = 7.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        if (dot != null) Spacer(Modifier.size(6.dp).background(dot, CircleShape))
        Text(label, color = color, fontSize = calendarEventSp(10.5), lineHeight = calendarEventSp(15), letterSpacing = 0.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable private fun stripeName(category: EventCategory) = calendarCategoryName(category,when (category) {
    EventCategory.WORK -> "Cobalt Blue"
    EventCategory.PERSONAL -> "Leaf Green"
    EventCategory.FOCUS -> "Iris Purple"
    EventCategory.GENERAL -> "Stone Gray"
})

@Composable
private fun EventSettings(paper: EventPaper, onSettings: () -> Unit) {
    Box(Modifier.size(35.dp, 46.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onSettings)
        .semantics { contentDescription = "Account & Settings" }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(24.dp).background(paper.profile, CircleShape), contentAlignment = Alignment.Center) {
            EventIcon(EventMark.PROFILE, paper.muted)
        }
    }
}

@Composable
internal fun CalendarEventDetail(
    event: Entry, calendar: String, onBack: () -> Unit, onEdit: () -> Unit, onExport: () -> Unit,
    onDuplicate: () -> Unit, onDelete: () -> Unit, onQuickAdd: () -> Unit, onSettings: () -> Unit,
) {
    val paper = if (calendarDarkTheme()) eventDark else eventLight
    val context = LocalContext.current
    val clock24=LocalCalendarWorkspace.current.clock24
    var linkError by rememberSaveable(event.id) { mutableStateOf(false) }
    var mapError by rememberSaveable(event.id) { mutableStateOf(false) }
    BackHandler(onBack = onBack)
    EventScreenFrame(paper, "event-detail") { compact ->
        Row(Modifier.fillMaxWidth().heightIn(min = 47.dp).padding(start = 9.dp, end = 9.5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            PaperAction("", Modifier.sizeIn(minHeight = 39.dp).semantics { contentDescription = "Back" },
                paper.muted, Color.Transparent, onBack, icon = EventMark.BACK)
            PaperText("Event Detail", paper, strong = true, modifier = Modifier.weight(1f).semantics { heading() },
                size = 17, maxLines = if (LocalDensity.current.fontScale < 1.3f) 1 else Int.MAX_VALUE,scaled=false)
            PaperAction("Edit", Modifier.testTag("event-edit"), paper.ink, Color.Transparent, onEdit, icon = EventMark.EDIT)
            PaperAction("Export", Modifier.testTag("event-export"), paper.ink, Color.Transparent, onExport, icon = EventMark.EXPORT)
            EventSettings(paper, onSettings)
        }
        HorizontalDivider(thickness = 0.75.dp, color = paper.border)
        val gap = if (compact) 8.dp else 10.5.dp
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(paper.well)) {
            val veryShort = maxHeight < 110.dp
            val singleLineTitle = maxWidth >= 375.dp && LocalDensity.current.fontScale*calendarEventScale() <= 1.25f && calendarEventScale()<=1f
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(start = eventInset, end = eventInset, top = if (compact) 8.dp else 14.5.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(gap)) {
                PaperCard(paper, Modifier.padding(bottom = if (compact) 0.dp else 4.dp)
                    .heightIn(min = if (compact) 0.dp else 76.dp)) {
                    Box(Modifier.matchParentSize()) {
                        Spacer(Modifier.fillMaxHeight().width(4.dp).background(eventStripe(event.category)))
                    }
                    Column(Modifier.padding(start = 18.dp, end = 12.dp, top = 13.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        PaperText(event.title, paper, strong = true, size = 18,
                            maxLines = if (singleLineTitle) 1 else Int.MAX_VALUE)
                        val tones=calendarAlternativeTones(event.category)
                        CalendarPill(calendar, tones?.label?:paper.blue, tones?.pill?:paper.blueTint, eventStripe(event.category))
                    }
                }
                PaperSection(paper, EventMark.CALENDAR, if (compact) 0.dp else 93.dp) {
                    PaperText(event.day.format(fullEventDate), paper, strong = true, size = 13)
                    if (event.start != null && event.end != null) {
                        PaperText(calendarTime(event.start,clock24) + " – " + calendarTime(event.end,clock24), paper, strong = true, size = 17)
                        PaperText("(${eventDuration(event.end - event.start)})", paper, muted = true)
                    } else PaperText("All day", paper, strong = true, size = 17)
                    PaperText((if(event.zoneId==null) "Local time" else "Locked zone") + " • ${zoneFor(event)}",
                        paper, muted = true, size = 11)
                    val displayZone=LocalCalendarDisplayZone.current
                    if(event.zoneId!=null && event.zoneId!=displayZone.id){
                        lockedEventInterval(event,event.day)?.let{(begin,end)->
                            val deviceStart=begin.atZone(displayZone);val deviceEnd=end.atZone(displayZone)
                            val startMinute=deviceStart.hour*60+deviceStart.minute
                            val endMinute=deviceEnd.hour*60+deviceEnd.minute
                            val from=deviceStart.toLocalDate().format(fullEventDate)+" "+calendarTime(startMinute,clock24)
                            val to=(if(deviceEnd.toLocalDate()!=deviceStart.toLocalDate())deviceEnd.toLocalDate().format(fullEventDate)+" " else "")+calendarTime(endMinute,clock24)
                            PaperText("Device time • $from – $to",paper,muted=true,size=11)
                        }
                    }
                }
                if (event.location.isNotBlank() || event.url.isNotBlank()) PaperSection(paper, EventMark.PIN, if (compact) 0.dp else 71.dp) {
                    val mapPrefs=LocalCalendarWorkspace.current.links
                    if (event.location.isNotBlank()) {
                        val link=mapPrefs.showLocationLink
                        PaperText(event.location, paper, strong = true, size = 13,
                            modifier=if(link)Modifier.clickable(role=Role.Button,onClickLabel="Open location in maps"){
                                mapError=!openCalendarLocation(context,mapPrefs,event.location)
                            } else Modifier)
                        if(link && mapError) PaperText("No maps app could open this location.",paper,muted=true,size=11)
                    }
                    if (event.url.isNotBlank()) {
                        val uri = Uri.parse(event.url)
                        val openable = (uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) &&
                            !uri.host.isNullOrBlank() && uri.userInfo == null
                        Text(event.url, Modifier.then(if (openable) Modifier.clickable(role = Role.Button) {
                            linkError = false
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
                            } catch (_: ActivityNotFoundException) { linkError = true }
                              catch (_: SecurityException) { linkError = true }
                        } else Modifier), color = if (openable) paper.blue else paper.muted, fontSize = calendarEventSp(11),
                            lineHeight = calendarEventSp(15), maxLines = 3, overflow = TextOverflow.Ellipsis)
                        if (linkError) PaperText("No browser could open this link.", paper, muted = true, size = 11)
                    }
                }
                PaperSection(paper, EventMark.NOTES, if (!compact && event.notes.length >= 120) 106.dp else 0.dp) {
                    PaperText("Notes", paper, strong = true, size = 13)
                    PaperText(event.notes.ifBlank { "No notes." }, paper, muted = event.notes.isBlank())
                }
                PaperSection(paper, EventMark.REPEAT, if (compact) 0.dp else 73.dp) {
                    PaperText("Repeat", paper, strong = true, size = 13)
                    PaperText(eventRepeatLabel(event.repeat,event.day), paper)
                    event.repeat?.until?.let { PaperText("Ends ${it.format(compactEventDate)}",paper,muted=true,size=11) }
                    event.repeat?.count?.let { PaperText("$it occurrences",paper,muted=true,size=11) }
                }
                PaperSection(paper, EventMark.BELL, if (compact) 0.dp else 90.dp) {
                    PaperText("Alerts", paper, strong = true, size = 13)
                    PaperText(noticeSummary(LocalCalendarWorkspace.current.notice,event,clock24), paper)
                    if (!compact) PaperText("Uses the calendar’s local alert settings.", paper, muted = true, size = 11)
                }
                PaperSection(paper, EventMark.CALENDAR, 59.dp) {
                    PaperText("Calendar: $calendar", paper, strong = true, size = 13)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val tones=calendarAlternativeTones(event.category)
                        CalendarPill("Color: ${stripeName(event.category)}",tones?.label?:paper.blue,tones?.pill?:paper.blueTint)
                        CalendarPill("Stored locally", paper.muted, paper.chip)
                    }
                }
                    if (veryShort) DetailActionStrip(paper, onDelete, onDuplicate, Modifier.padding(end = 55.dp))
                }
                if (!veryShort) DetailActionStrip(paper, onDelete, onDuplicate,
                    Modifier.padding(start = eventInset, end = eventInset + 47.dp, top = 2.dp, bottom = 3.dp))
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(end = eventInset, bottom = if (compact) 6.dp else 13.dp)
                .size(42.dp).shadow(3.dp, CircleShape).clip(CircleShape).background(Color(0xff315fd4))
                .clickable(role = Role.Button, onClick = onQuickAdd).semantics { contentDescription = "New event" },
                contentAlignment = Alignment.Center) { EventIcon(EventMark.PLUS, Color.White) }
        }
        EventFooter("Add event for ${event.day.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault())}…",
            paper, enabled = true, tag = "detail-add", icon = EventMark.PLUS, click = onQuickAdd)
    }
}

@Composable
private fun DetailActionStrip(paper: EventPaper, onDelete: () -> Unit, onDuplicate: () -> Unit, modifier: Modifier) {
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        PaperAction("Delete Event", Modifier.testTag("event-delete"), paper.red, paper.card, onDelete, border = paper.border)
        PaperAction("Duplicate", Modifier.testTag("event-duplicate"), paper.ink, paper.card, onDuplicate, border = paper.border)
    }
}

@Composable
private fun EventFooter(label: String, paper: EventPaper, enabled: Boolean, tag: String,
    icon: EventMark? = null, click: () -> Unit) {
    HorizontalDivider(thickness = 0.75.dp, color = paper.border)
    Box(Modifier.fillMaxWidth().imePadding().padding(horizontal = eventInset, vertical = 9.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 34.dp).shadow(0.75.dp, eventRadius)
            .clip(eventRadius).background(paper.card).border(0.75.dp, paper.border, eventRadius)
            .clickable(enabled = enabled, role = Role.Button, onClick = click).testTag(tag)
            .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (icon == null) Arrangement.Center else Arrangement.Start) {
            if (icon != null) {
                EventIcon(icon, paper.muted)
                Spacer(Modifier.width(7.dp))
            }
            PaperText(label, paper, strong = icon == null, muted = icon != null,scaled=false)
        }
    }
}

@Composable
private fun FormInput(value: String, change: (String) -> Unit, hint: String, tag: String,
    paper: EventPaper, enabled: Boolean, title: Boolean = false, lines: Int = 1,
    keyboard: KeyboardType = KeyboardType.Text) {
    val style = TextStyle(
        color = paper.ink, fontSize = calendarEventSp(if(title)18 else 12), lineHeight = calendarEventSp(if(title)23 else 16),
        fontWeight = if (title) FontWeight.SemiBold else FontWeight.Normal, letterSpacing = 0.sp,
    )
    BasicTextField(value, change, enabled = enabled, singleLine = lines == 1, minLines = lines,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = Modifier.fillMaxWidth().testTag(tag).semantics { contentDescription = hint },
        textStyle = style, cursorBrush = SolidColor(paper.blue),
        decorationBox = { input ->
            Box(Modifier.fillMaxWidth().heightIn(min = if (title) 32.dp else 27.dp),
                contentAlignment = if (lines == 1) Alignment.CenterStart else Alignment.TopStart) {
                if (value.isEmpty()) Text(hint, style = style.copy(color = paper.muted))
                input()
            }
        },
    )
}

@Composable
internal fun CalendarEventForm(
    event: Entry?, initial: Entry, calendars: List<CalendarBucket>, busy: Boolean, scheduled: List<Entry>,
    onCancel: () -> Unit, onSave: (Entry) -> Unit,
    onTemplates: (LocalDate,String?,CalendarRepeat?) -> Unit, onSettings: () -> Unit, onAlerts: () -> Unit,
) {
    val paper = if (calendarDarkTheme()) eventDark else eventLight
    val prefs = LocalCalendarWorkspace.current
    val seed = initial
    var title by rememberSaveable(seed.id, seed.title) { mutableStateOf(seed.title) }
    var dateText by rememberSaveable(seed.id, seed.day) { mutableStateOf(seed.day.toString()) }
    var allDay by rememberSaveable(seed.id, seed.start) { mutableStateOf(seed.start == null) }
    var start by rememberSaveable(seed.id, seed.start) { mutableIntStateOf(seed.start ?: 540) }
    var end by rememberSaveable(seed.id, seed.end) { mutableIntStateOf(seed.end ?: ((seed.start ?: 540)+prefs.defaultDuration).coerceAtMost(1439)) }
    var location by rememberSaveable(seed.id, seed.location) { mutableStateOf(seed.location) }
    var url by rememberSaveable(seed.id, seed.url) { mutableStateOf(seed.url) }
    var notes by rememberSaveable(seed.id, seed.notes) { mutableStateOf(seed.notes) }
    var category by rememberSaveable(seed.id, seed.category) { mutableStateOf(seed.category) }
    var calendarId by rememberSaveable(seed.id, seed.calendarId) { mutableStateOf(seed.calendarId) }
    var options by rememberSaveable(seed.id) { mutableStateOf(false) }
    var issue by rememberSaveable(seed.id) { mutableStateOf<String?>(null) }
    var zone by rememberSaveable(seed.id,seed.zoneId) { mutableStateOf(seed.zoneId) }
    var repeatText by rememberSaveable(seed.id,seed.repeat) { mutableStateOf(encodeEditorRepeat(seed.repeat)) }
    var sheet by rememberSaveable(seed.id) { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<Entry?>(null) }
    var conflict by remember { mutableStateOf<CalendarConflictPreview?>(null) }
    val repeatRule = remember(repeatText) { decodeEditorRepeat(repeatText) }
    val canPreviewRepeats = remember(scheduled, seed.id, repeatRule) {
        repeatRule != null && calendarCanPreviewRepeats(scheduled, seed.id, repeatRule)
    }
    val day = LocalDate.parse(dateText)
    val chosenCalendar = calendars.firstOrNull { it.id == calendarId }
        ?: calendars.firstOrNull { it.category == category }

    fun save() {
        if (busy) return
        runCatching {
            seed.copy(title = title.trim(), day = day, start = if (allDay) null else start,
                end = if (allDay) null else end, notes = notes.trim(), category = category,
                location = location.trim(), url = url.trim(), calendarId = calendarId,
                zoneId=if(allDay)null else zone, repeat=repeatRule).validate()
        }.onSuccess { draft ->
            conflict = if (prefs.notice.conflictWarning) calendarConflictPreview(draft, scheduled) else null
            if(conflict != null || event?.repeat!=null) pending=draft else onSave(draft)
        }.onFailure { issue = it.message ?: "Check the event details." }
    }
    BackHandler(enabled = !busy && sheet==null && pending==null, onBack = onCancel)
    when(sheet){
        "starts","ends" -> CalendarDateTimePanel(day,start,end,allDay,sheet=="ends",prefs.clock24,prefs.startOnSunday,
            scheduled,event?.id,onClose={sheet=null},onDone={ newDate,a,b,all ->
                dateText=newDate.toString()
                start=a;end=b;allDay=all
                if(all) zone=null
                issue=null;sheet=null
            })
        "zone" -> CalendarTimeZonePanel(zone,onClose={sheet=null},onDone={ chosen -> zone=chosen;issue=null;sheet=null })
        "repeat" -> CalendarRepeatPanel(day,repeatRule,onClose={sheet=null},onDone={ chosen ->
            repeatText=encodeEditorRepeat(chosen);issue=null;sheet=null
        })
    }
    EventScreenFrame(paper, "event-form") { compact ->
        Row(Modifier.fillMaxWidth().heightIn(min = 47.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                PaperAction("Cancel", color = paper.muted, fill = Color.Transparent,
                    click = onCancel, enabled = !busy)
            }
            PaperText(if (event == null) "New Event" else "Edit Event", paper, strong = true,
                modifier = Modifier.semantics { heading() }, size = 17,scaled=false)
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically) {
                PaperAction("Save", Modifier.testTag("event-save-top"), paper.blue, paper.blueTint,
                    ::save, enabled = !busy)
                EventSettings(paper, onSettings)
            }
        }
        HorizontalDivider(thickness = 0.75.dp, color = paper.border)
        Column(Modifier.weight(1f).fillMaxWidth().background(paper.well)
            .verticalScroll(rememberScrollState()).padding(start = eventInset, end = eventInset, top = if (compact) 8.dp else 14.5.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.5.dp)) {
            PaperCard(paper, Modifier.heightIn(min = if (compact) 0.dp else 82.dp)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    FormInput(title, { if (it.length <= 160) { title = it; issue = null } },
                        "Title", "event-title", paper, enabled = !busy, title = true)
                    HorizontalDivider(thickness = 0.75.dp, color = paper.border)
                    Row(Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val shown = if (calendars.isEmpty()) EventCategory.entries.map { Triple(null, it.label, it) }
                            else calendars.map { Triple(it.id, it.name, it.category) }
                        shown.forEach { (id, name, type) ->
                            val selected = if (id == null) type == category else chosenCalendar?.id == id
                            val tones=calendarAlternativeTones(type)
                            CalendarPill(name, if (selected) tones?.label?:paper.blue else paper.ink,
                                if (selected) tones?.pill?:paper.blueTint else paper.chip,
                                if (selected) eventStripe(type) else null,
                                onSelect = { calendarId = id; category = type; issue = null }, enabled = !busy)
                        }
                    }
                }
            }
            PaperCard(paper, Modifier.heightIn(min = if (compact) 0.dp else if (allDay) 126.dp else 185.dp)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 3.dp)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 39.dp), verticalAlignment = Alignment.CenterVertically) {
                        PaperText("All-day", paper, strong = true, modifier = Modifier.weight(1f))
                        EventAllDaySwitch(allDay, paper, !busy) { allDay = it; if(it)zone=null; issue = null }
                    }
                    HorizontalDivider(thickness = 0.75.dp, color = paper.border)
                    TimeFormRow("Starts", day, if (allDay) null else start, "event-start", paper,
                        enabled = !busy, dateTag = "event-date",
                        chooseDate = { sheet = "starts" }, chooseTime = { sheet = "starts" })
                    if (!allDay) {
                        HorizontalDivider(thickness = 0.75.dp, color = paper.border)
                        TimeFormRow("Ends", day, end, "event-end", paper, enabled = !busy,
                            dateTag = "event-end-date", chooseDate = { sheet = "ends" }, chooseTime = { sheet = "ends" })
                        if (end > start) PaperText(eventDuration(end - start), paper, muted = true,
                            modifier = Modifier.align(Alignment.End).padding(bottom = 5.dp), size = 10)
                    }
                    HorizontalDivider(thickness = 0.75.dp, color = paper.border)
                    Row(Modifier.fillMaxWidth().heightIn(min=34.dp).testTag("event-time-zone")
                        .clickable(enabled=!busy && !allDay,role=Role.Button){sheet="zone"}.padding(vertical=7.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        PaperText(if(allDay) "All-day events use calendar dates" else
                            "${zoneFor(seed.copy(day=day,start=start,zoneId=zone))} • " +
                                (if(zone==null) "Device local time" else zone.orEmpty().replace('_',' ')),
                            paper,modifier=Modifier.weight(1f),size=12)
                        if(!allDay) EventIcon(EventMark.FORWARD,paper.muted)
                    }
                }
            }
            PaperSection(paper, EventMark.PIN, 55.dp) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        FormInput(location, { if (it.length <= 500) { location = it; issue = null } },
                            "Location (optional)", "event-location", paper, enabled = !busy)
                    }
                    if (location.isNotBlank()) Text("×", Modifier.clip(CircleShape).background(paper.chip)
                        .clickable(enabled = !busy, role = Role.Button) { location = ""; issue = null }
                        .semantics { contentDescription = "Clear location" }.padding(horizontal = 5.dp),
                        fontSize = 12.sp, lineHeight = 15.sp, color = paper.muted)
                }
                if (url.isNotBlank() && !options) PaperText(url, paper, muted = true, size = 11)
                if(prefs.links.locationSuggestions && location.isNotBlank()) {
                    val venues=(prefs.links.recentVenues+scheduled.map{it.location}).asSequence()
                        .filter{it.isNotBlank()&&!it.equals(location,true)&&it.contains(location,true)}
                        .distinct().take(3).toList()
                    if(venues.isNotEmpty()) Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        venues.forEach{ venue ->
                            PaperText(venue,paper,muted=true,size=11,
                                modifier=Modifier.clickable(enabled=!busy,role=Role.Button){location=venue;issue=null}.padding(vertical=5.dp))
                        }
                    }
                }
            }
            PaperSection(paper, EventMark.REPEAT, if (compact) 0.dp else 55.dp) {
                Row(Modifier.fillMaxWidth().heightIn(min=37.dp).clickable(enabled=!busy,role=Role.Button){sheet="repeat"}
                    .testTag("event-repeat-rules"),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        PaperText("Repeat", paper, strong = true, size = 13)
                        PaperText(eventRepeatLabel(repeatRule,day), paper, muted = true)
                        if (repeatRule != null && prefs.notice.conflictWarning) {
                            PaperText(if (canPreviewRepeats)
                                "Conflict preview: first occurrence and up to 90 days from today or the series start, whichever is later. Not a whole-series check."
                            else "Conflict preview: first occurrence only for large schedules.", paper, muted = true, size = 11)
                        }
                    }
                    EventIcon(EventMark.FORWARD,paper.muted)
                }
            }
            PaperSection(paper, EventMark.BELL, if (compact) 0.dp else 83.dp) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .clickable(enabled = !busy, role = Role.Button, onClick = onAlerts)
                    .testTag("event-alert-settings"), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        PaperText("Alerts", paper, strong = true, size = 13)
                        PaperText(noticeSummary(prefs.notice, seed.copy(start = if (allDay) null else start,
                            category = category, calendarId = calendarId),prefs.clock24), paper, muted = true)
                        PaperText("Alert settings", paper, strong = true, size = 11)
                    }
                    EventIcon(EventMark.FORWARD, paper.muted)
                }
            }
            PaperSection(paper, EventMark.NOTES, if (compact) 0.dp else 90.dp) {
                FormInput(notes, { if (it.length <= 4000) { notes = it; issue = null } },
                    "Notes (optional)", "event-notes", paper, enabled = !busy, lines = 3)
            }
            PaperCard(paper, Modifier.heightIn(min = 38.dp)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 3.dp)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp).testTag("event-more-options")
                        .clickable(enabled = !busy, role = Role.Button) { options = !options },
                        verticalAlignment = Alignment.CenterVertically) {
                        PaperText(if (options) "Fewer options" else "More options (Templates, URL)…",
                            paper, strong = true, modifier = Modifier.weight(1f))
                        EventIcon(EventMark.CHEVRON, paper.muted)
                    }
                    if (options) {
                        HorizontalDivider(thickness = 0.75.dp, color = paper.border)
                        FormInput(url, { if (it.length <= 2048) { url = it; issue = null } }, "URL (optional)",
                            "event-url", paper, enabled = !busy, keyboard = KeyboardType.Uri)
                        PaperAction("Templates", color = paper.blue, fill = paper.blueTint,
                            click = { onTemplates(day,zone,repeatRule) }, enabled = !busy)
                        Spacer(Modifier.height(5.dp))
                    }
                }
            }
        }
        issue?.let {
            Text(it, Modifier.fillMaxWidth().background(paper.well).padding(horizontal = eventInset, vertical = 4.dp),
                color = paper.red, fontSize = 11.sp, lineHeight = 15.sp)
        }
        EventFooter(if (busy) "Saving…" else "Save Event", paper, !busy, "event-save", click = ::save)
    }
    pending?.let { draft ->
        val preview = conflict
        if(preview != null) {
            fun finishResolution(next:Entry) {
                conflict=null
                if(event?.repeat!=null)pending=next else {pending=null;onSave(next)}
            }
            CalendarConflictScreen(preview,scheduled,onClose={pending=null;conflict=null},onSettings=onSettings,
                onMove={ at ->
                    val duration=(draft.end?:0)-(draft.start?:0)
                    runCatching { draft.copy(start=at,end=at+duration).validate() }.onSuccess{ moved ->
                        if(calendarConflictPreview(moved,scheduled)==null)finishResolution(moved)
                        else {pending=null;conflict=null;issue="That time now overlaps. Choose another time."}
                    }.onFailure{pending=null;conflict=null;issue=it.message?:"Choose another time."}
                },
                onFind={pending=null;conflict=null;sheet="starts"},
                onKeep={finishResolution(draft)})
        } else {
            TactileModal(onDismissRequest = { pending = null },
                modifier = Modifier.testTag("calendar-save-series-sheet"), maxWidth = 320.dp) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val shape = RoundedCornerShape(9.dp)
                    Box(Modifier.size(35.dp).clip(shape).background(TactileTint)
                        .border(0.65.dp, TactileBorder, shape), contentAlignment = Alignment.Center) {
                        EventIcon(EventMark.REPEAT, TactilePrimary)
                    }
                    Box(Modifier.weight(1f)) { TactileHeader("Save changes to the series?") }
                }
                Text("The change applies to every occurrence of this event.",
                    Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    color = TactileInk, fontSize = 13.sp, lineHeight = 19.sp)
                TactileFooter(
                    dismiss = { TactileAction("Keep editing", { pending = null }) },
                    confirm = { TactileAction("Save series", { pending = null; onSave(draft) }, primary = true) },
                )
            }
        }
    }
}

@Composable
private fun EventAllDaySwitch(checked: Boolean, paper: EventPaper, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Box(Modifier.width(48.dp).heightIn(min = 39.dp)
        .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
        .testTag("event-all-day").semantics { contentDescription = "All-day" },
        contentAlignment = Alignment.CenterEnd) {
        Box(Modifier.size(42.dp, 24.dp).background(if (checked) paper.blue else paper.border, CircleShape)
            .padding(2.dp), contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart) {
            Spacer(Modifier.size(20.dp).shadow(1.dp, CircleShape).background(Color.White, CircleShape))
        }
    }
}

@Composable
private fun EventTimeChip(
    label: String, paper: EventPaper, modifier: Modifier, enabled: Boolean,
    choose: (() -> Unit)?,
) {
    val shape = RoundedCornerShape(7.dp)
    Box(modifier.heightIn(min = 27.dp).clip(shape).background(paper.chip)
        .then(if (choose != null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = choose)
            else Modifier)
        .padding(horizontal = 5.dp, vertical = 3.dp), contentAlignment = Alignment.Center) {
        PaperText(label, paper, size = 11)
    }
}

@Composable
private fun TimeFormRow(label: String, day: LocalDate, time: Int?, tag: String, paper: EventPaper,
    enabled: Boolean, dateTag: String, chooseDate: () -> Unit, chooseTime: () -> Unit) {
    val fontScale = LocalDensity.current.fontScale * calendarEventScale()
    val format24 = LocalCalendarWorkspace.current.clock24
    val timeLabel = time?.let {
        if (format24) eventHours(it) else LocalTime.of(it / 60, it % 60).format(compactWhen)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = fontScale > 1.28f || calendarEventScale()>1f
        val narrow = maxWidth < 315.dp
        val dateLabel = day.format(if (narrow || stacked) narrowEventDate else compactEventDate)
        val dateWidth = (maxWidth * 0.435f).coerceIn(98.dp, 164.dp)
        val timeWidth = (maxWidth * 0.228f).coerceIn(60.dp, 86.dp)
        if (stacked) {
            Column(Modifier.fillMaxWidth().padding(vertical = 5.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                PaperText(label, paper, strong = true)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EventTimeChip(dateLabel, paper, Modifier.weight(1.5f)
                        .testTag(dateTag), enabled, chooseDate)
                    if (timeLabel != null) EventTimeChip(timeLabel, paper, Modifier.weight(1f).testTag(tag),
                        enabled, chooseTime)
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().heightIn(min = 45.dp).padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                PaperText(label, paper, strong = true, modifier = Modifier.weight(1f))
                EventTimeChip(dateLabel, paper, Modifier.width(dateWidth)
                    .testTag(dateTag), enabled, chooseDate)
                if (timeLabel != null) EventTimeChip(timeLabel, paper, Modifier.width(timeWidth).testTag(tag),
                    enabled, chooseTime)
            }
        }
    }
}
