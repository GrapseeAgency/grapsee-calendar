package com.grapsee.calendar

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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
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
internal fun calendarConflicts(draft: Entry, events: List<Entry>, deviceZone: ZoneId = ZoneId.systemDefault()): List<Entry> {
    val proposed = absoluteConflictSpan(draft, deviceZone) ?: return emptyList()
    return calendarOccurrencesNearDraft(draft, events, deviceZone)
        .filter { (_, occupied) -> proposed.overlaps(occupied) }.map { it.first }
}

/** First observed conflict only; a limited preview is deliberately not a whole-series guarantee. */
internal data class CalendarConflictPreview(val occurrence: Entry, val commitments: List<Entry>)

internal fun calendarCanPreviewRepeats(events: List<Entry>, draftId: String, draftRule: CalendarRepeat?): Boolean {
    val others = events.filterNot { it.id == draftId }
    // Historical COUNT rules need to visit earlier valid starts to retain RFC semantics.
    // Bound both the length and count work of this optional synchronous preview.
    return others.size <= 100 &&
        others.sumOf { (it.repeat?.count ?: 0).toLong() } + (draftRule?.count ?: 0) <= 20_000L
}

internal fun calendarConflictPreview(
    draft: Entry,
    events: List<Entry>,
    today: LocalDate = LocalDate.now(),
    deviceZone: ZoneId = ZoneId.systemDefault(),
): CalendarConflictPreview? {
    val initial = calendarConflicts(draft, events, deviceZone)
    if (initial.isNotEmpty()) return CalendarConflictPreview(draft, initial)
    if (draft.repeat == null || !calendarCanPreviewRepeats(events, draft.id, draft.repeat)) return null
    val first = maxOf(draft.day.plusDays(1), today)
    // Inclusive 90-civil-day window; for an existing series it begins today.
    val last = minOf(maxOf(draft.day, today).plusDays(89), CALENDAR_LAST_DAY)
    if (first > last) return null
    val proposedOccurrences = occurrencesBetween(listOf(draft), first, last)
    if (proposedOccurrences.isEmpty()) return null
    val others = events.filterNot { it.id == draft.id }
    val from = maxOf(CALENDAR_FIRST_DAY, first.minusDays(3))
    val to = minOf(CALENDAR_LAST_DAY, last.plusDays(3))
    val occupied = (occurrencesBetween(others.filter { it.occurrenceDay == null }, from, to) +
        others.filter { it.occurrenceDay != null && it.day in from..to })
        .distinctBy { it.occurrenceKey }.mapNotNull { item ->
            absoluteConflictSpan(item, deviceZone)?.let { item to it }
        }.sortedWith(compareBy({ it.second.start }, { it.second.end }, { it.first.occurrenceKey }))
    for (occurrence in proposedOccurrences) {
        val span = absoluteConflictSpan(occurrence, deviceZone) ?: continue
        val hits = occupied.filter { (_, busy) -> span.overlaps(busy) }.map { it.first }
        if (hits.isNotEmpty()) return CalendarConflictPreview(occurrence, hits)
    }
    return null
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
    val blueCard: Color, val blueBorder: Color, val profile: Color, val warmStripe: Color, val warning: Color,
)
private val conflictLight = ConflictColors(
    Color(0xfffaf9f4), Color(0xfff8f5ef), Color(0xfffcfbf7), Color(0xffdedad3), Color(0xff171815), Color(0xff57564f),
    Color(0xfffff2d2), Color(0xffddba65), Color(0xff7d452e), Color(0xfff8e0d6), Color(0xff2e60d5),
    Color(0xffeaf0fc), Color(0xff9ca7bd), Color(0xffdcd4c7), Color(0xffdb664d), Color(0xffe6a53b),
)
private val conflictDark = ConflictColors(
    Color(0xff17191d), Color(0xff1e2025), Color(0xff26292f), Color(0xff41454d), Color(0xfff2f1ec), Color(0xffc8c6be),
    Color(0xff3c3223), Color(0xff8b703b), Color(0xffffcf84), Color(0xff4b302b), Color(0xff315fd0),
    Color(0xff25334b), Color(0xff667896), Color(0xff454138), Color(0xffe98268), Color(0xffeab565),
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

private fun conflictElapsed(span: ConflictSpan, verbose: Boolean = false): String {
    val mins = span.duration.toMinutes().coerceAtLeast(1)
    if (verbose) {
        val hours = mins / 60
        val remainder = mins % 60
        return listOfNotNull(if (hours > 0) "$hours " + if (hours == 1L) "hour" else "hours" else null,
            if (remainder > 0) "$remainder min" else null).joinToString(" ")
    }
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
    preview: CalendarConflictPreview, events: List<Entry>, onClose: () -> Unit, onSettings: () -> Unit,
    onMove: (Int) -> Unit, onFind: () -> Unit, onKeep: () -> Unit,
) {
    val base = if(calendarDarkTheme()) conflictDark else conflictLight
    val colors = base.copy(page=TactileIvory,well=TactileCream,card=TactileIvory,
        border=TactileBorder,ink=TactileInk,muted=TactileMuted,blue=TactilePrimary)
    val draft = preview.occurrence
    val workspace = LocalCalendarWorkspace.current
    val clock24 = workspace.clock24
    val deviceZone = ZoneId.systemDefault()
    val zone = draft.zoneId?.let { runCatching { calendarZone(it) }.getOrNull() } ?: deviceZone
    val existing = preview.commitments
    // A free slot for this occurrence is not a safe recommendation for an entire series.
    val slots = remember(draft, events, deviceZone) {
        if (draft.repeat != null) emptyList() else calendarRescheduleSlots(draft, events)
    }
    val wallDuration = (draft.end ?: 0) - (draft.start ?: 0)
    val proposed = absoluteConflictSpan(draft, deviceZone)
    val closest = existing.firstOrNull()
    val closestSpan = closest?.let { absoluteConflictSpan(it, deviceZone) }
    val overlap = if (closestSpan != null && proposed != null) ConflictSpan(
        maxOf(closestSpan.start, proposed.start), minOf(closestSpan.end, proposed.end),
    ) else null
    TactileLayer(onClose) {
        val compact = maxHeight < 650.dp || maxWidth > maxHeight
        val stack = (maxWidth - 24.dp) < 356.dp || LocalDensity.current.fontScale > 1.27f
        Column(Modifier.padding(horizontal=12.dp).widthIn(max=560.dp).fillMaxWidth()
            .fillMaxHeight(if(compact) .96f else .93f).tactileCard().testTag("calendar-conflict")) {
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
                    .semantics { contentDescription = "Account & Settings" }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size(24.dp).background(colors.profile, CircleShape), contentAlignment = Alignment.Center) {
                        ConflictGlyph("settings", colors.muted)
                    }
                }
            }
            HorizontalDivider(thickness = 0.75.dp, color = colors.border)
            Column(Modifier.weight(1f).fillMaxWidth().background(colors.well).verticalScroll(rememberScrollState())
                .padding(start = conflictMargin, end = conflictMargin, top = if (compact) 8.dp else 14.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 10.dp)) {
                Row(Modifier.fillMaxWidth().padding(bottom = if (compact) 0.dp else 3.5.dp)
                    .heightIn(min = if (compact) 0.dp else 78.dp).clip(conflictCard)
                    .background(if (existing.isNotEmpty()) colors.amber else colors.card)
                    .border(0.9.dp, if (existing.isNotEmpty()) colors.amberBorder else colors.border, conflictCard)
                    .padding(horizontal = 13.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (existing.isNotEmpty()) ConflictGlyph("warning", colors.warning)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        ConflictLabel((if (existing.isNotEmpty()) "Conflict Detected" else "No current conflict") +
                            " • ${draft.day.format(conflictDate)}", colors.ink, strong = true, size = 13)
                        ConflictLabel(when (existing.size) {
                            0 -> "No overlapping event is now saved on your local calendars."
                            1 -> "This event overlaps an existing commitment on your ${workspace.bucket(existing.single().bucketId).name} calendar."
                            else -> "This event overlaps ${existing.size} existing commitments on your local calendars."
                        }, colors.ink)
                        if (draft.repeat != null) ConflictLabel(
                            "Showing one conflicting occurrence. Other dates may also overlap.",
                            colors.muted, size = 11)
                    }
                }
                if (closest != null && closestSpan != null && proposed != null && overlap != null) {
                    ConflictBlock(colors) {
                        Column(Modifier.fillMaxWidth().padding(start = 10.5.dp, end = 10.5.dp, top = 10.dp, bottom = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            val description = if (draft.start == null) "All day" else visibleConflictRange(proposed, draft.day, zone, clock24)
                            ConflictLabel("SCHEDULE COMPARISON ($description)", colors.muted, size = 11)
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
                    Modifier.padding(start = 10.5.dp, top = if (compact) 0.dp else 2.dp).semantics { heading() }, size = 11)
                slots.forEachIndexed { index, minute ->
                    val window = conflictTime(minute, clock24) + " – " + conflictTime(minute + wallDuration, clock24)
                    ConflictChoice(
                        if (index == 0) "Move to next free slot today ($window)" else "Move to $window",
                        if (index == 0) "No overlap on your local calendars" else "Another opening on your local calendars",
                        colors, if (index == 0) "conflict-reschedule" else "conflict-afternoon", prominent = index == 0,
                        onClick = { onMove(minute) },
                    )
                }
                if (slots.isEmpty() && existing.isNotEmpty() && draft.repeat == null)
                    ConflictLabel("No later same-day opening fits the current duration.", colors.muted,
                        Modifier.padding(horizontal = 10.dp), size = 11)
                ConflictChoice("Find another time…", if (draft.repeat != null) "Edit the series start and preview again" else "Open date and time to choose a different slot",
                    colors, "conflict-find-time", showChevron = false, onClick = onFind)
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

private fun Modifier.proposalOutline(color: Color, radius: Dp): Modifier = drawWithContent {
    drawContent()
    val stroke = 0.8.dp.toPx()
    val epsilon = stroke / 2
    if (size.width > stroke && size.height > stroke) {
        drawRoundRect(
            color = color, topLeft = Offset(epsilon, epsilon),
            size = Size(size.width - stroke, size.height - stroke),
            cornerRadius = CornerRadius(radius.toPx()),
            style = Stroke(width = stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.6.dp.toPx(), 2.1.dp.toPx()))),
        )
    }
}

@Composable
private fun ConflictEventTile(event: Entry, span: ConflictSpan, day: LocalDate, zone: ZoneId, clock24: Boolean,
    colors: ConflictColors, proposed: Boolean, modifier: Modifier = Modifier, timeline: Boolean = false) {
    val fill = if (proposed) colors.blueCard else colors.amber
    val stripe = if (proposed) colors.blue else colors.warmStripe
    val shape = RoundedCornerShape(7.dp)
    val calendarName = LocalCalendarWorkspace.current.bucket(event.bucketId).name
    val realHours = if (event.start == null) "All day" else visibleConflictRange(span, day, zone, clock24)
    val info = if (proposed) listOf("Proposed", event.location.takeIf { it.isNotBlank() }, conflictElapsed(span))
        else listOf("Calendar: $calendarName", event.location.takeIf { it.isNotBlank() })
    val meta = info.filterNotNull().joinToString(" • ")
    Box(modifier.fillMaxWidth().clip(shape).background(fill)
        .then(if (proposed) Modifier.proposalOutline(colors.blueBorder, 7.dp)
            else Modifier.border(0.85.dp, colors.amberBorder, shape))
        .semantics { contentDescription = "${if (proposed) "Proposed" else "Existing"}: ${event.title}, $realHours, $meta" }) {
        Box(Modifier.matchParentSize()) {
            Spacer(Modifier.fillMaxHeight().width(4.5.dp).background(stripe))
        }
        Column(Modifier.padding(start = 9.5.dp, end = 5.dp, top = 6.dp, bottom = 5.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Top) {
                if (!proposed) ConflictGlyph("warning", colors.warning, Modifier.size(11.dp))
                ConflictLabel(event.title, colors.ink, Modifier.weight(1f), size = 11, strong = true,
                    lines = if (timeline) 2 else Int.MAX_VALUE)
            }
            ConflictLabel(realHours, colors.muted, size = 10, lines = 1)
            ConflictLabel(meta, colors.muted, size = 10, lines = if (timeline) 3 else Int.MAX_VALUE)
        }
    }
}

@Composable
private fun ConflictOverlap(overlap: ConflictSpan, day: LocalDate, zone: ZoneId, clock24: Boolean, colors: ConflictColors) {
    Row(Modifier.fillMaxWidth().background(colors.rose, RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.width(6.dp).height(28.dp)) {
            val x = center.x
            val y0 = 2.dp.toPx()
            val y1 = size.height - y0
            val hook = 2.4.dp.toPx()
            val stroke = 0.8.dp.toPx()
            drawLine(colors.amberInk, Offset(x, y0), Offset(x, y1), stroke, StrokeCap.Round)
            for (direction in listOf(-1, 1)) {
                val dx = direction * hook
                drawLine(colors.amberInk, Offset(x, y0), Offset(x + dx, y0 + hook), stroke, StrokeCap.Round)
                drawLine(colors.amberInk, Offset(x, y1), Offset(x + dx, y1 - hook), stroke, StrokeCap.Round)
            }
        }
        Column(Modifier.weight(1f)) {
            ConflictLabel("Overlap: ${conflictElapsed(overlap, verbose = true)}", colors.amberInk, size = 11, strong = true)
            ConflictLabel("(${visibleConflictRange(overlap, day, zone, clock24)})", colors.amberInk, size = 10)
        }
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
    val shorterExisting = offset(planned.end) - offset(busy.end) >= 35.dp
    BoxWithConstraints(Modifier.fillMaxWidth().height(height + if (shorterExisting) 16.dp else 39.dp)) {
        val left = 61.5.dp
        val gap = 6.dp
        val lane = (maxWidth - left - gap) / 2
        val startY = 10.dp
        Canvas(Modifier.matchParentSize()) {
            for (i in 0..tickCount) {
                val y = (startY + height * (i.toFloat() / tickCount)).toPx()
                if (i == 0 || i == tickCount)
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
        if (shorterExisting) {
            Box(Modifier.offset(x = left, y = startY + offset(busy.end))
                .width(lane + gap).height((offset(planned.end) - offset(busy.end)).coerceAtLeast(2.dp))
                .background(colors.rose))
        }
        fun card(span: ConflictSpan, laneIndex: Int): Modifier = Modifier
            .offset(x = left + (lane + gap) * laneIndex, y = startY + offset(span.start))
            .width(lane).height((offset(span.end) - offset(span.start)).coerceAtLeast(30.dp))
        ConflictEventTile(existing, busy, draft.day, zone, clock24, colors, false, card(busy, 0), timeline = true)
        ConflictEventTile(draft, planned, draft.day, zone, clock24, colors, true, card(planned, 1), timeline = true)
        val exactEnd = maxOf(offset(busy.end), offset(planned.end))
        val noteAnchor = if (shorterExisting) offset(busy.end) else exactEnd
        Box(Modifier.offset(x = left, y = startY + noteAnchor + 1.dp)
            .width(if (shorterExisting) lane else maxWidth - left)) {
            ConflictOverlap(overlap, draft.day, zone, clock24, colors)
        }
    }
}

@Composable
private fun ConflictChoice(title: String, subtitle: String, colors: ConflictColors, tag: String,
    prominent: Boolean = false, showChevron: Boolean = true, onClick: () -> Unit) {
    ConflictBlock(colors, Modifier.clickable(role = Role.Button, onClick = onClick).testTag(tag)) {
        Row(Modifier.fillMaxWidth().heightIn(min = if (prominent) 71.dp else 49.dp)
            .padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (prominent) ConflictGlyph("bolt", colors.warning, Modifier.size(13.dp))
                    ConflictLabel(title, colors.ink, Modifier.weight(1f), size = 13, strong = true)
                }
                ConflictLabel(subtitle, colors.muted, size = 11)
                if (prominent) ConflictLabel("0 min overlap", colors.muted,
                    Modifier.clip(RoundedCornerShape(7.dp)).background(colors.well).padding(horizontal = 6.dp, vertical = 2.dp),
                    size = 10)
            }
            if (showChevron) ConflictGlyph("next", colors.muted)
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
