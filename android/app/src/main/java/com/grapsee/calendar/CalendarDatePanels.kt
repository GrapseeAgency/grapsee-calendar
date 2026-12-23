package com.grapsee.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as DateStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs

private data class DatePaper(
    val surface: Color, val panel: Color, val chip: Color, val rule: Color, val ink: Color, val secondary: Color,
    val blue: Color, val primary: Color, val tint: Color, val error: Color,
)
private val dateLight = DatePaper(Color(0xfffaf9f5), Color(0xfffbfaf6), Color(0xffefede7), Color(0xffdedad2),
    Color(0xff181917), Color(0xff62615b), Color(0xff2859b3), Color(0xff3263d6), Color(0xffe8edf9), Color(0xff9c333a))
private val dateDark = DatePaper(Color(0xff1d1f24), Color(0xff23262c), Color(0xff30343a), Color(0xff474a51),
    Color(0xfff4f2ed), Color(0xffc7c6c0), Color(0xffc2d3ff), Color(0xff376ade), Color(0xff293a5c), Color(0xffffaab0))
private val modalShape = RoundedCornerShape(14.dp)
private val cellShape = RoundedCornerShape(7.dp)
private val modalInset = 14.dp
private val fullDate = DateTimeFormatter.ofPattern("EEEE, MMM d, uuuu")
private val longDate = DateTimeFormatter.ofPattern("EEEE, MMMM d, uuuu")
private val briefDate = DateTimeFormatter.ofPattern("MMM d")
private val displayMonth = DateTimeFormatter.ofPattern("MMMM uuuu")
private val shortMonth = DateTimeFormatter.ofPattern("MMM uuuu")
private val twentyFour = DateTimeFormatter.ofPattern("HH:mm")
private val twelve = DateTimeFormatter.ofPattern("h:mm a")
private val firstSupportedMonth = YearMonth.of(1900, 1)
private val lastSupportedMonth = YearMonth.of(2100, 12)
private val panelDayLabel = DateTimeFormatter.ofPattern("EEEE, MMM d")
private fun Modifier.datePanelSurface(): Modifier = pointerInput(Unit) {
    // Keep blank paper non-dismissable while allowing its child controls to receive taps.
    awaitPointerEventScope { while (true) awaitPointerEvent() }
}
private fun LocalDate.canPick() = year in 1900..2100

private fun minToClock(value: Int, clock24: Boolean) =
    LocalTime.of(value / 60, value % 60).format(if (clock24) twentyFour else twelve)

private fun readableMins(value: Int): String = listOfNotNull(
    if (value / 60 > 0) "${value / 60}h" else null,
    if (value % 60 > 0 || value < 60) "${value % 60}m" else null,
).joinToString(" ")

@Composable
private fun DateLabel(value: String, color: Color, modifier: Modifier = Modifier, size: Int = 12,
    strong: Boolean = false, align: TextAlign? = null, maxLines: Int = Int.MAX_VALUE) {
    Text(value, modifier, color = color, fontSize = size.sp, lineHeight = (size + 4).sp,
        letterSpacing = 0.sp, fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal,
        textAlign = align, maxLines = maxLines,
        overflow = if (maxLines == 1) TextOverflow.Ellipsis else TextOverflow.Clip)
}

@Composable
private fun DateControl(value: String, paper: DatePaper, modifier: Modifier = Modifier,
    fill: Color = Color.Transparent, ink: Color = paper.ink, outline: Boolean = false,
    enabled: Boolean = true, strong: Boolean = false, paddingX: Dp = 9.dp, tap: () -> Unit) {
    Box(modifier.heightIn(min = 24.dp).clip(RoundedCornerShape(10.dp)).background(fill)
        .then(if (outline) Modifier.border(0.75.dp, paper.rule, RoundedCornerShape(10.dp)) else Modifier)
        .clickable(enabled = enabled, role = Role.Button, onClick = tap)
        .padding(horizontal = paddingX, vertical = 4.dp), contentAlignment = Alignment.Center) {
        DateLabel(value, if (enabled) ink else paper.secondary.copy(alpha = 0.55f), size = 11, strong = strong, align = TextAlign.Center)
    }
}

