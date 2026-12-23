package com.grapsee.calendar

import android.app.DatePickerDialog
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.launch

private enum class CalendarMode(val label: String) {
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
private val LAST_AGENDA_DAY = LocalDate.of(2100, 12, 31)
private fun categoryColor(category: EventCategory): Color = when (category) {
    EventCategory.GENERAL -> Color(0xff92928f)
    EventCategory.WORK -> Color(0xff7292d5)
    EventCategory.PERSONAL -> Color(0xff7fb697)
    EventCategory.FOCUS -> Color(0xffa98dcb)
}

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
    return eventCount(entries.size) +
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
) {
    val colors = if (isSystemInDarkTheme()) darkHome else lightHome
    val context = LocalContext.current
    var mode by rememberSaveable { mutableStateOf(CalendarMode.MONTH) }
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var hiddenCategories by rememberSaveable { mutableIntStateOf(0) }
    val visible = remember(entries, hiddenCategories) {
        entries.filter { hiddenCategories and (1 shl it.category.ordinal) == 0 }
    }
    val period = when (mode) {
        CalendarMode.MONTH, CalendarMode.DAY -> day..day
        CalendarMode.AGENDA -> day..LAST_AGENDA_DAY
        CalendarMode.THREE_DAY -> day..day.plusDays(2)
        CalendarMode.WEEK -> day.sunday()..day.sunday().plusDays(6)
        CalendarMode.YEAR -> day.withDayOfYear(1)..LocalDate.of(day.year, 12, 31)
    }
    val dayEvents = remember(visible, period, mode) {
        val filtered = visible.filter { it.day in period }
        if (mode == CalendarMode.AGENDA) filtered.sortedWith(Entry.order) else filtered
    }
    val groups = remember(dayEvents, mode) {
        if (mode == CalendarMode.YEAR) emptyMap() else dayEvents.groupBy { it.day }
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    fun rewindAgenda() {
        if (mode == CalendarMode.AGENDA) scope.launch { listState.scrollToItem(0) }
    }
    LaunchedEffect(day, mode) { listState.scrollToItem(0) }
    val previous = moveBy(day, mode, -1)
    val next = moveBy(day, mode, 1)
    fun openPicker() {
        val picker = DatePickerDialog(
            context,
            { _, year, m, date ->
                LocalDate.of(year, m + 1, date).takeIf { it.supported() }?.let {
                    onChooseDay(it)
                    rewindAgenda()
                }
            },
            day.year, day.monthValue - 1, day.dayOfMonth,
        )
        fun millis(y: Int, m: Int, d: Int): Long = java.util.Calendar.getInstance().apply {
            clear()
            set(y, m, d, 12, 0, 0)
        }.timeInMillis
        picker.datePicker.minDate = millis(1900, java.util.Calendar.JANUARY, 1)
        picker.datePicker.maxDate = millis(2100, java.util.Calendar.DECEMBER, 31)
        picker.show()
    }
    ProvideTextStyle(LocalTextStyle.current.copy(letterSpacing = 0.sp)) {
        Column(
            Modifier.fillMaxSize().background(colors.page).windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = horizontalInset, end = 8.dp, top = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f).heightIn(min = 48.dp)
                        .clickable(role = Role.Button) { openPicker() }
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
                            CalendarMode.YEAR -> day.year.toString()
                            else -> day.format(monthFormat)
                        },
                        Modifier.weight(1f, fill = false), fontSize = 18.5.sp, lineHeight = 23.sp, letterSpacing = (-0.38).sp,
                        color = colors.ink, fontWeight = FontWeight.SemiBold,
                        maxLines = if (LocalDensity.current.fontScale > 1.25f) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(5.dp))
                    Glyph(CalendarGlyph.CHEVRON, colors.secondary, Modifier.size(12.dp))
                }
                IconButton(onClick = { query = ""; dialog = "search" },
                    modifier = Modifier.width(39.dp).height(48.dp).semantics { contentDescription = "Search events" }) {
                    Glyph(CalendarGlyph.SEARCH, colors.ink, Modifier.size(19.dp))
                }
                IconButton(onClick = { dialog = "calendars" },
                    modifier = Modifier.width(39.dp).height(48.dp).semantics { contentDescription = "Filter calendars" }) {
                    Glyph(CalendarGlyph.LAYERS, if (hiddenCategories == 0) colors.ink else colors.todayInk, Modifier.size(20.dp))
                }
                IconButton(onClick = { dialog = "about" },
                    modifier = Modifier.width(39.dp).height(48.dp).semantics { contentDescription = "About Grapsee Calendar" }) {
                    Box(Modifier.size(25.dp).background(colors.avatarSurface, CircleShape), contentAlignment = Alignment.Center) {
                        Glyph(CalendarGlyph.PROFILE, colors.avatarInk, Modifier.size(17.dp))
                    }
                }
            }
            Box(
                Modifier.padding(start = horizontalInset)
                    .heightIn(min = 37.dp).clickable(role = Role.Button) {
                        onToday()
                        rewindAgenda()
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
                            .selectable(selectedMode, role = Role.Tab) { mode = candidate }
                            .then(if (candidate == CalendarMode.AGENDA) Modifier.testTag("agenda-tab") else Modifier),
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
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(colors.agenda)) {
                val cardScale = (maxWidth.value / 390f).coerceIn(1f, 1.12f)
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize()
                        .then(if (mode == CalendarMode.AGENDA) Modifier.testTag("agenda-list") else Modifier),
                ) {
                    if (mode == CalendarMode.MONTH) item {
                        MonthPlate(day, today, visible, colors, onChooseDay, previous, next)
                    }
                    if (mode == CalendarMode.YEAR) item {
                        Column(Modifier.fillMaxWidth().padding(horizontal = horizontalInset, vertical = 12.dp)) {
                            (1..12).chunked(3).forEach { months ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    months.forEach { number ->
                                        val target = LocalDate.of(day.year, number, 1)
                                        OutlinedButton(
                                            onClick = { onChooseDay(target); mode = CalendarMode.MONTH },
                                            modifier = Modifier.weight(1f),
                                        ) { Text(target.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())) }
                                    }
                                }
                            }
                        }
                    }
                    if (mode != CalendarMode.MONTH && mode != CalendarMode.YEAR && mode != CalendarMode.AGENDA) item {
                        Row(Modifier.fillMaxWidth().background(colors.page).padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { onChooseDay(previous) }, enabled = previous.supported()) { Text("‹ Previous") }
                            TextButton(onClick = { onChooseDay(next) }, enabled = next.supported()) { Text("Next ›") }
                        }
                    }
                    if (mode != CalendarMode.AGENDA) item {
                        val headline = when (mode) {
                            CalendarMode.MONTH, CalendarMode.DAY -> day.format(dateFormat) + (if (day == today) " • Today" else "")
                            CalendarMode.AGENDA -> mode.label
                            CalendarMode.THREE_DAY, CalendarMode.WEEK -> period.start.format(DateTimeFormatter.ofPattern("MMM d")) +
                                " – " + period.endInclusive.format(DateTimeFormatter.ofPattern("MMM d"))
                            CalendarMode.YEAR -> "Year overview"
                        }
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
                    if (!ready || (dayEvents.isEmpty() && mode != CalendarMode.YEAR)) item {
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
                            AgendaHeading(date, day.year, today, eventsOnDate.size, first = index == 0, colors = colors)
                        }
                        if (mode != CalendarMode.AGENDA && mode != CalendarMode.MONTH && mode != CalendarMode.DAY) item {
                            Text(date.format(dateFormat), Modifier.padding(start = horizontalInset, top = 7.dp, bottom = 8.dp)
                                .semantics { heading() }, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.secondary)
                        }
                        items(eventsOnDate, key = { it.id }) { event ->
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
                        if (mode == CalendarMode.AGENDA) "Add event to Agenda…"
                        else "Add event for ${day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())}…",
                        color = colors.secondary, fontSize = 12.sp, lineHeight = 16.sp,
                    )
                }
            }
        }
    }
    when (dialog) {
        "calendars" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("Calendars") },
            text = {
                Column {
                    EventCategory.entries.forEach { category ->
                        val bit = 1 shl category.ordinal
                        val visibleCalendar = hiddenCategories and bit == 0
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .toggleable(visibleCalendar, role = Role.Checkbox,
                                    onValueChange = { hiddenCategories = hiddenCategories xor bit }),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CalendarDot(categoryColor(category), 8)
                            Text(category.label, Modifier.weight(1f).padding(start = 10.dp))
                            Checkbox(checked = visibleCalendar, onCheckedChange = null)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text("Done") } },
        )
        "search" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("Search events") },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    OutlinedTextField(query, { query = it }, label = { Text("Title") }, singleLine = true)
                    val term = query.trim()
                    val found = if (term.isEmpty()) emptyList() else visible.filter {
                        it.title.contains(term, ignoreCase = true)
                    }
                    if (term.isNotEmpty() && found.isEmpty())
                        Text("No matching events", Modifier.padding(top = 12.dp))
                    if (found.isNotEmpty())
                        LazyColumn(Modifier.heightIn(max = 240.dp)) {
                            items(found, key = { it.id }) { result ->
                                Column(Modifier.fillMaxWidth().clickable(role = Role.Button) {
                                    dialog = null
                                    onChooseDay(result.day)
                                    onOpen(result)
                                }.padding(vertical = 8.dp)) {
                                    Text(result.title)
                                    Text(result.day.format(dateFormat), fontSize = 12.sp)
                                }
                            }
                        }
                }
            },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text("Close") } },
        )
        "about" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("Grapsee Calendar") },
            text = { Text("Events are stored in this app and do not sync to Grapsee.") },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text("Done") } },
        )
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
    val start = month.atDay(1).sunday()
    val markers = remember(visible) { visible.groupBy { it.day } }
    val currentChoose by rememberUpdatedState(choose)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gridScale = (maxWidth.value / 390f).coerceIn(1f, 1.12f)
        val rowPitch = (49 * gridScale).dp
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
                (0..6).forEach { index ->
                    val weekday = DayOfWeek.of(if (index == 0) 7 else index)
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(weekday.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                            color = colors.secondary, fontSize = 11.sp, lineHeight = 15.sp)
                    }
                }
            }
            repeat(6) { row ->
                Row {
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
                                        (if (date == today) ", Today" else "") + ", " + summary(entries)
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
                                Row(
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
    val timeRange = event.start?.let { displayClock(it) + " – " + displayClock(requireNotNull(event.end)) }
        ?: "All day"
    val minutes = event.start?.let { duration(requireNotNull(event.end) - it) }
    val notes = event.notes.lineSequence().firstOrNull().orEmpty()
    val details = listOf(event.category.label, notes).filter { it.isNotBlank() }.joinToString(" • ")
    val largeText = LocalDensity.current.fontScale > 1.30f
    val cardHeight = if (agenda) 49 + (cardScale - 1f) * 35f else 52 + (cardScale - 1f) * 30f
    Row(
        Modifier.fillMaxWidth().padding(start = horizontalInset, end = horizontalInset, bottom = 8.dp)
            .shadow(1.dp, shape).clip(shape).background(colors.card).border(0.75.dp, colors.border, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onOpen)
            .heightIn(min = cardHeight.dp).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(if (largeText) 91.dp else 72.dp)) {
            Text(timeRange, color = colors.ink, fontWeight = FontWeight.Medium,
                fontSize = 11.sp, lineHeight = 15.sp)
            minutes?.let { Text(it, color = colors.secondary, fontSize = 10.sp, lineHeight = 14.sp) }
        }
        Spacer(Modifier.padding(start = 7.dp, end = 9.dp).size(3.dp, 31.dp)
            .background(categoryColor(event.category), CircleShape))
        Column(Modifier.weight(1f).padding(end = if (reserveFloatingSpace) 36.dp else 0.dp)) {
            Text(event.title, color = colors.ink, fontSize = 12.5.sp, lineHeight = 17.sp,
                fontWeight = FontWeight.Medium, maxLines = if (largeText) 3 else 1,
                overflow = TextOverflow.Ellipsis)
            Text(details, color = colors.secondary, fontSize = 10.5.sp, lineHeight = 15.sp,
                maxLines = if (largeText) 2 else 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
