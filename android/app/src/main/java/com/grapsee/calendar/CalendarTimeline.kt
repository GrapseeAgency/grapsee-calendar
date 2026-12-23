package com.grapsee.calendar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

private data class TimelineColors(val paper: Color, val header: Color, val line: Color,
    val ink: Color, val secondary: Color, val blue: Color, val now: Color)

private data class CardColors(val fill: Color, val border: Color, val stripe: Color, val label: Color,
    val pill: Color)

private val dayDescription = DateTimeFormatter.ofPattern("EEEE, MMMM d, uuuu")
private val warmTimeline = TimelineColors(Color(0xfffaf9f4), Color(0xfff8f5ef), Color(0xffdfdbd3),
    Color(0xff151614), Color(0xff565550), Color(0xff3162cf), Color(0xffc23c46))
private val nightTimeline = TimelineColors(Color(0xff17191d), Color(0xff202227), Color(0xff3c3e45),
    Color(0xfff2f1ec), Color(0xffc5c4bd), Color(0xff416de0), Color(0xffff828d))

@Composable private fun tint(category: EventCategory, dark: Boolean): CardColors {
    calendarAlternativeTones(category)?.let { return CardColors(it.fill,it.border,it.accent,it.label,it.pill) }
    return if (dark) {
    when (category) {
        EventCategory.WORK -> CardColors(Color(0xff222e46), Color(0xff4e628a), Color(0xff8eb2ff), Color(0xffd3e0ff), Color(0xff2f4164))
        EventCategory.PERSONAL -> CardColors(Color(0xff203931), Color(0xff426c5c), Color(0xff8dd6b1), Color(0xffb5eed1), Color(0xff305144))
        EventCategory.FOCUS -> CardColors(Color(0xff342743), Color(0xff65507e), Color(0xffc9a3ff), Color(0xffe7d2ff), Color(0xff4d3963))
        EventCategory.GENERAL -> CardColors(Color(0xff2c3036), Color(0xff565b62), Color(0xffb5bac2), Color(0xffe4e6ea), Color(0xff41464e))
    }
} else {
    when (category) {
        EventCategory.WORK -> CardColors(Color(0xffeef5ff), Color(0xffc4d1ec), Color(0xff3564ce), Color(0xff25488e), Color(0xffdce8fc))
        EventCategory.PERSONAL -> CardColors(Color(0xfff0fbf3), Color(0xffc4ded0), Color(0xff299b6b), Color(0xff216d4e), Color(0xffdcf3e7))
        EventCategory.FOCUS -> CardColors(Color(0xfffaf4fe), Color(0xffdfcbed), Color(0xff8544ca), Color(0xff63358e), Color(0xffeee1fb))
        EventCategory.GENERAL -> CardColors(Color(0xfff1f1ef), Color(0xffd7d7d2), Color(0xff777971), Color(0xff464840), Color(0xffe8e8e4))
    }
}
}

private fun timeText(minute: Int,clock24:Boolean): String = if(clock24)
    "%02d:%02d".format(Locale.ROOT,minute/60,minute%60) else calendarTime(minute,false)
private fun timeRange(event: Entry,clock24:Boolean) = timeText(requireNotNull(event.start),clock24) + "–" + timeText(requireNotNull(event.end),clock24)
private fun eventNotes(event: Entry) = event.notes.lineSequence().firstOrNull().orEmpty()
private fun elapsed(minute: Int): String = when {
    minute < 60 -> "${minute}m"
    minute % 60 == 0 -> "${minute / 60}h"
    else -> "${minute / 60}h ${minute % 60}m"
}

private fun zoneLabel(): String {
    val minutes = ZoneId.systemDefault().rules.getOffset(Instant.now()).totalSeconds / 60
    val magnitude = abs(minutes)
    return "GMT" + if (minutes == 0) "" else
        (if (minutes < 0) "−" else "+") + (magnitude / 60).toString() +
            (if (magnitude % 60 == 0) "" else ":%02d".format(Locale.ROOT, magnitude % 60))
}