@Composable
private fun DateDialog(onClose: () -> Unit, bottom: Boolean, content: @Composable BoxWithConstraintsScope.() -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setDimAmount(0.18f) }
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.matchParentSize().clickable(
                indication = null, interactionSource = null,
                onClick = onClose,
            ).semantics { contentDescription = "Dismiss panel" })
            BoxWithConstraints(
                Modifier.align(if (bottom) Alignment.BottomCenter else Alignment.Center)
                    .fillMaxWidth().fillMaxHeight(),
                contentAlignment = if (bottom) Alignment.BottomCenter else Alignment.Center,
                content = content,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CalendarJumpPanel(
    selected: LocalDate, today: LocalDate, currentView: String, onClose: () -> Unit, onGo: (LocalDate) -> Unit,
) {
    val paper = if (calendarDarkTheme()) dateDark else dateLight
    val locale = Locale.getDefault()
    var staged by rememberSaveable(selected) { mutableStateOf(selected.toString()) }
    val picked = LocalDate.parse(staged)
    var customYear by rememberSaveable { mutableStateOf(false) }
    var keyYear by rememberSaveable { mutableStateOf(picked.year.toString()) }
    var issue by rememberSaveable { mutableStateOf<String?>(null) }
    fun stage(day: LocalDate) {
        if (!day.canPick()) return
        staged = day.toString()
        issue = null
    }
    fun choose(m: YearMonth, day: Int = LocalDate.parse(staged).dayOfMonth) = stage(m.atDay(day.coerceIn(1, m.lengthOfMonth())))
    fun saveCustomYear() {
        val entered = keyYear.toIntOrNull()
        if (entered == null || entered !in 1900..2100) {
            issue = "Enter a year from 1900 to 2100."
            return
        }
        choose(YearMonth.of(entered, picked.monthValue))
        customYear = false
    }
    fun commit() {
        if (customYear) {
            val entered = keyYear.toIntOrNull()
            if (entered == null || entered !in 1900..2100) {
                issue = "Enter a year from 1900 to 2100."
                return
            }
            val m = YearMonth.of(entered, picked.monthValue)
            onGo(m.atDay(picked.dayOfMonth.coerceAtMost(m.lengthOfMonth())))
        } else onGo(picked)
    }
    val tomorrow = today.plusDays(1)
    val monday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
    val nextMonth = today.plusMonths(1).withDayOfMonth(1)
    DateDialog(onClose, bottom = false) {
        val compact = maxHeight < 475.dp
        val conventional = maxWidth >= 355.dp && LocalDensity.current.fontScale <= 1.2f
        Column(
            Modifier.padding(horizontal = modalInset).widthIn(max = 490.dp).fillMaxWidth()
                .heightIn(max = (maxHeight - if (compact) 8.dp else 28.dp).coerceAtLeast(1.dp))
                .testTag("calendar-jump-panel").datePanelSurface().shadow(8.dp, modalShape).clip(modalShape).background(paper.surface),
        ) {
            Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(horizontal = modalInset),
                verticalAlignment = Alignment.CenterVertically) {
                DateControl("Cancel", paper, tap = onClose)
                Spacer(Modifier.weight(1f))
                DateControl("Today", paper, outline = true, enabled = today.canPick()) {
                    customYear = false
                    stage(today)
                }
                Spacer(Modifier.width(7.dp))
                DateControl("Go", paper, Modifier.testTag("jump-go"), fill = paper.primary, ink = Color.White,
                    strong = true, tap = ::commit)
            }
            HorizontalDivider(thickness = 0.75.dp, color = paper.rule)
            Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = modalInset, vertical = if (compact) 8.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 10.dp)) {
                DateLabel("Jump to Date", paper.ink, Modifier.semantics { heading() }, size = 16, strong = true)
                fun defaultYear() {
                    keyYear = picked.year.toString()
                    customYear = !customYear
                    issue = null
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FlowRow(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(if (conventional) 6.dp else 4.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        DateControl("Today (${today.format(briefDate)})", paper, Modifier.testTag("jump-today-shortcut"), outline = true,
                            enabled = today.canPick()) { customYear = false; stage(today) }
                        DateControl("Tomorrow (${tomorrow.format(briefDate)})", paper, Modifier.testTag("jump-tomorrow"), outline = true,
                            enabled = tomorrow.canPick()) { customYear = false; stage(tomorrow) }
                        DateControl("Next Monday (${monday.format(briefDate)})", paper, Modifier.testTag("jump-next-monday"), outline = true,
                            enabled = monday.canPick()) { customYear = false; stage(monday) }
                    }
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        DateControl("Next Month (${nextMonth.format(shortMonth)})", paper, Modifier.testTag("jump-next-month"), outline = true,
                            enabled = nextMonth.canPick()) { customYear = false; stage(nextMonth) }
                        DateControl("Custom Year", paper, Modifier.testTag("jump-custom-year-action"), outline = true, fill = if (customYear) paper.tint else Color.Transparent,
                            tap = ::defaultYear)
                    }
                }
                if (customYear) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        DateLabel("Year", paper.ink, strong = true)
                        DateNumeric(keyYear, { keyYear = normalizeDigits(it, 4); issue = null }, "Year", "jump-custom-year",
                            paper, Modifier.weight(1f).widthIn(max = 125.dp))
                        DateControl("Use year", paper, fill = paper.tint, ink = paper.blue, tap = ::saveCustomYear)
                    }
                }
                val month = YearMonth.from(picked)
                val rowHeight = if (compact) 21.dp else 25.dp
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (conventional) 8.dp else 4.dp)) {
                    DateWheel("Month", Month.of(picked.monthValue).getDisplayName(DateStyle.FULL, locale),
                        Modifier.weight(1f).testTag("jump-wheel-month"), paper, rowHeight,
                        value = { offset ->
                            val num = Math.floorMod(picked.monthValue - 1 + offset, 12) + 1
                            Month.of(num).getDisplayName(if (conventional) DateStyle.FULL else DateStyle.SHORT, locale)
                        },
                        move = { offset ->
                            val now = LocalDate.parse(staged)
                            choose(YearMonth.of(now.year, Math.floorMod(now.monthValue - 1 + offset, 12) + 1))
                        },
                    )
                    DateWheel("Day", picked.dayOfMonth.toString(), Modifier.weight(1f).testTag("jump-wheel-day"),
                        paper, rowHeight, value = { offset ->
                            (Math.floorMod(picked.dayOfMonth - 1 + offset, month.lengthOfMonth()) + 1).toString()
                        }, move = { offset ->
                            val now = LocalDate.parse(staged)
                            val currentMonth = YearMonth.from(now)
                            choose(currentMonth, Math.floorMod(now.dayOfMonth - 1 + offset, currentMonth.lengthOfMonth()) + 1)
                        })
                    DateWheel("Year", picked.year.toString(), Modifier.weight(1f).testTag("jump-wheel-year"),
                        paper, rowHeight, value = { offset ->
                            (picked.year + offset).takeIf { it in 1900..2100 }?.toString()
                        }, move = { offset ->
                            val now = LocalDate.parse(staged)
                            val year = (now.year + offset).coerceIn(1900, 2100)
                            choose(YearMonth.of(year, now.monthValue))
                        })
                }
                DateLabel(picked.format(fullDate), paper.ink,
                    Modifier.fillMaxWidth().testTag("jump-selected-date"), strong = true, align = TextAlign.Center)
                issue?.let { DateLabel(it, paper.error, size = 11) }
            }
            HorizontalDivider(thickness = 0.75.dp, color = paper.rule)
            Column(Modifier.fillMaxWidth().padding(horizontal = modalInset, vertical = if (compact) 6.dp else 11.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                DateControl("Go to Selected Date", paper, fill = paper.tint, ink = paper.blue, tap = ::commit)
                if (!compact) DateLabel("Current view: $currentView • ${selected.format(fullDate)}", paper.secondary, size = 10)
            }
        }
    }
}

