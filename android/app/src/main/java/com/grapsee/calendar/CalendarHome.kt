package com.grapsee.calendar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.launch

internal enum class CalendarMode(val label: String) {
    MONTH("Month"), AGENDA("Agenda"), DAY("Day"), THREE_DAY("3-Day"), WEEK("Week"), YEAR("Year")
}

private data class HomeColors(
    val page: Color,
    val agenda: Color,
    val card: Color,
    val border: Color,
    val segment: Color,
    val addField: Color,
    val avatarSurface: Color,
    val avatarInk: Color,
    val ink: Color,
    val secondary: Color,
    val muted: Color,
    val todaySurface: Color,
    val todayInk: Color,
)
private val lightHome = HomeColors(
    Color(0xfffaf9f4), Color(0xfff8f5ef), Color(0xfffdfcf8), Color(0xffddd9d1),
    Color(0xfff1eee8), Color(0xfffffefa), Color(0xffdcd4c7), Color(0xff4b473f),
    Color(0xff161714), Color(0xff565550), Color(0xff77766f),
    Color(0xffe8edf9), Color(0xff2858aa),
)
private val darkHome = HomeColors(
    Color(0xff17191d), Color(0xff1e2025), Color(0xff25282e), Color(0xff40434a),
    Color(0xff24272d), Color(0xff25282e), Color(0xff454138), Color(0xffece4d5),
    Color(0xfff2f1ec), Color(0xffc5c4bd), Color(0xffaaa9a3),
    Color(0xff283958), Color(0xffbdd0ff),
)
private val selectionBrush = Brush.linearGradient(listOf(Color(0xff3867cb), Color(0xff4672d4)))
private val floatingBlue = Brush.linearGradient(listOf(Color(0xff376ce6), Color(0xff2b5bcf)))
private val horizontalInset = 14.dp
private val monthFormat = DateTimeFormatter.ofPattern("MMMM uuuu")
private val dateFormat = DateTimeFormatter.ofPattern("EEEE, MMMM d")
private val fullDateFormat = DateTimeFormatter.ofPattern("EEEE, MMMM d, uuuu")
private val dayToolbarFormat = DateTimeFormatter.ofPattern("EEEE, MMM d")
private val LAST_AGENDA_DAY = LocalDate.of(2100, 12, 31)
@Composable private fun categoryColor(category: EventCategory): Color = calendarCategoryAccent(category,when (category) {
    EventCategory.GENERAL -> Color(0xff92928f)
    EventCategory.WORK -> Color(0xff7292d5)
    EventCategory.PERSONAL -> Color(0xff7fb697)
    EventCategory.FOCUS -> Color(0xffa98dcb)
})

private enum class CalendarGlyph { SEARCH, LAYERS, CHEVRON, PROFILE, ADD }
@Composable
private fun Glyph(glyph: CalendarGlyph, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val scale = size.minDimension / 24
        val w = (if (glyph == CalendarGlyph.ADD) 1.65f else 1.55f) * scale
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(tint, Offset(x1 * scale, y1 * scale), Offset(x2 * scale, y2 * scale), w, StrokeCap.Round)
        fun path(points: List<Pair<Float, Float>>, closed: Boolean = false) {
            val path = Path().apply {
                moveTo(points.first().first * scale, points.first().second * scale)
                points.drop(1).forEach { (x, y) -> lineTo(x * scale, y * scale) }
                if (closed) close()
            }
            drawPath(path, tint, style = Stroke(width = w, cap = StrokeCap.Round))
        }
        when (glyph) {
            CalendarGlyph.SEARCH -> {
                drawCircle(tint, 7.3f * scale, Offset(10f * scale, 10f * scale), style = Stroke(w))
                line(15.4f, 15.4f, 22f, 22f)
            }
            CalendarGlyph.LAYERS -> {
                path(listOf(2f to 7f, 12f to 2f, 22f to 7f, 12f to 12f), closed = true)
                path(listOf(2f to 12f, 12f to 17f, 22f to 12f))
                path(listOf(2f to 17f, 12f to 22f, 22f to 17f))
            }
            CalendarGlyph.CHEVRON -> path(listOf(5f to 9f, 12f to 16f, 19f to 9f))
            CalendarGlyph.PROFILE -> {
                drawCircle(tint, 4.0f * scale, Offset(12f * scale, 8.1f * scale))
                val shoulders = Path().apply {
                    moveTo(4f * scale, 20.5f * scale)
                    cubicTo(4.7f * scale, 15.2f * scale, 8.2f * scale, 13.2f * scale, 12f * scale, 13.2f * scale)
                    cubicTo(15.8f * scale, 13.2f * scale, 19.3f * scale, 15.2f * scale, 20f * scale, 20.5f * scale)
                    close()
                }
                drawPath(shoulders, tint)
            }
            CalendarGlyph.ADD -> {
                line(12f, 4f, 12f, 20f)
                line(4f, 12f, 20f, 12f)
            }
        }
    }
}

