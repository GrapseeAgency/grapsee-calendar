package com.grapsee.calendar

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private data class ConflictSpan(val start: Instant, val end: Instant) {
    fun overlaps(other: ConflictSpan) = start < other.end && other.start < end
    val duration: Duration get() = Duration.between(start, end)
}

private fun absoluteConflictSpan(event: Entry, deviceZone: ZoneId, strict: Boolean = false): ConflictSpan? {
    val start = event.start
    val end = event.end
    if (start == null && end == null) {
        return ConflictSpan(event.day.atStartOfDay(deviceZone).toInstant(),
            event.day.plusDays(1).atStartOfDay(deviceZone).toInstant())
    }
    if (start == null || end == null) return null
    if (event.zoneId != null) {
        val pair = runCatching { lockedEventInterval(event) }.getOrNull() ?: return null
        return ConflictSpan(pair.first, pair.second)
    }
    val from = if (strict) lockedWallInstant(event.day, start, deviceZone)
        else wallTime(event.day, start).atZone(deviceZone).toInstant()
    val to = if (strict) lockedWallInstant(event.day, end, deviceZone)
        else wallTime(event.day, end).atZone(deviceZone).toInstant()
    return if (from != null && to != null && to > from) ConflictSpan(from, to) else null
}

private fun calendarOccurrencesNearDraft(draft: Entry, events: List<Entry>, deviceZone: ZoneId): List<Pair<Entry, ConflictSpan>> {
    // The same instant can fall on different civil dates in two IANA zones.
    // The margin also covers a repeated event whose preserved elapsed duration
    // extends beyond its original wall-time end on a clock-change day.
    val others = events.filterNot { it.id == draft.id }
    val first = maxOf(CALENDAR_FIRST_DAY, draft.day.minusDays(3))
    val last = minOf(CALENDAR_LAST_DAY, draft.day.plusDays(3))
    val anchors = others.filter { it.occurrenceDay == null }
    val projections = others.filter { it.occurrenceDay != null && it.day in first..last }
    return (occurrencesBetween(anchors, first, last) + projections)
        .distinctBy { it.occurrenceKey }.mapNotNull { item ->
            absoluteConflictSpan(item, deviceZone)?.let { item to it }
        }.sortedWith(compareBy({ it.second.start }, { it.second.end }, { it.first.occurrenceKey }))
}

/** Conflicts for the displayed occurrence, based on actual saved local calendar records. */
internal fun calendarConflicts(draft: Entry, events: List<Entry>): List<Entry> {
    val deviceZone = ZoneId.systemDefault()
    val proposed = absoluteConflictSpan(draft, deviceZone) ?: return emptyList()
    return calendarOccurrencesNearDraft(draft, events, deviceZone)
        .filter { (_, occupied) -> proposed.overlaps(occupied) }.map { it.first }
}

/** A quarter-hour next opening and, if distinct, a same-date afternoon alternative. */
internal fun calendarRescheduleSlots(draft: Entry, events: List<Entry>): List<Int> {
    val start = draft.start ?: return emptyList()
    val end = draft.end ?: return emptyList()
    if (start !in 0..1438 || end !in (start + 1)..1439) return emptyList()
    val wallDuration = end - start
    val deviceZone = ZoneId.systemDefault()
    val original = absoluteConflictSpan(draft, deviceZone) ?: return emptyList()
    val draftZone = draft.zoneId?.let { runCatching { calendarZone(it) }.getOrNull() } ?: deviceZone
    val busy = calendarOccurrencesNearDraft(draft, events, deviceZone).map { it.second }
    val latest = 1439 - wallDuration
    fun available(minute: Int): Boolean {
        val candidate = draft.copy(start = minute, end = minute + wallDuration, occurrenceDay = null, seriesStartDay = null)
        val span = absoluteConflictSpan(candidate, deviceZone, strict = true) ?: return false
        return span.duration == original.duration && span.start > original.start &&
            span.start.atZone(draftZone).toLocalDate() == draft.day &&
            span.end.atZone(draftZone).toLocalDate() == draft.day &&
            busy.none(span::overlaps)
    }
    val from = (start / 15 + 1) * 15
    val first = (from..latest step 15).firstOrNull(::available) ?: return emptyList()
    val afternoon = (maxOf(from, 14 * 60)..latest step 15).firstOrNull { it != first && available(it) }
    return listOfNotNull(first, afternoon)
}