@Composable
private fun DateWheel(label: String, selection: String, modifier: Modifier, paper: DatePaper, rowHeight: Dp,
    value: (Int) -> String?, move: (Int) -> Unit) {
    val currentMove by rememberUpdatedState(move)
    val fontScale = LocalDensity.current.fontScale
    val itemHeight = if (fontScale > 1.25f) rowHeight * 1.28f else rowHeight
    Column(modifier.clip(RoundedCornerShape(9.dp)).background(paper.panel)
        .border(0.75.dp, paper.rule, RoundedCornerShape(9.dp)).pointerInput(itemHeight) {
            var delta = 0f
            detectVerticalDragGestures(
                onDragStart = { delta = 0f },
                onVerticalDrag = { _, dy ->
                    delta += dy
                    val limit = itemHeight.toPx()
                    if (abs(delta) >= limit) {
                        val steps = (delta / limit).toInt()
                        currentMove(-steps)
                        delta -= steps * limit
                    }
                },
            )
        }.semantics {
            contentDescription = "$label picker"
            stateDescription = selection
            customActions = listOf(
                CustomAccessibilityAction("Previous $label") { currentMove(-1); true },
                CustomAccessibilityAction("Next $label") { currentMove(1); true },
            )
        }.padding(horizontal = 5.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        for (offset in -2..2) {
            val item = value(offset)
            Box(Modifier.fillMaxWidth().heightIn(min = itemHeight)
                .clip(cellShape).background(if (offset == 0) paper.tint else Color.Transparent)
                .then(if (item != null) Modifier.selectable(offset == 0, role = Role.Button) {
                    if (offset != 0) currentMove(offset)
                } else Modifier), contentAlignment = Alignment.Center) {
                if (item != null) DateLabel(item, paper.ink, size = if (fontScale > 1.25f) 12 else 14,
                    align = TextAlign.Center, maxLines = 1)
            }
        }
    }
}

private fun normalizeDigits(value: String, digits: Int) =
    value.mapNotNull { it.digitToIntOrNull()?.digitToChar() }.take(digits).joinToString("")

@Composable
private fun DateNumeric(value: String, set: (String) -> Unit, label: String, tag: String, paper: DatePaper,
    modifier: Modifier) {
    BasicTextField(value, set, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        cursorBrush = SolidColor(paper.blue),
        textStyle = TextStyle(color = paper.ink, fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.Center),
        modifier = modifier.heightIn(min = 27.dp).testTag(tag).semantics { contentDescription = label },
        decorationBox = { inner ->
            Box(Modifier.fillMaxWidth().clip(cellShape).background(paper.chip)
                .padding(horizontal = 4.dp, vertical = 5.dp), contentAlignment = Alignment.Center) { inner() }
        },
    )
}

@Composable
internal fun CalendarDateTimePanel(
    date: LocalDate, start: Int, end: Int, allDay: Boolean, selectEnd: Boolean, clock24: Boolean,
    startsSunday: Boolean, existing: List<Entry>, editingId: String?, onClose: () -> Unit,
    onDone: (LocalDate, Int, Int, Boolean) -> Unit,
) {
    val paper = if (calendarDarkTheme()) dateDark else dateLight
    val locale = Locale.getDefault()
    var selectedDate by rememberSaveable(date) { mutableStateOf(date.toString()) }
    var monthKey by rememberSaveable(date) { mutableStateOf(YearMonth.from(date).toString()) }
    val activeDate = LocalDate.parse(selectedDate)
    val month = YearMonth.parse(monthKey)
    var startDraft by rememberSaveable(start) { mutableIntStateOf(start.coerceIn(0, 1439)) }
    var endDraft by rememberSaveable(end) { mutableIntStateOf(end.coerceIn(0, 1439)) }
    var allDayDraft by rememberSaveable(allDay) { mutableStateOf(allDay) }
    var endTab by rememberSaveable(selectEnd) { mutableStateOf(selectEnd) }
    val initialTime = if (selectEnd) end else start
    var hourInput by rememberSaveable(initialTime, clock24) { mutableStateOf(timeHour(initialTime, clock24)) }
    var minuteInput by rememberSaveable(initialTime) { mutableStateOf(twoDigits(initialTime % 60)) }
    var pm by rememberSaveable(initialTime) { mutableStateOf(initialTime >= 12 * 60) }
    var issue by rememberSaveable { mutableStateOf<String?>(null) }
    fun loadVisibleTime(value: Int) {
        hourInput = timeHour(value, clock24)
        minuteInput = twoDigits(value % 60)
        pm = value >= 12 * 60
    }
    fun visibleMinute(): Int? {
        val h = hourInput.toIntOrNull()
        val m = minuteInput.toIntOrNull()
        if (h == null || m == null || h !in (if (clock24) 0..23 else 1..12) || m !in 0..59) return null
        return (if (clock24) h else h % 12 + if (pm) 12 else 0) * 60 + m
    }
    fun syncActive(): Boolean {
        if (allDayDraft) return true
        val moment = visibleMinute()
        if (moment == null) {
            issue = if (clock24) "Enter an hour from 0 to 23 and minutes from 0 to 59."
                else "Enter an hour from 1 to 12 and minutes from 0 to 59."
            return false
        }
        if (endTab) endDraft = moment else startDraft = moment
        return true
    }
    fun tab(ending: Boolean) {
        if (ending == endTab || !syncActive()) return
        endTab = ending
        issue = null
        loadVisibleTime(if (ending) endDraft else startDraft)
    }
    fun finish() {
        if (!syncActive()) return
        if (!allDayDraft && (endDraft <= startDraft || startDraft >= 1439)) {
            issue = "End time must be later on the same date. Overnight events aren’t supported."
            return
        }
        onDone(activeDate, startDraft, endDraft, allDayDraft)
    }
    fun useInterval(begin: Int, duration: Int) {
        if (begin !in 0..1438 || duration < 1 || begin + duration > 1439) {
            issue = "This would end after midnight. Choose an earlier start or shorter duration."
            return
        }
        startDraft = begin
        endDraft = begin + duration
        issue = null
        loadVisibleTime(if (endTab) endDraft else startDraft)
    }
    fun setDuration(duration: Int) {
        if (syncActive()) useInterval(startDraft, duration)
    }
    fun morning() {
        if (syncActive()) useInterval(9 * 60, (endDraft - startDraft).takeIf { it > 0 } ?: 60)
    }
    fun nextFree() {
        if (!syncActive()) return
        val duration = (endDraft - startDraft).takeIf { it > 0 } ?: 60
        val occupied = calendarDatePanelOccupancy(existing, activeDate, editingId)
        val candidate = findCalendarDatePanelSlot(startDraft, duration, occupied)
        if (candidate == null) issue = "No remaining free slot of ${readableMins(duration)} on this date."
        else useInterval(candidate, duration)
    }
    DateDialog(onClose, bottom = true) {
        val compact = maxHeight < 544.dp
        val stackedTime = maxWidth < 345.dp || LocalDensity.current.fontScale > 1.23f
        val strip = if (compact) 7.dp else 10.dp
        val sheetHeight = if (compact) maxHeight else 514.dp
        val sheetShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(max = sheetHeight.coerceAtLeast(1.dp))
                .testTag("calendar-date-time-panel").datePanelSurface().shadow(7.dp, sheetShape).clip(sheetShape)
                .background(paper.surface).imePadding(),
        ) {
            Box(Modifier.fillMaxWidth().height(if (compact) 6.dp else 12.dp), contentAlignment = Alignment.Center) {
                Spacer(Modifier.size(32.dp, 3.5.dp).background(paper.rule, CircleShape))
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 39.dp).padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    DateControl("Cancel", paper, ink = paper.secondary, tap = onClose)
                }
                DateLabel("Select Date & Time", paper.ink, Modifier.weight(2.5f).semantics { heading() },
                    size = 16, strong = true, align = TextAlign.Center)
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    DateControl("Done", paper, Modifier.testTag("date-time-done"), ink = paper.blue, strong = true, tap = ::finish)
                }
            }
            HorizontalDivider(thickness = 0.75.dp, color = paper.rule)
            Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = modalInset, vertical = strip)) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(paper.panel)
                    .border(0.75.dp, paper.rule, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 42.dp), verticalAlignment = Alignment.CenterVertically) {
                        DateLabel("All-day", paper.ink, Modifier.weight(1f), strong = true)
                        DatePanelSwitch(allDayDraft, paper) { enabled ->
                            if (enabled) syncActive()
                            allDayDraft = enabled
                            issue = null
                        }
                    }
                    HorizontalDivider(thickness = 0.75.dp, color = paper.rule)
                    if (!allDayDraft) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(cellShape).background(paper.chip)
                            .padding(2.dp).selectableGroup()) {
                            DateSegment("Starts", !endTab, paper, Modifier.weight(1f).testTag("date-time-starts")) { tab(false) }
                            DateSegment("Ends", endTab, paper, Modifier.weight(1f).testTag("date-time-ends")) { tab(true) }
                        }
                        HorizontalDivider(thickness = 0.75.dp, color = paper.rule)
                    }
                    Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                        DateLabel(month.format(displayMonth), paper.ink, Modifier.weight(1f), strong = true)
                        DateControl("‹", paper, Modifier.semantics { contentDescription = "Previous month" },
                            ink = paper.secondary, enabled = month > firstSupportedMonth) {
                            monthKey = month.minusMonths(1).toString()
                        }
                        DateControl("›", paper, Modifier.semantics { contentDescription = "Next month" },
                            ink = paper.secondary, enabled = month < lastSupportedMonth) {
                            monthKey = month.plusMonths(1).toString()
                        }
                    }
                    DatePanelGrid(month, activeDate, startsSunday, paper, locale) { day ->
                        selectedDate = day.toString()
                        if (YearMonth.from(day) != month) monthKey = YearMonth.from(day).toString()
                        issue = null
                    }
                    if (!allDayDraft) {
                        Spacer(Modifier.height(4.dp))
                        HorizontalDivider(thickness = 0.75.dp, color = paper.rule)
                        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            if (stackedTime) DateLabel(if (endTab) "End Time" else "Start Time", paper.ink, strong = true)
                            Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                if (!stackedTime) DateLabel(if (endTab) "End Time" else "Start Time", paper.ink,
                                    Modifier.weight(1f), strong = true) else Spacer(Modifier.weight(1f))
                                DateNumeric(hourInput, { hourInput = normalizeDigits(it, 2); issue = null },
                                    "Hour", "date-time-hour", paper, Modifier.width(36.dp))
                                DateLabel(":", paper.ink)
                                DateNumeric(minuteInput, { minuteInput = normalizeDigits(it, 2); issue = null },
                                    "Minute", "date-time-minute", paper, Modifier.width(36.dp))
                                if (!clock24) {
                                    Row(Modifier.clip(cellShape).background(paper.chip).padding(2.dp).selectableGroup()) {
                                        DateSegment("AM", !pm, paper, Modifier.testTag("date-time-am")) { pm = false; issue = null }
                                        DateSegment("PM", pm, paper, Modifier.testTag("date-time-pm")) { pm = true; issue = null }
                                    }
                                }
                            }
                        }
                        HorizontalDivider(thickness = 0.75.dp, color = paper.rule)
                        val other = if (endTab) startDraft else endDraft
                        val duration = visibleMinute()?.let { active ->
                            if (endTab) active - startDraft else endDraft - active
                        } ?: 0
                        Row(Modifier.fillMaxWidth().heightIn(min = 36.dp).testTag("date-time-other-time")
                            .clickable(role = Role.Button) { tab(!endTab) }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            DateLabel(if (endTab) "Start Time" else "End Time", paper.ink, strong = true, size = 12)
                            DateLabel("${activeDate.format(panelDayLabel)} • ${minToClock(other, clock24)}" +
                                (if (duration > 0) " (${readableMins(duration)})" else ""), paper.secondary,
                                Modifier.weight(1f), size = 11, align = TextAlign.End)
                        }
                    } else Spacer(Modifier.height(7.dp))
                }
                if (!allDayDraft && compact) DateTimeShortcuts(paper, clock24,
                    Modifier.padding(top = 6.dp), ::setDuration, ::nextFree, ::morning)
            }
            issue?.let {
                DateLabel(it, paper.error, Modifier.fillMaxWidth().padding(horizontal = modalInset, vertical = 4.dp),
                    size = 11)
            }
            if (!allDayDraft && !compact) {
                HorizontalDivider(thickness = 0.75.dp, color = paper.rule)
                DateTimeShortcuts(paper, clock24,
                    Modifier.padding(horizontal = modalInset, vertical = 8.dp),
                    ::setDuration, ::nextFree, ::morning)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DateTimeShortcuts(paper: DatePaper, clock24: Boolean, modifier: Modifier,
    setDuration: (Int) -> Unit, nextFree: () -> Unit, morning: () -> Unit) {
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        listOf("+30m" to 30, "+1h" to 60, "+1.5h" to 90, "+2h" to 120).forEach { (label, duration) ->
            DateControl(label, paper, Modifier.testTag("date-time-duration-$duration"),
                fill = paper.chip, paddingX = 6.dp) { setDuration(duration) }
        }
        DateControl("Next Free Slot", paper, Modifier.testTag("date-time-next-free"),
            fill = paper.chip, paddingX = 6.dp, tap = nextFree)
        DateControl("Morning (${minToClock(540, clock24)})", paper, Modifier.testTag("date-time-morning"),
            fill = paper.chip, paddingX = 6.dp, tap = morning)
    }
}