private fun LocalDate.supportedTimelineDate() = year in 1900..2100
private data class Placement(val event: Entry, val lane: Int, val lanes: Int)
private fun placements(events: List<Entry>): List<Placement> {
    val sorted = events.filter { it.start != null }.sortedWith(Entry.order)
    val output = mutableListOf<Placement>()
    val cluster = mutableListOf<Pair<Entry, Int>>()
    val laneEnd = mutableListOf<Int>()
    var clusterEnd = -1
    fun flush() {
        cluster.forEach { (event, lane) -> output += Placement(event, lane, laneEnd.size) }
        cluster.clear()
        laneEnd.clear()
        clusterEnd = -1
    }
    for (event in sorted) {
        val start = requireNotNull(event.start)
        val end = maxOf(requireNotNull(event.end), start + 24)
        if (start >= clusterEnd) flush()
        val vacant = laneEnd.indexOfFirst { it <= start }
        val lane = if (vacant >= 0) vacant else laneEnd.size
        if (vacant >= 0) laneEnd[lane] = end else laneEnd += end
        cluster += event to lane
        clusterEnd = maxOf(clusterEnd, end)
    }
    flush()
    return output
}

@Composable
internal fun CalendarTimeline(
    dates: List<LocalDate>,
    selected: LocalDate,
    today: LocalDate,
    currentMinute: Int,
    events: List<Entry>,
    modeTag: String,
    ready: Boolean,
    enabled: Boolean,
    onSelectDate: (LocalDate) -> Unit,
    onPage: (Int) -> Unit,
    onOpen: (Entry) -> Unit,
    onNewAt: (LocalDate, Int?) -> Unit,
    resetMarker: Int,
    modifier: Modifier = Modifier,
) {
    val dark = calendarDarkTheme()
    val clock24=LocalCalendarWorkspace.current.clock24
    val eventScale=calendarEventScale()
    val includesLocked=events.any { it.zoneId!=null }
    val colors = if (dark) nightTimeline else warmTimeline
    val locale = Locale.getDefault()
    val singleDay = dates.size == 1
    val week = dates.size == 7
    val eventDays = remember(events) { events.groupBy { it.day } }
    val currentPage by rememberUpdatedState(onPage)
    val scroll = rememberScrollState()
    BoxWithConstraints(
        modifier.fillMaxSize().testTag("calendar-timeline-$modeTag").background(colors.paper)
            .pointerInput(dates) {
                var travel = 0f
                detectHorizontalDragGestures(
                    onDragStart = { travel = 0f },
                    onHorizontalDrag = { _, dx -> travel += dx },
                    onDragEnd = {
                        if (abs(travel) > 52.dp.toPx()) currentPage(if (travel > 0) -1 else 1)
                    },
                )
            },
    ) {
        val ruler = if (!clock24) (if(maxWidth<355.dp)61.dp else 66.dp) else if (maxWidth < 355.dp) 49.dp else 55.dp
        val laneWidth = (maxWidth - ruler) / dates.size
        val scale = (maxWidth.value / 390f).coerceIn(0.9f, 1.12f)
        val fontScale = LocalDensity.current.fontScale
        val hour = (47.6f * scale * (if (fontScale > 1.25f) 1.13f else 1f) * eventScale.coerceAtLeast(1f)).dp
        val density = LocalDensity.current
        // Reference: the bare Day ruler opens lower than the multi-date ruler.
        val startInset = ((if (singleDay) 21f else 13f) * scale).dp
        val contentHeight = startInset + hour * 24 + 52.dp
        LaunchedEffect(dates, resetMarker) {
            scroll.scrollTo(with(density) { (hour * 8).roundToPx() })
        }
        Column(Modifier.fillMaxSize()) {
            if (includesLocked) Text("Locked events use their own time zone; the ruler uses device time.",
                Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=4.dp)
                    .testTag("timeline-locked-zone-basis"),color=colors.secondary,fontSize=10.5.sp,lineHeight=14.sp)
            if (!singleDay) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).background(colors.header)) {
                    Box(Modifier.width(ruler).heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                        Text(zoneLabel(), color = colors.secondary, fontSize = 10.5.sp, lineHeight = 14.sp, maxLines = 2)
                    }
                    dates.forEach { date ->
                        TimelineDayHeader(date, selected, today, colors, locale, week,
                            Modifier.weight(1f), onSelectDate)
                    }
                }
                HorizontalDivider(thickness = 0.75.dp, color = colors.line)
            }
            Row(
                Modifier.fillMaxWidth().background(if (singleDay) colors.header else colors.paper)
                    .heightIn(min = if (singleDay) 66.dp else 25.dp, max = if (singleDay) 130.dp else 104.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(ruler), contentAlignment = Alignment.Center) {
                    Text("All-Day", fontSize = 10.5.sp, lineHeight = 14.sp, color = colors.secondary)
                }
                dates.forEach { date ->
                    val allDay = eventDays[date].orEmpty().filter { it.start == null }
                    Box(Modifier.weight(1f).heightIn(min = if (singleDay) 66.dp else 25.dp)) {
                        if (!singleDay) TimelineSeparator(colors.line, Modifier.matchParentSize())
                        if (ready && allDay.isEmpty()) {
                            Box(
                                Modifier.matchParentSize().clickable(
                                    enabled = enabled && date.supportedTimelineDate(), role = Role.Button,
                                    onClick = { onNewAt(date, null) },
                                ).semantics { contentDescription = "Add all-day event, ${date.format(dayDescription)}" },
                            )
                        }
                        if (allDay.isNotEmpty()) {
                            Column(
                                Modifier.fillMaxWidth().heightIn(max = if (singleDay) 130.dp else 104.dp)
                                    .verticalScroll(rememberScrollState())
                                    .padding(start = if (singleDay) 2.dp else 4.dp,
                                        end = if (singleDay) 14.dp else 4.dp,
                                        top = if (singleDay) 10.dp else 4.dp,
                                        bottom = if (singleDay) 10.dp else 4.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                allDay.forEach { event ->
                                    AllDayTile(event, singleDay, dark, colors, enabled, onOpen)
                                }
                            }
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 0.75.dp, color = colors.line)
            if (!ready) {
                Text("Opening your calendar…", Modifier.padding(14.dp), color = colors.secondary, fontSize = 12.sp)
            }
            Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)) {
                Box(Modifier.fillMaxWidth().height(contentHeight)) {
                    Canvas(Modifier.matchParentSize()) {
                        val rulerPx = ruler.toPx()
                        val lineWidth = 0.75.dp.toPx()
                        if (!singleDay) for (column in 0 until dates.size) {
                            val x = rulerPx + laneWidth.toPx() * column
                            drawLine(colors.line, Offset(x, 0f), Offset(x, size.height), lineWidth)
                        }
                        for (index in 0..24) {
                            val y = (startInset + hour * index).toPx()
                            drawLine(colors.line,
                                Offset(if (singleDay) rulerPx - 5.dp.toPx() else rulerPx, y),
                                Offset(size.width, y), lineWidth)
                        }
                    }
                    for (index in 0 until 24) {
                        Text(
                            timeText(index * 60,clock24), Modifier.offset(x = 14.dp, y = startInset + hour * index - 7.dp)
                                .clearAndSetSemantics {},
                            fontSize = 10.5.sp, lineHeight = 14.sp, color = colors.secondary,
                        )
                    }
                    dates.forEachIndexed { column, date ->
                        val left = ruler + laneWidth * column
                        val onThisDay = eventDays[date].orEmpty()
                        val dayPlacements = remember(onThisDay) { placements(onThisDay) }
                        val openGap by rememberUpdatedState(onNewAt)
                        if (ready && enabled && date.supportedTimelineDate()) {
                            Box(Modifier.offset(x = left, y = startInset)
                                .width(laneWidth).height(hour * 24)
                                .testTag("timeline-gap-$date")
                                .pointerInput(date, hour) {
                                    detectTapGestures { point ->
                                        val minute = ((point.y * 60f / hour.toPx()).toInt() / 15 * 15)
                                            .coerceIn(0, 23 * 60 + 45)
                                        openGap(date, minute)
                                    }
                                },
                            )
                        }
                        dayPlacements.forEach { placement ->
                            val event = placement.event
                            val start = requireNotNull(event.start)
                            val end = requireNotNull(event.end)
                            val cell = laneWidth / placement.lanes
                            val outsideStart = if (singleDay) 2.dp else 1.5.dp
                            val outsideEnd = if (singleDay && placement.lanes == 1) 14.dp else 2.dp
                            val cardHeight = (hour * ((end - start) / 60f)).coerceAtLeast(18.dp)
                            TimedTile(
                                event, singleDay && placement.lanes == 1, week, dark, colors, enabled, onOpen,
                                Modifier.offset(
                                    x = left + cell * placement.lane + outsideStart,
                                    y = startInset + hour * (start / 60f) + 0.5.dp,
                                ).width((cell - outsideStart - outsideEnd).coerceAtLeast(3.dp)).height(cardHeight - 1.dp),
                            )
                        }
                        if (singleDay && ready && enabled && date.supportedTimelineDate()) {
                            val timed = dayPlacements.map { it.event }.sortedWith(Entry.order)
                            timed.filter { requireNotNull(it.end) in 721..1019 }
                                .map { requireNotNull(it.end) }.distinct().filter { end ->
                                    timed.none { it.start!! < end + 30 && it.end!! > end }
                                }.take(2).forEach { end ->
                                    val shape = RoundedCornerShape(8.dp)
                                    Box(
                                        Modifier.offset(x = left + 2.dp, y = startInset + hour * (end / 60f) + 4.dp)
                                            .width(laneWidth - 16.dp).height(20.dp).clip(shape)
                                            .drawBehind {
                                                drawRoundRect(
                                                    color = colors.line,
                                                    cornerRadius = CornerRadius(8.dp.toPx()),
                                                    style = Stroke(0.75.dp.toPx(), pathEffect = PathEffect.dashPathEffect(
                                                        floatArrayOf(3.dp.toPx(), 2.5.dp.toPx())
                                                    )),
                                                )
                                            }
                                            .clickable(role = Role.Button) { onNewAt(date, end) }
                                            .testTag("timeline-gap-slot-$date-$end")
                                            .padding(horizontal = 7.dp),
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        Text("+  Tap to add event", color = colors.secondary,
                                            fontSize = 10.sp, lineHeight = 13.sp)
                                    }
                                }
                        }
                    }
                    if (today in dates && currentMinute in 0..1439) {
                        val y = startInset + hour * (currentMinute / 60f)
                        Canvas(Modifier.offset(x = ruler - 5.dp, y = y - 3.dp).fillMaxWidth().height(6.dp)) {
                            drawLine(colors.now, Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx())
                            drawCircle(colors.now, radius = 2.7.dp.toPx(), center = Offset(2.7.dp.toPx(), center.y))
                        }
                        Text(
                            timeText(currentMinute,clock24),
                            Modifier.offset(x = 14.dp, y = y - 8.dp).background(colors.paper)
                                .testTag("timeline-now").semantics { contentDescription = "Now, ${timeText(currentMinute,clock24)}" },
                            color = colors.now, fontSize = 10.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineSeparator(color: Color, modifier: Modifier) {
    Canvas(modifier) { drawLine(color, Offset(0f, 0f), Offset(0f, size.height), 0.75.dp.toPx()) }
}

@Composable
private fun TimelineDayHeader(
    date: LocalDate, selected: LocalDate, today: LocalDate, colors: TimelineColors, locale: Locale,
    week: Boolean, modifier: Modifier, onSelectDate: (LocalDate) -> Unit,
) {
    val isToday = date == today
    Box(
        modifier.heightIn(min = 48.dp)
            .clickable(enabled = date.supportedTimelineDate(), role = Role.Button) { onSelectDate(date) }
            .semantics { contentDescription = date.format(dayDescription) + if (isToday) ", Today" else "" },
        contentAlignment = Alignment.Center,
    ) {
        TimelineSeparator(colors.line, Modifier.matchParentSize())
        Column(
            Modifier.padding(vertical = 5.dp).clearAndSetSemantics {},
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isToday) {
                    Box(Modifier.size(21.dp).background(colors.blue, CircleShape), contentAlignment = Alignment.Center) {
                        Text(date.dayOfMonth.toString(), fontSize = 11.5.sp, lineHeight = 15.sp,
                            fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                    if (!week) {
                        Spacer(Modifier.width(4.dp))
                        Text(date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale), fontSize = 11.5.sp,
                            lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.blue)
                    }
                } else {
                    Text(date.dayOfMonth.toString(), color = if (date == selected) colors.blue else colors.ink,
                        fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 21.sp)
                }
            }
            Text(
                if (isToday && !week) "Today" else date.dayOfWeek.getDisplayName(if (week) TextStyle.NARROW else TextStyle.SHORT, locale),
                color = colors.secondary, fontSize = 10.5.sp, lineHeight = 15.sp, maxLines = 1,
            )
        }
    }
}

@Composable
private fun AllDayTile(event: Entry, singleDay: Boolean, dark: Boolean, colors: TimelineColors,
    enabled: Boolean, onOpen: (Entry) -> Unit) {
    val palette = tint(event.category, dark)
    val shape = RoundedCornerShape(if (singleDay) 9.dp else 5.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = if (singleDay) 45.dp else 18.dp)
            .clip(shape).background(palette.fill).border(0.75.dp, palette.border, shape)
            .clickable(enabled = enabled, role = Role.Button) { onOpen(event) }
            .testTag("timeline-all-day-${event.id}")
            .semantics { contentDescription = "${event.title}, All day, ${event.category.label}" }
            .padding(horizontal = if (singleDay) 7.dp else 4.dp, vertical = if (singleDay) 5.dp else 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (singleDay) {
            Spacer(Modifier.size(5.dp).background(palette.stripe, CircleShape))
            Spacer(Modifier.width(5.dp))
        }
        Column(Modifier.clearAndSetSemantics {}) {
            Text(if (singleDay) "${event.title} • All Day" else event.title, color = colors.ink,
                fontSize = if (singleDay) calendarEventSp(12) else calendarEventSp(9), lineHeight = if (singleDay) calendarEventSp(16) else calendarEventSp(13),
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (singleDay) Text(event.category.label, color = colors.secondary, fontSize = calendarEventSp(10.5), lineHeight = calendarEventSp(14))
        }
    }
}

@Composable
private fun TimedTile(
    event: Entry, singleDay: Boolean, week: Boolean, dark: Boolean, colors: TimelineColors,
    enabled: Boolean, onOpen: (Entry) -> Unit, modifier: Modifier,
) {
    val palette = tint(event.category, dark)
    val clock24=LocalCalendarWorkspace.current.clock24
    val shape = RoundedCornerShape(if (week) 6.dp else 9.dp)
    val details = listOf(timeRange(event,clock24),event.zoneId?.let { "Locked: "+it.replace('_',' ') }.orEmpty(),eventNotes(event)).filter { it.isNotBlank() }.joinToString(" • ")
    val duration = requireNotNull(event.end) - requireNotNull(event.start)
    Row(
        modifier.clip(shape).background(palette.fill).border(0.75.dp, palette.border, shape)
            .clickable(enabled = enabled, role = Role.Button) { onOpen(event) }
            .testTag("timeline-event-${event.id}")
            .semantics { contentDescription = "${event.title}, $details, ${event.category.label}" }
            .padding(start = if (singleDay) 7.dp else if (week) 2.dp else 4.dp,
                end = if (singleDay) 7.dp else 3.dp, top = if (week) 3.dp else 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Spacer(Modifier.fillMaxHeight().width(if (week) 2.dp else 3.dp).background(palette.stripe, CircleShape))
        Spacer(Modifier.width(if (singleDay) 7.dp else if (week) 2.dp else 4.dp))
        Column(Modifier.weight(1f).clearAndSetSemantics {}) {
            if (singleDay) {
                Text(event.title, fontSize = calendarEventSp(12), lineHeight = calendarEventSp(16), fontWeight = FontWeight.SemiBold,
                    maxLines = if(calendarEventScale()>1f && duration>=60)2 else 1, overflow = TextOverflow.Ellipsis, color = colors.ink)
                Text(details, fontSize = calendarEventSp(10.5), lineHeight = calendarEventSp(14), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, color = colors.secondary)
            } else {
                Text(if (week) timeText(requireNotNull(event.start),clock24) else timeRange(event,clock24),
                    fontSize = if (week) calendarEventSp(8.5) else calendarEventSp(9.5), lineHeight = if (week) calendarEventSp(11) else calendarEventSp(12),
                    color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(event.title, fontSize = if (week) calendarEventSp(9) else calendarEventSp(10),
                    lineHeight = if (week) calendarEventSp(11) else calendarEventSp(12), fontWeight = FontWeight.SemiBold,
                    maxLines = if (duration >= 70) 3 else 2, overflow = TextOverflow.Ellipsis, color = colors.ink)
                if (!week && duration >= 40) Text(
                    if (duration % 60 == 0) event.category.label else elapsed(duration),
                    fontSize = calendarEventSp(9.5), lineHeight = calendarEventSp(12), color = colors.secondary, maxLines = 1,
                )
            }
        }
        if (singleDay && duration >= 30) {
            Spacer(Modifier.width(4.dp))
            Text(event.category.label, Modifier.background(palette.pill, CircleShape)
                .padding(horizontal = 6.dp, vertical = 1.dp).clearAndSetSemantics {},
                color = palette.label, fontSize = calendarEventSp(10), lineHeight = calendarEventSp(13), maxLines = 1)
        }
    }
}