private data class ConflictColors(
    val page: Color, val well: Color, val card: Color, val border: Color, val ink: Color, val muted: Color,
    val amber: Color, val amberBorder: Color, val amberInk: Color, val rose: Color, val blue: Color,
    val blueCard: Color, val blueBorder: Color, val profile: Color,
)
private val conflictLight = ConflictColors(
    Color(0xfffaf9f4), Color(0xfff8f5ef), Color(0xfffdfcf8), Color(0xffdedad3), Color(0xff171815), Color(0xff57564f),
    Color(0xfffff2d1), Color(0xffdcb65f), Color(0xff734522), Color(0xfff8dfd5), Color(0xff2e60d5),
    Color(0xffedf2fe), Color(0xffbdc9e7), Color(0xffdcd4c7),
)
private val conflictDark = ConflictColors(
    Color(0xff17191d), Color(0xff1e2025), Color(0xff26292f), Color(0xff41454d), Color(0xfff2f1ec), Color(0xffc8c6be),
    Color(0xff3c3223), Color(0xff8b703b), Color(0xffffcf84), Color(0xff4b302b), Color(0xff315fd0),
    Color(0xff25334b), Color(0xff4b6089), Color(0xff454138),
)
private val conflictMargin = 13.5.dp
private val conflictCard = RoundedCornerShape(10.dp)
private val conflictDate = DateTimeFormatter.ofPattern("EEEE, MMM d, uuuu")
private val conflictDay = DateTimeFormatter.ofPattern("MMM d")
private val conflictClock24 = DateTimeFormatter.ofPattern("HH:mm")
private val conflictClock12 = DateTimeFormatter.ofPattern("h:mm a")

@Composable
private fun ConflictLabel(value: String, ink: Color, modifier: Modifier = Modifier, size: Int = 12,
    strong: Boolean = false, align: TextAlign? = null, lines: Int = Int.MAX_VALUE) {
    Text(value, modifier, color = ink, fontSize = size.sp, lineHeight = (size + 4).sp,
        fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal, letterSpacing = 0.sp,
        textAlign = align, maxLines = lines, overflow = if (lines == 1) TextOverflow.Ellipsis else TextOverflow.Clip)
}

private fun conflictTime(minute: Int, clock24: Boolean): String =
    LocalTime.of(minute / 60, minute % 60).format(if (clock24) conflictClock24 else conflictClock12)

private fun conflictElapsed(span: ConflictSpan): String {
    val mins = span.duration.toMinutes().coerceAtLeast(1)
    return listOfNotNull(if (mins >= 60) "${mins / 60}h" else null, if (mins % 60 > 0 || mins < 60) "${mins % 60}m" else null)
        .joinToString(" ")
}

private fun visibleConflictRange(span: ConflictSpan, day: LocalDate, zone: ZoneId, clock24: Boolean): String {
    val style = if (clock24) conflictClock24 else conflictClock12
    fun label(instant: Instant): String {
        val local = instant.atZone(zone)
        return (if (local.toLocalDate() != day) local.format(conflictDay) + " " else "") + local.format(style)
    }
    return label(span.start) + " – " + label(span.end)
}