private fun twoDigits(value: Int) = "%02d".format(Locale.ROOT, value)
private fun timeHour(time: Int, clock24: Boolean): String {
    val hour = time.coerceIn(0, 1439) / 60
    return if (clock24) twoDigits(hour) else (hour % 12).let { if (it == 0) 12 else it }.toString()
}

private fun calendarDatePanelOccupancy(existing: List<Entry>, date: LocalDate, editingId: String?): List<Entry> {
    val others = existing.filterNot { it.id == editingId }
    val stored = others.filter { it.occurrenceDay == null }
    val expanded = occurrencesBetween(stored, date, date)
    val supplied = others.filter { it.occurrenceDay == date }
    return (expanded + supplied).distinctBy { it.occurrenceKey }
}

/** Events have no free/busy override; conservatively treat local all-day records as occupied. */
internal fun findCalendarDatePanelSlot(after: Int, duration: Int, occupied: List<Entry>): Int? {
    if (after !in 0..1439 || duration !in 1..1439 || occupied.any { it.start == null }) return null
    var at = (after / 15 + 1) * 15
    val sorted = occupied.sortedBy { it.start }
    while (at + duration <= 1439) {
        val conflicts = sorted.filter { requireNotNull(it.start) < at + duration && requireNotNull(it.end) > at }
        if (conflicts.isEmpty()) return at
        val through = conflicts.maxOf { requireNotNull(it.end) }
        at = ((through + 14) / 15) * 15
    }
    return null
}