private fun eventCount(count: Int) = "$count " + if (count == 1) "event" else "events"

private fun summary(entries: List<Entry>): String {
    val minutes = entries.sumOf { if (it.start != null && it.end != null) it.end - it.start else 0 }
    return eventCount(entries.distinctBy { it.sourceOccurrenceKey }.size) +
        (if (minutes > 0) " • " + duration(minutes) else "")
}

private fun duration(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return listOfNotNull(if (h > 0) "${h}h" else null, if (m > 0 || h == 0) "${m}m" else null)
        .joinToString(" ")
}

private fun displayClock(minutes: Int): String =
    "%02d:%02d".format(Locale.ROOT, minutes / 60, minutes % 60)

private fun LocalDate.supported() = year in 1900..2100

private fun moveBy(day: LocalDate, mode: CalendarMode, step: Long): LocalDate = when (mode) {
    CalendarMode.MONTH, CalendarMode.AGENDA -> day.plusMonths(step)
    CalendarMode.DAY -> day.plusDays(step)
    CalendarMode.THREE_DAY -> day.plusDays(3 * step)
    CalendarMode.WEEK -> day.plusWeeks(step)
    CalendarMode.YEAR -> day.plusYears(step)
}
private fun LocalDate.sunday(): LocalDate = minusDays((dayOfWeek.value % 7).toLong())