@Composable
private fun ConflictGlyph(kind: String, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(17.dp)) {
        val u = size.minDimension / 24
        fun pt(x: Float, y: Float) = Offset(x * u, y * u)
        val hair = 1.75f * u
        fun line(x: Float,y: Float,x2: Float,y2: Float) =
            drawLine(color, pt(x,y), pt(x2,y2), hair, StrokeCap.Round)
        when (kind) {
            "back" -> { line(15f,4f,7f,12f); line(7f,12f,15f,20f) }
            "next" -> { line(9f,4f,17f,12f); line(17f,12f,9f,20f) }
            "settings" -> {
                drawCircle(color, 4.2f * u, pt(12f,7.5f))
                val shoulders = Path().apply {
                    moveTo(3.9f * u, 21f * u)
                    cubicTo(5f*u, 15f*u, 8.4f*u, 13f*u, 12f*u, 13f*u)
                    cubicTo(15.6f*u, 13f*u, 19f*u, 15f*u, 20.1f*u, 21f*u)
                    close()
                }
                drawPath(shoulders, color)
            }
            "warning" -> {
                val triangle = Path().apply {
                    moveTo(12f*u, 2.5f*u); lineTo(22f*u, 20f*u); lineTo(2f*u, 20f*u); close()
                }
                drawPath(triangle, color)
                drawLine(Color.White, pt(12f,8f), pt(12f,13f), hair, StrokeCap.Round)
                drawCircle(Color.White, 0.9f * u, pt(12f,16.2f))
            }
            else -> {
                val bolt = Path().apply {
                    moveTo(14f*u, 1f*u); lineTo(5f*u, 13f*u); lineTo(11f*u, 13f*u)
                    lineTo(9f*u, 23f*u); lineTo(20f*u, 9f*u); lineTo(13f*u, 9f*u); close()
                }
                drawPath(bolt, color)
            }
        }
    }
}

@Composable
private fun ConflictBlock(colors: ConflictColors, modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit) {
    Box(modifier.fillMaxWidth().shadow(1.dp, conflictCard).clip(conflictCard).background(colors.card)
        .border(0.75.dp, colors.border, conflictCard), content = content)
}