@Composable
private fun DatePanelSwitch(checked: Boolean, paper: DatePaper, tap: (Boolean) -> Unit) {
    Box(Modifier.size(48.dp, 40.dp).toggleable(checked, role = Role.Switch, onValueChange = tap)
        .testTag("date-time-all-day").semantics { contentDescription = "All-day" },
        contentAlignment = Alignment.CenterEnd) {
        Box(Modifier.size(41.dp, 24.dp).background(if (checked) paper.primary else paper.rule, CircleShape)
            .padding(2.dp), contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart) {
            Spacer(Modifier.size(20.dp).shadow(1.dp, CircleShape).background(Color.White, CircleShape))
        }
    }
}

@Composable
private fun DateSegment(label: String, active: Boolean, paper: DatePaper, modifier: Modifier, tap: () -> Unit) {
    Box(modifier.heightIn(min = 22.dp).clip(cellShape).background(if (active) paper.tint else Color.Transparent)
        .selectable(active, role = Role.Tab, onClick = tap).padding(horizontal = 7.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center) {
        DateLabel(label, if (active) paper.blue else paper.ink, size = 12, strong = active, align = TextAlign.Center)
    }
}

@Composable
private fun DatePanelGrid(month: YearMonth, active: LocalDate, sunday: Boolean, paper: DatePaper,
    locale: Locale, choose: (LocalDate) -> Unit) {
    val first = month.atDay(1)
    val offset = if (sunday) first.dayOfWeek.value % 7 else first.dayOfWeek.value - 1
    val head = first.minusDays(offset.toLong())
    val doubleText = LocalDensity.current.fontScale > 1.23f
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 21.dp)) {
            for (i in 0..6) {
                val day = DayOfWeek.of(if (sunday) (i + 6) % 7 + 1 else i + 1)
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    DateLabel(day.getDisplayName(DateStyle.NARROW, locale), paper.secondary,
                        size = 10, align = TextAlign.Center, maxLines = 1)
                }
            }
        }
        for (row in 0..5) {
            Row(Modifier.fillMaxWidth()) {
                for (col in 0..6) {
                    val candidate = head.plusDays((row * 7L + col))
                    val selected = candidate == active
                    Box(
                        Modifier.weight(1f).heightIn(min = if (doubleText) 32.dp else 26.5.dp)
                            .selectable(selected, enabled = candidate.canPick(), role = Role.Button) { choose(candidate) }
                            .testTag("date-time-day-$candidate")
                            .semantics { contentDescription = candidate.format(longDate) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.sizeIn(minWidth = 27.dp, minHeight = 24.dp)
                            .padding(horizontal = 2.dp, vertical = 1.dp).clip(cellShape)
                            .background(if (selected) paper.primary else Color.Transparent),
                            contentAlignment = Alignment.Center) {
                            DateLabel(candidate.dayOfMonth.toString(), when {
                                selected -> Color.White
                                candidate.month == month.month -> paper.ink
                                else -> paper.secondary
                            }, size = 12, strong = selected, align = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}