@Composable
internal fun CalendarHome(
    day: LocalDate,
    today: LocalDate,
    entries: List<Entry>,
    ready: Boolean,
    busy: Boolean,
    onChooseDay: (LocalDate) -> Unit,
    onToday: () -> Unit,
    onNew: () -> Unit,
    onOpen: (Entry) -> Unit,
    currentMinute: Int = LocalTime.now().let { it.hour * 60 + it.minute },
    onNewAt: (LocalDate, Int?) -> Unit = { _, _ -> onNew() },
    onSearch: () -> Unit,
    onCalendars: () -> Unit,
    onSettings: () -> Unit,
    onShowWeekNumbers: (Boolean) -> Unit = {},
    externalShortcut: String? = null,
    onShortcutHandled: () -> Unit = {},
    onAppShortcut: (String) -> Unit = {},
) {
    val prefs = LocalCalendarWorkspace.current
    val colors = if (calendarDarkTheme()) darkHome else lightHome
    var mode by rememberSaveable { mutableStateOf(CalendarMode.MONTH) }
    var showModeMenu by rememberSaveable { mutableStateOf(false) }
    var showJump by rememberSaveable { mutableStateOf(false) }
    var timelineReset by rememberSaveable { mutableIntStateOf(0) }
    val timelineTag = when (mode) {
        CalendarMode.DAY -> "day"
        CalendarMode.THREE_DAY -> "three-day"
        CalendarMode.WEEK -> "week"
        else -> null
    }
    val visible = remember(entries, prefs) { entries.filter(prefs::shows) }
    val period = when (mode) {
        CalendarMode.MONTH, CalendarMode.DAY -> day..day
        CalendarMode.AGENDA -> day..LAST_AGENDA_DAY
        CalendarMode.THREE_DAY -> day..day.plusDays(2)
        CalendarMode.WEEK -> weekStart(day, prefs.startOnSunday)..weekStart(day, prefs.startOnSunday).plusDays(6)
        CalendarMode.YEAR -> day.withDayOfYear(1)..LocalDate.of(day.year, 12, 31)
    }
    val displayZone=LocalCalendarDisplayZone.current
    val dayEvents = remember(visible, period, mode,displayZone) {
        if (mode == CalendarMode.AGENDA) {
            val windowEnd = minOf(period.endInclusive, day.plusYears(1))
            val current=projectDeviceOccurrences(visible,period.start,windowEnd,displayZone)
            val following=visible.asSequence().flatMap{source->
                projectDeviceOccurrence(source,source.day,displayZone).asSequence().filter{it.day>windowEnd && it.day<=period.endInclusive}
            }.toList()
            (current+following).distinctBy{it.occurrenceKey}.sortedWith(Entry.order)
        } else projectDeviceOccurrences(visible, period.start, period.endInclusive,displayZone)
    }
    val groups = remember(dayEvents, mode) {
        if (mode == CalendarMode.YEAR) emptyMap() else dayEvents.groupBy { it.day }
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    fun rewindActiveView() {
        if (mode == CalendarMode.AGENDA) scope.launch { listState.scrollToItem(0) }
        if (timelineTag != null) timelineReset++
    }
    LaunchedEffect(day, mode) { listState.scrollToItem(0) }
    val previous = moveBy(day, mode, -1)
    val next = moveBy(day, mode, 1)
    val keyFocus=remember{FocusRequester()}
    fun applyShortcut(cmd:String) {
        when {
            cmd=="today" -> {onToday();rewindActiveView()}
            cmd=="next" -> if(next.supported())onChooseDay(next)
            cmd=="previous" -> if(previous.supported())onChooseDay(previous)
            cmd=="jump" -> showJump=true
            cmd.startsWith("view-") -> cmd.substringAfter('-').toIntOrNull()?.let{i ->
                CalendarMode.entries.getOrNull(i-1)?.let{mode=it;rewindActiveView()}
            }
            else -> onAppShortcut(cmd)
        }
    }
    LaunchedEffect(externalShortcut){ if(externalShortcut!=null){applyShortcut(externalShortcut);onShortcutHandled()} }
    LaunchedEffect(Unit){keyFocus.requestFocus()}
    if(showJump) CalendarJumpPanel(day,today,if(mode==CalendarMode.MONTH) "Month Home" else mode.label,
        onClose = { showJump=false }, onGo = {
            onChooseDay(it)
            rewindActiveView()
            showJump=false
        })
    ProvideTextStyle(LocalTextStyle.current.copy(letterSpacing = 0.sp)) {
        Column(
            Modifier.fillMaxSize().background(colors.page).windowInsetsPadding(WindowInsets.safeDrawing)
                .focusRequester(keyFocus).onPreviewKeyEvent { key -> key.calendarShortcut()?.let{applyShortcut(it);true}?:false }.focusable(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = horizontalInset, end = 8.dp, top = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f,fill=false).heightIn(min = 48.dp)
                        .clickable(role = Role.Button) { showJump=true }
                        .semantics {
                            contentDescription = "Choose calendar date"
                            if (mode == CalendarMode.AGENDA)
                                stateDescription = "Showing ${day.format(fullDateFormat)} onward"
                            customActions = listOfNotNull(
                                if (previous.supported()) CustomAccessibilityAction("Previous period") {
                                    onChooseDay(previous); true
                                } else null,
                                if (next.supported()) CustomAccessibilityAction("Next period") {
                                    onChooseDay(next); true
                                } else null,
                            )
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (mode) {
                            CalendarMode.AGENDA -> "Agenda"
                            CalendarMode.DAY -> day.format(dayToolbarFormat)
                            CalendarMode.YEAR -> day.year.toString()
                            else -> day.format(monthFormat)
                        },
                        Modifier.weight(1f, fill = false), fontSize = 18.5.sp, lineHeight = 23.sp, letterSpacing = (-0.38).sp,
                        color = colors.ink, fontWeight = FontWeight.SemiBold,
                        maxLines = if (LocalDensity.current.fontScale > 1.25f) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(Modifier.size(42.dp,48.dp).clickable(role=Role.Button){showModeMenu=!showModeMenu}
                    .testTag("calendar-view-menu-trigger").semantics {
                        contentDescription="Switch calendar view"
                        customActions=listOf(CustomAccessibilityAction("Jump to Date") { showJump=true;true })
                    },
                    contentAlignment=Alignment.CenterStart) {
                    Glyph(CalendarGlyph.CHEVRON,colors.secondary,Modifier.padding(start=4.dp).size(12.dp))
                }
                }
                IconButton(onClick = onSearch,
                    modifier = Modifier.width(39.dp).height(48.dp).semantics { contentDescription = "Search events" }) {
                    Glyph(CalendarGlyph.SEARCH, colors.ink, Modifier.size(19.dp))
                }
                IconButton(onClick = onCalendars,
                    modifier = Modifier.width(39.dp).height(48.dp).semantics { contentDescription = "Filter calendars" }) {
                    Glyph(CalendarGlyph.LAYERS, if ((prefs.hidden.isEmpty() && prefs.activeFocus == null)) colors.ink else colors.todayInk, Modifier.size(20.dp))
                }
                IconButton(onClick = onSettings,
                    modifier = Modifier.width(39.dp).height(48.dp).semantics { contentDescription = "Account & Settings" }) {
                    Box(Modifier.size(25.dp).background(colors.avatarSurface, CircleShape), contentAlignment = Alignment.Center) {
                        Glyph(CalendarGlyph.PROFILE, colors.avatarInk, Modifier.size(17.dp))
                    }
                }
            }
            Box(
                Modifier.padding(start = horizontalInset)
                    .heightIn(min = 37.dp).clickable(role = Role.Button) {
                        onToday()
                        rewindActiveView()
                    },
                contentAlignment = Alignment.TopStart,
            ) {
                Text(
                    "Today", Modifier.clip(CircleShape).background(colors.todaySurface)
                        .padding(horizontal = 11.dp, vertical = 4.dp),
                    fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium, color = colors.todayInk,
                )
            }
            val fontScale = LocalDensity.current.fontScale
            val compactLabels = fontScale > 1.25f
            Row(
                Modifier.fillMaxWidth().padding(horizontal = horizontalInset)
                    .clip(RoundedCornerShape(14.dp)).background(colors.segment)
                    .border(0.75.dp, colors.border, RoundedCornerShape(14.dp)).padding(horizontal = 3.dp)
                    .selectableGroup(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CalendarMode.entries.forEachIndexed { index, candidate ->
                    val selectedMode = mode == candidate
                    Box(
                        Modifier.weight(1f).heightIn(min = if (compactLabels) 44.dp else 34.dp)
                            .selectable(selectedMode, role = Role.Tab) {
                                if(selectedMode) showModeMenu=true else mode=candidate
                            }
                            .semantics {
                                if(selectedMode) customActions=listOf(
                                    CustomAccessibilityAction("Switch calendar view") { showModeMenu=true;true },
                                )
                            }
                            .testTag(when (candidate) {
                                CalendarMode.THREE_DAY -> "three-day-tab"
                                else -> "${candidate.name.lowercase(Locale.ROOT)}-tab"
                            }),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selectedMode)
                            Spacer(Modifier.fillMaxWidth().padding(horizontal = 1.dp).height(if (compactLabels) 39.dp else 25.dp)
                                .background(selectionBrush, RoundedCornerShape(11.dp)))
                        Text(
                            candidate.label, color = if (selectedMode) Color.White else colors.ink,
                            fontWeight = if (selectedMode) FontWeight.Medium else FontWeight.Normal,
                            fontSize = 11.sp, lineHeight = 15.sp, maxLines = if (compactLabels) 2 else 1,
                        )
                        if (index < CalendarMode.entries.lastIndex && !selectedMode && mode != CalendarMode.entries[index + 1])
                            Spacer(Modifier.align(Alignment.CenterEnd).width(1.dp).height(13.dp).background(colors.border))
                    }
                }
            }
            Spacer(Modifier.height(9.dp))
            HorizontalDivider(color = colors.border)
            if(showModeMenu) Box(Modifier.fillMaxWidth().height(0.dp)) {
                CalendarViewMenu(mode,prefs.showWeekNumbers,
                    onMode={ requested -> mode=requested;showModeMenu=false;rewindActiveView() },
                    onWeeks=onShowWeekNumbers,onDismiss={showModeMenu=false})
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(colors.agenda)) {
                val cardScale = (maxWidth.value / 390f).coerceIn(1f, 1.12f)
                if (timelineTag != null) {
                    val count = when (mode) {
                        CalendarMode.DAY -> 1
                        CalendarMode.THREE_DAY -> 3
                        else -> 7
                    }
                    val dates = remember(period.start, count) {
                        List(count) { period.start.plusDays(it.toLong()) }
                    }
                    CalendarTimeline(
                        dates = dates,
                        selected = day,
                        today = today,
                        currentMinute = currentMinute,
                        events = dayEvents,
                        modeTag = timelineTag,
                        ready = ready,
                        enabled = ready && !busy,
                        onSelectDate = onChooseDay,
                        onPage = { step ->
                            moveBy(day, mode, step.toLong()).takeIf { it.supported() }?.let(onChooseDay)
                        },
                        onOpen = onOpen,
                        onNewAt = onNewAt,
                        resetMarker = timelineReset,
                    )
                } else if (mode == CalendarMode.YEAR) {
                    CalendarYear(
                        day = day,
                        entries = dayEvents,
                        onChooseMonth = { date -> onChooseDay(date); mode = CalendarMode.MONTH },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize()
                        .then(if (mode == CalendarMode.AGENDA) Modifier.testTag("agenda-list") else Modifier),
                ) {
                    if (mode == CalendarMode.MONTH) item {
                        MonthPlate(day, today, visible, colors, onChooseDay, previous, next)
                    }
                    if (mode != CalendarMode.AGENDA) item {
                        val headline = day.format(dateFormat) + (if (day == today) " • Today" else "")
                        Row(
                            Modifier.fillMaxWidth().padding(start = horizontalInset, end = horizontalInset, top = 15.dp, bottom = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(headline, Modifier.weight(1f).semantics { heading() }, color = colors.ink,
                                fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, lineHeight = 18.sp)
                            Spacer(Modifier.width(8.dp))
                            Text(summary(dayEvents), color = colors.secondary, fontSize = 10.5.sp, lineHeight = 14.sp)
                        }
                    }
                    if (!ready || dayEvents.isEmpty()) item {
                        val emptyShape = RoundedCornerShape(10.dp)
                        Column(
                            Modifier.fillMaxWidth().padding(
                                start = horizontalInset, end = horizontalInset,
                                top = if (mode == CalendarMode.AGENDA) 13.dp else 0.dp,
                            ).background(colors.card, emptyShape).border(0.75.dp, colors.border, emptyShape)
                                .padding(horizontal = 11.dp, vertical = 12.dp),
                        ) {
                            val emptyTitle = when {
                                !ready -> "Opening your calendar…"
                                mode == CalendarMode.AGENDA -> "No events from ${day.format(dateFormat)} onward"
                                else -> "Nothing scheduled"
                            }
                            Text(emptyTitle, color = colors.ink, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            if (ready) Text(
                                if (mode == CalendarMode.AGENDA) "Choose an earlier date to see past events."
                                else "Add an event when you have something to plan.",
                                color = colors.secondary, fontSize = 10.5.sp, lineHeight = 15.sp,
                            )
                        }
                    }
                    groups.entries.forEachIndexed { index, (date, eventsOnDate) ->
                        if (mode == CalendarMode.AGENDA) item(key = "agenda-heading-$date") {
                            AgendaHeading(date, day.year, today, eventsOnDate.distinctBy{it.sourceOccurrenceKey}.size, first = index == 0, colors = colors)
                        }
                        items(eventsOnDate, key = { it.occurrenceKey }) { event ->
                            EventCard(
                                event, colors, enabled = ready && !busy,
                                reserveFloatingSpace = mode == CalendarMode.MONTH &&
                                    dayEvents.size <= 4 && event == eventsOnDate.last(),
                                cardScale = cardScale,
                                agenda = mode == CalendarMode.AGENDA,
                                onOpen = { onOpen(event) },
                            )
                        }
                    }
                    item { Spacer(Modifier.height(if (dayEvents.size > 4 || mode != CalendarMode.MONTH) 56.dp else 1.dp)) }
                }
                if (ready) {
                    val shape = CircleShape
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(end = horizontalInset, bottom = 10.dp)
                            .size(43.dp).shadow(3.dp, shape).clip(shape).background(floatingBlue)
                            .clickable(enabled = !busy, role = Role.Button, onClick = onNew)
                            .semantics { contentDescription = "New event" },
                        contentAlignment = Alignment.Center,
                    ) { Glyph(CalendarGlyph.ADD, Color.White, Modifier.size(20.dp)) }
                }
            }
            HorizontalDivider(color = colors.border)
            Box(Modifier.fillMaxWidth().padding(horizontal = horizontalInset, vertical = 9.dp)) {
                val shape = RoundedCornerShape(9.dp)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 34.dp).shadow(0.75.dp, shape).clip(shape)
                        .background(colors.addField).border(0.75.dp, colors.border, shape)
                        .clickable(enabled = ready && !busy, role = Role.Button, onClick = onNew)
                        .then(if (mode == CalendarMode.AGENDA) Modifier.testTag("agenda-add-event") else Modifier)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glyph(CalendarGlyph.ADD, colors.secondary, Modifier.size(14.dp))
                    Spacer(Modifier.width(9.dp))
                    Text(
                        when (mode) {
                            CalendarMode.AGENDA -> "Add event to Agenda…"
                            CalendarMode.YEAR -> "Add event to ${day.year}…"
                            CalendarMode.THREE_DAY, CalendarMode.WEEK -> "Add event…"
                            else -> "Add event for ${day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())}…"
                        },
                        color = colors.secondary, fontSize = 12.sp, lineHeight = 16.sp,
                    )
                }
            }
        }
    }

}