@Composable
internal fun CalendarConflictScreen(
    draft: Entry, events: List<Entry>, onClose: () -> Unit, onSettings: () -> Unit,
    onMove: (Int) -> Unit, onFind: () -> Unit, onKeep: () -> Unit,
) {
    val colors = if (calendarDarkTheme()) conflictDark else conflictLight
    val clock24 = LocalCalendarWorkspace.current.clock24
    val deviceZone = ZoneId.systemDefault()
    val zone = draft.zoneId?.let { runCatching { calendarZone(it) }.getOrNull() } ?: deviceZone
    val existing = remember(draft, events, deviceZone) { calendarConflicts(draft, events) }
    val slots = remember(draft, events, deviceZone) { calendarRescheduleSlots(draft, events) }
    val wallDuration = (draft.end ?: 0) - (draft.start ?: 0)
    val proposed = absoluteConflictSpan(draft, deviceZone)
    val closest = existing.firstOrNull()
    val closestSpan = closest?.let { absoluteConflictSpan(it, deviceZone) }
    val overlap = if (closestSpan != null && proposed != null) ConflictSpan(
        maxOf(closestSpan.start, proposed.start), minOf(closestSpan.end, proposed.end),
    ) else null
    val safe = WindowInsets.safeDrawing
    val safeTop = safe.asPaddingValues().calculateTopPadding()
    BackHandler(onBack = onClose)
    BoxWithConstraints(Modifier.fillMaxSize().background(colors.page).windowInsetsPadding(safe).testTag("calendar-conflict")) {
        val compact = maxHeight < 650.dp || maxWidth > maxHeight
        val stack = maxWidth < 356.dp || LocalDensity.current.fontScale > 1.27f
        Column(Modifier.fillMaxSize()) {
            if (!compact) Spacer(Modifier.height((41.5.dp - safeTop).coerceIn(0.dp, 24.dp)))
            Row(Modifier.fillMaxWidth().heightIn(min = 47.dp).padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(31.dp, 43.dp).clickable(role = Role.Button, onClick = onClose)
                    .semantics { contentDescription = "Back" }, contentAlignment = Alignment.Center) {
                    ConflictGlyph("back", colors.muted)
                }
                ConflictLabel("Schedule Conflict", colors.ink,
                    Modifier.weight(1f).semantics { heading() }, size = 17, strong = true)
                Box(Modifier.heightIn(min = 42.dp).clickable(role = Role.Button, onClick = onClose)
                    .testTag("conflict-close").padding(horizontal = 9.dp), contentAlignment = Alignment.Center) {
                    ConflictLabel("Close", colors.muted)
                }
                Box(Modifier.size(35.dp, 43.dp).clickable(role = Role.Button, onClick = onSettings)
                    .semantics { contentDescription = "Settings" }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size(24.dp).background(colors.profile, CircleShape), contentAlignment = Alignment.Center) {
                        ConflictGlyph("settings", colors.muted)
                    }
                }
            }
            HorizontalDivider(thickness = 0.75.dp, color = colors.border)
            Column(Modifier.weight(1f).fillMaxWidth().background(colors.well).verticalScroll(rememberScrollState())
                .padding(start = conflictMargin, end = conflictMargin, top = if (compact) 8.dp else 14.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 10.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = if (compact) 0.dp else 78.dp).clip(conflictCard)
                    .background(if (existing.isNotEmpty()) colors.amber else colors.card)
                    .border(0.9.dp, if (existing.isNotEmpty()) colors.amberBorder else colors.border, conflictCard)
                    .padding(horizontal = 12.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (existing.isNotEmpty()) ConflictGlyph("warning", colors.amberInk)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        ConflictLabel((if (existing.isNotEmpty()) "Conflict Detected" else "No current conflict") +
                            " • ${draft.day.format(conflictDate)}", colors.ink, strong = true, size = 13)
                        ConflictLabel(when (existing.size) {
                            0 -> "No overlapping event is now saved on your local calendars."
                            1 -> "This event overlaps an existing commitment on your local calendars."
                            else -> "This event overlaps ${existing.size} existing commitments on your local calendars."
                        }, colors.ink)
                    }
                }
                if (closest != null && closestSpan != null && proposed != null && overlap != null) {
                    ConflictBlock(colors) {
                        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            val description = if (draft.start == null) "All day" else visibleConflictRange(proposed, draft.day, zone, clock24)
                            ConflictLabel("SCHEDULE COMPARISON ($description)", colors.muted, size = 11, strong = true)
                            val elapsed = Duration.between(minOf(proposed.start, closestSpan.start),
                                maxOf(proposed.end, closestSpan.end)).toHours()
                            val shortInterval = minOf(proposed.duration.toMinutes(), closestSpan.duration.toMinutes()) < 45
                            if (stack || compact || elapsed > 5 || shortInterval || closest.start == null || draft.start == null) {
                                if (stack) {
                                    ConflictEventTile(closest, closestSpan, draft.day, zone, clock24, colors, proposed = false)
                                    ConflictEventTile(draft, proposed, draft.day, zone, clock24, colors, proposed = true)
                                } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    ConflictEventTile(closest, closestSpan, draft.day, zone, clock24, colors, false, Modifier.weight(1f))
                                    ConflictEventTile(draft, proposed, draft.day, zone, clock24, colors, true, Modifier.weight(1f))
                                }
                                ConflictOverlap(overlap, draft.day, zone, clock24, colors)
                            } else ConflictTimeline(draft, proposed, closest, closestSpan, overlap, zone, clock24, colors)
                            if (existing.size > 1) existing.drop(1).forEach { item ->
                                val interval = absoluteConflictSpan(item, deviceZone)
                                if (interval != null) ConflictLabel(item.title + " • " +
                                    (if (item.start == null) "All day" else visibleConflictRange(interval, draft.day, zone, clock24)),
                                    colors.muted, size = 11)
                            }
                        }
                    }
                }
                ConflictLabel("RECOMMENDED RESOLUTIONS", colors.muted,
                    Modifier.padding(start = 10.dp).semantics { heading() }, size = 11, strong = true)
                slots.forEachIndexed { index, minute ->
                    val window = conflictTime(minute, clock24) + " – " + conflictTime(minute + wallDuration, clock24)
                    ConflictChoice(
                        if (index == 0) "Move to next free slot today ($window)" else "Move to $window",
                        if (index == 0) "No overlap on your local calendars" else "Another opening on your local calendars",
                        colors, if (index == 0) "conflict-reschedule" else "conflict-afternoon", prominent = index == 0,
                        onClick = { onMove(minute) },
                    )
                }
                if (slots.isEmpty() && existing.isNotEmpty())
                    ConflictLabel("No later same-day opening fits the current duration.", colors.muted,
                        Modifier.padding(horizontal = 10.dp), size = 11)
                ConflictChoice("Find another time…", "Open date and time to choose a different slot",
                    colors, "conflict-find-time", onClick = onFind)
                ConflictChoice(if (existing.isNotEmpty()) "Save anyway (Double-book)" else "Save event",
                    if (existing.isNotEmpty()) "Keep the overlapping schedule" else "Save the current date and time",
                    colors, "conflict-save-anyway", onClick = onKeep)
            }
            HorizontalDivider(thickness = 0.75.dp, color = colors.border)
            val first = slots.firstOrNull()
            val firstTitle = first?.let { "Reschedule to ${conflictTime(it, clock24)}" } ?: "Find another time"
            val keepLabel = if (existing.isNotEmpty()) "Keep Both & Save" else "Save Event"
            val primaryAction = if (first != null) { { onMove(first) } } else onFind
            val split = LocalDensity.current.fontScale <= 1.38f || compact
            if (split) Row(Modifier.fillMaxWidth().padding(horizontal = conflictMargin, vertical = if (compact) 5.dp else 9.dp),
                horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                ConflictFooterButton(firstTitle, colors, true, "conflict-primary", Modifier.weight(1f), primaryAction)
                ConflictFooterButton(keepLabel, colors, false, "conflict-keep-both", Modifier.weight(1f), onKeep)
            } else Column(Modifier.fillMaxWidth().padding(horizontal = conflictMargin, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                ConflictFooterButton(firstTitle, colors, true, "conflict-primary", Modifier.fillMaxWidth(), primaryAction)
                ConflictFooterButton(keepLabel, colors, false, "conflict-keep-both", Modifier.fillMaxWidth(), onKeep)
            }
        }
    }
}