@Composable
private fun AgendaHeading(
    date: LocalDate, anchorYear: Int, today: LocalDate, count: Int, first: Boolean, colors: HomeColors,
) {
    val label = date.format(if (date.year == anchorYear) dateFormat else fullDateFormat) +
        if (date == today) " • Today" else ""
    Row(
        Modifier.fillMaxWidth().testTag("agenda-heading-$date")
            .padding(start = horizontalInset, end = horizontalInset, top = if (first) 12.dp else 5.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f).semantics { heading() }, color = colors.ink,
            fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, lineHeight = 18.sp)
        Spacer(Modifier.width(8.dp))
        Text(eventCount(count), color = colors.secondary, fontSize = 10.5.sp, lineHeight = 14.sp)
    }
}

@Composable
private fun MonthPlate(
    selected: LocalDate,
    today: LocalDate,
    visible: List<Entry>,
    colors: HomeColors,
    choose: (LocalDate) -> Unit,
    previous: LocalDate,
    next: LocalDate,
) {
    val month = YearMonth.from(selected)
    val workspace = LocalCalendarWorkspace.current
    val start = weekStart(month.atDay(1), workspace.startOnSunday)
    val showWeeks = workspace.showWeekNumbers
    val labelGrid=workspace.monthGridStyle=="labels"
    val scaleText=calendarEventScale()
    val displayZone=LocalCalendarDisplayZone.current
    val markers = remember(visible,start,displayZone) { projectDeviceOccurrences(visible,start,start.plusDays(41),displayZone)
        .groupBy { it.day } }
    val currentChoose by rememberUpdatedState(choose)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gridScale = (maxWidth.value / 390f).coerceIn(1f, 1.12f)
        val rowPitch = ((if(labelGrid)61 else 49) * gridScale *
            (if(labelGrid)scaleText.coerceAtLeast(1f) else 1f)).dp
        Column(
            Modifier.fillMaxWidth().background(colors.page).pointerInput(month, previous, next) {
                var delta = 0f
                detectHorizontalDragGestures(
                    onDragStart = { delta = 0f },
                    onHorizontalDrag = { _, dx -> delta += dx },
                    onDragEnd = {
                        if (abs(delta) > 55.dp.toPx()) {
                            val target = if (delta > 0f) previous else next
                            if (target.supported()) currentChoose(target)
                        }
                    },
                )
            }.padding(start = 11.dp, end = 11.dp, top = 8.dp, bottom = 12.dp),
        ) {
            Row(Modifier.heightIn(min = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                if(showWeeks) Box(Modifier.width(21.dp),contentAlignment=Alignment.Center) {
                    Text("Wk",color=colors.secondary,fontSize=8.sp,lineHeight=11.sp)
                }
                (0..6).forEach { index ->
                    val weekday = start.plusDays(index.toLong()).dayOfWeek
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(weekday.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                            color = colors.secondary, fontSize = 11.sp, lineHeight = 15.sp)
                    }
                }
            }
            repeat(6) { row ->
                Row {
                    if(showWeeks) {
                        val monday = start.plusDays((row*7).toLong()).with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.MONDAY))
                        val week = monday.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR)
                        Box(Modifier.width(21.dp).heightIn(min=rowPitch)
                            .semantics { contentDescription="Week $week" },contentAlignment=Alignment.Center) {
                            Text(week.toString(),color=colors.secondary,fontSize=8.sp,lineHeight=11.sp)
                        }
                    }
                    repeat(7) { col ->
                        val date = start.plusDays((row * 7 + col).toLong())
                        val active = date == selected
                        val inMonth = YearMonth.from(date) == month
                        val entries = markers[date].orEmpty()
                        val dots = entries.map { it.category }.distinct().sortedBy { it.ordinal }.take(3)
                        val shape = RoundedCornerShape(11.dp)
                        Box(
                            Modifier.weight(1f).heightIn(min = rowPitch)
                                .selectable(active, enabled = date.supported(), role = Role.Button) { choose(date) }
                                .semantics {
                                    contentDescription = date.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, uuuu")) +
                                        (if (date == today) ", Today" else "") + ", " + summary(entries) +
                                        (if(labelGrid && entries.isNotEmpty())", first event: "+entries.first().title else "")
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                Modifier.padding(horizontal = 2.dp, vertical = 3.dp).widthIn(min = (40 * gridScale).dp)
                                    .then(if (active) Modifier.shadow(3.dp, shape).background(selectionBrush, shape) else Modifier)
                                    .padding(horizontal = 3.dp, vertical = (7 * gridScale).dp)
                                    .clearAndSetSemantics {},
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(date.dayOfMonth.toString(),
                                    color = if (active) Color.White else if (inMonth) colors.ink else colors.muted,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    fontSize = 13.5.sp, lineHeight = 17.sp,
                                )
                                if(labelGrid) {
                                    val first=entries.firstOrNull()
                                    if(first!=null) {
                                        Text(first.title,Modifier.fillMaxWidth(),color=if(active)Color.White else colors.ink,
                                            fontSize=calendarEventSp(9),lineHeight=calendarEventSp(12),
                                            maxLines=1,overflow=TextOverflow.Ellipsis,textAlign=TextAlign.Center)
                                        Row(horizontalArrangement=Arrangement.spacedBy(2.dp),verticalAlignment=Alignment.CenterVertically) {
                                            CalendarDot(categoryColor(first.category),4)
                                            val occurrenceCount=entries.distinctBy{it.sourceOccurrenceKey}.size
                                            if(occurrenceCount>1)Text("+${occurrenceCount-1}",fontSize=calendarEventSp(8),
                                                lineHeight=calendarEventSp(10),color=if(active)Color.White else colors.secondary)
                                        }
                                    } else Spacer(Modifier.height((18*scaleText.coerceAtLeast(1f)).dp))
                                } else Row(
                                    Modifier.height(9.dp), horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    dots.forEach { CalendarDot(categoryColor(it), 5) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    HorizontalDivider(color = colors.border)
}

@Composable
private fun CalendarDot(color: Color, size: Int) {
    Spacer(Modifier.size(size.dp).background(color, CircleShape))
}

@Composable
private fun EventCard(
    event: Entry,
    colors: HomeColors,
    enabled: Boolean,
    reserveFloatingSpace: Boolean,
    cardScale: Float,
    agenda: Boolean,
    onOpen: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    val prefs = LocalCalendarWorkspace.current
    val timeRange = event.start?.let { calendarTime(it, prefs.clock24) + " – " + calendarTime(requireNotNull(event.end), prefs.clock24) }
        ?: "All day"
    val minutes = event.start?.let { duration(requireNotNull(event.end) - it) }
    val notes = event.notes.lineSequence().firstOrNull().orEmpty()
    val details = listOf(event.category.label, event.zoneId?.let { "Locked: "+it.replace('_',' ') }.orEmpty(), notes).filter { it.isNotBlank() }.joinToString(" • ")
    val eventScale=calendarEventScale()
    val largeText = LocalDensity.current.fontScale*eventScale > 1.30f || eventScale>1f
    val cardHeight = (if (agenda) 49 + (cardScale - 1f) * 35f else 52 + (cardScale - 1f) * 30f)*eventScale.coerceAtLeast(1f)
    Row(
        Modifier.fillMaxWidth().padding(start = horizontalInset, end = horizontalInset, bottom = 8.dp)
            .shadow(1.dp, shape).clip(shape).background(colors.card).border(0.75.dp, colors.border, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onOpen)
            .heightIn(min = cardHeight.dp).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(if (largeText) 91.dp else 72.dp)) {
            Text(timeRange, color = colors.ink, fontWeight = FontWeight.Medium,
                fontSize = calendarEventSp(11), lineHeight = calendarEventSp(15))
            minutes?.let { Text(it, color = colors.secondary, fontSize = calendarEventSp(10), lineHeight = calendarEventSp(14)) }
        }
        Spacer(Modifier.padding(start = 7.dp, end = 9.dp).size(3.dp, 31.dp)
            .background(categoryColor(event.category), CircleShape))
        Column(Modifier.weight(1f).padding(end = if (reserveFloatingSpace) 36.dp else 0.dp)) {
            Text(event.title, color = colors.ink, fontSize = calendarEventSp(12.5), lineHeight = calendarEventSp(17),
                fontWeight = FontWeight.Medium, maxLines = if (largeText) 3 else 1,
                overflow = TextOverflow.Ellipsis)
            Text(details, color = colors.secondary, fontSize = calendarEventSp(10.5), lineHeight = calendarEventSp(15),
                maxLines = if (largeText) 2 else 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