@Composable
private fun ConflictEventTile(event: Entry, span: ConflictSpan, day: LocalDate, zone: ZoneId, clock24: Boolean,
    colors: ConflictColors, proposed: Boolean, modifier: Modifier = Modifier, timeline: Boolean = false) {
    val fill = if (proposed) colors.blueCard else colors.amber
    val stripe = if (proposed) colors.blue else colors.amberBorder
    val shape = RoundedCornerShape(7.dp)
    Box(modifier.fillMaxWidth().clip(shape).background(fill)
        .border(0.85.dp, if (proposed) colors.blueBorder else colors.amberBorder, shape)) {
        Box(Modifier.matchParentSize()) {
            Spacer(Modifier.fillMaxHeight().width(4.dp).background(stripe))
        }
        Column(Modifier.padding(start = 9.dp, end = 5.dp, top = 6.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            ConflictLabel(if (proposed) "Proposed" else "Existing", colors.muted, size = 10, strong = true)
            ConflictLabel(event.title, colors.ink, size = 11, strong = true,
                lines = if (timeline) 2 else Int.MAX_VALUE)
            ConflictLabel(if (event.start == null) "All day" else visibleConflictRange(span, day, zone, clock24),
                colors.ink, size = 10)
            if (!timeline) ConflictLabel(event.category.label +
                (if (event.location.isNotBlank()) " • ${event.location}" else ""), colors.muted, size = 10)
        }
    }
}

@Composable
private fun ConflictOverlap(overlap: ConflictSpan, day: LocalDate, zone: ZoneId, clock24: Boolean, colors: ConflictColors) {
    Row(Modifier.fillMaxWidth().background(colors.rose, RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        ConflictLabel("↕", colors.amberInk, strong = true)
        ConflictLabel("Overlap: ${conflictElapsed(overlap)} • ${visibleConflictRange(overlap, day, zone, clock24)}",
            colors.amberInk, size = 10, strong = true)
    }
}

@Composable
private fun ConflictTimeline(draft: Entry, planned: ConflictSpan, existing: Entry, busy: ConflictSpan,
    overlap: ConflictSpan, zone: ZoneId, clock24: Boolean, colors: ConflictColors) {
    val earlier = minOf(planned.start, busy.start).atZone(zone)
    val later = maxOf(planned.end, busy.end)
    val first = earlier.withMinute((earlier.minute / 30) * 30).withSecond(0).withNano(0).toInstant().minusSeconds(1800)
    val target = maxOf(90L, Duration.between(first, later).toMinutes() + 30L)
    val tickCount = ((target + 29) / 30).toInt()
    val duration = tickCount * 30L
    val height = 237.dp
    fun offset(at: Instant): Dp = height * (Duration.between(first, at).toSeconds() / (duration * 60f))
    BoxWithConstraints(Modifier.fillMaxWidth().height(height + 10.dp)) {
        val left = 58.dp
        val gap = 6.dp
        val lane = (maxWidth - left - gap) / 2
        val startY = 5.dp
        Canvas(Modifier.matchParentSize()) {
            for (i in 0..tickCount) {
                val y = (startY + height * (i.toFloat() / tickCount)).toPx()
                drawLine(colors.border, Offset(left.toPx(), y), Offset(size.width, y), 0.75.dp.toPx())
                drawCircle(colors.muted.copy(alpha = 0.55f), 2.1.dp.toPx(), Offset(3.dp.toPx(), y))
            }
        }
        for (i in 0..tickCount) {
            val tick = first.plusSeconds(i * 1800L)
            ConflictLabel(
                tick.atZone(zone).format(if (clock24) conflictClock24 else conflictClock12), colors.muted,
                Modifier.offset(x = 9.dp, y = startY + height * (i.toFloat() / tickCount) - 7.dp), size = 10,
            )
        }
        Box(Modifier.offset(x = left, y = startY + offset(overlap.start))
            .width(maxWidth - left).height((offset(overlap.end) - offset(overlap.start)).coerceAtLeast(2.dp))
            .background(colors.rose.copy(alpha = 0.65f)))
        fun card(span: ConflictSpan, laneIndex: Int): Modifier = Modifier
            .offset(x = left + (lane + gap) * laneIndex, y = startY + offset(span.start))
            .width(lane).height((offset(span.end) - offset(span.start)).coerceAtLeast(30.dp))
        ConflictEventTile(existing, busy, draft.day, zone, clock24, colors, false, card(busy, 0), timeline = true)
        ConflictEventTile(draft, planned, draft.day, zone, clock24, colors, true, card(planned, 1), timeline = true)
        val exactEnd = maxOf(offset(busy.end), offset(planned.end))
        val roomInBusyColumn = offset(planned.end) - offset(busy.end) >= 32.dp
        val noteAnchor = if (roomInBusyColumn) offset(busy.end) else exactEnd
        Box(Modifier.offset(x = left, y = (startY + noteAnchor + 2.dp).coerceAtMost(height - 30.dp))
            .width(if (roomInBusyColumn) lane else maxWidth - left)) {
            ConflictOverlap(overlap, draft.day, zone, clock24, colors)
        }
    }
}

@Composable
private fun ConflictChoice(title: String, subtitle: String, colors: ConflictColors, tag: String,
    prominent: Boolean = false, onClick: () -> Unit) {
    ConflictBlock(colors, Modifier.clickable(role = Role.Button, onClick = onClick).testTag(tag)) {
        Row(Modifier.fillMaxWidth().heightIn(min = if (prominent) 71.dp else 49.dp)
            .padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (prominent) ConflictGlyph("bolt", colors.amberInk)
                    ConflictLabel(title, colors.ink, Modifier.weight(1f), size = 13, strong = true)
                }
                ConflictLabel(subtitle, colors.muted, size = 11)
                if (prominent) ConflictLabel("0 min overlap", colors.muted,
                    Modifier.clip(RoundedCornerShape(7.dp)).background(colors.well).padding(horizontal = 6.dp, vertical = 2.dp),
                    size = 10)
            }
            ConflictGlyph("next", colors.muted)
        }
    }
}

@Composable
private fun ConflictFooterButton(text: String, colors: ConflictColors, primary: Boolean, tag: String,
    modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(modifier.heightIn(min = 34.dp).shadow(0.75.dp, shape).clip(shape)
        .background(if (primary) colors.blue else colors.card)
        .then(if (!primary) Modifier.border(0.75.dp, colors.border, shape) else Modifier)
        .clickable(role = Role.Button, onClick = onClick).testTag(tag)
        .padding(horizontal = 7.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
        ConflictLabel(text, if (primary) Color.White else colors.ink, strong = true, size = 12, align = TextAlign.Center)
    }
}
