package com.grapsee.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

private val weekColumns = listOf(DayOfWeek.SUNDAY) + DayOfWeek.values().take(6)

@Composable
internal fun CalendarYear(
    day: LocalDate,
    entries: List<Entry>,
    onChooseMonth: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val year = day.year
    val locale = Locale.getDefault()
    val dark = calendarDarkTheme()
    val paper = if (dark) Color(0xff17191d) else Color(0xfffaf9f4)
    val ink = if (dark) Color(0xfff2f1ec) else Color(0xff161714)
    val muted = if (dark) Color(0xffc5c4bd) else Color(0xff5d5a53)
    val border = if (dark) Color(0xff40434a) else Color(0xffddd9d1)
    val count = remember(entries, year) { entries.filter { it.day.year == year }.distinctBy { it.sourceOccurrenceKey }.size }
    val byDay = remember(entries, year) {
        entries.asSequence().filter { it.day.year == year }.groupBy { it.day }
    }
    val totals = remember(byDay) { byDay.values.flatten().distinctBy { it.day.monthValue to it.sourceOccurrenceKey }.groupingBy { it.day.monthValue }.eachCount() }
    val sunday = LocalCalendarWorkspace.current.startOnSunday
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier.fillMaxWidth().background(paper).testTag("calendar-year")) {
        val columns = when {
            maxWidth < 300.dp || fontScale >= 1.75f -> 1
            maxWidth < 360.dp || fontScale >= 1.25f -> 2
            else -> 3
        }
        val scale = (maxWidth.value / 390f).coerceIn(0.93f, 1.18f)
        val dayRowHeight = (16.8f * scale * fontScale.coerceAtLeast(1f)).dp
        val daySymbol = (if (sunday) weekColumns else DayOfWeek.values().toList()).map { it.getDisplayName(TextStyle.NARROW_STANDALONE, locale) }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Column(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, top = 15.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(15.dp),
            ) {
                (1..12).toList().chunked(columns).forEach { months ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        months.forEach { number ->
                            val month = YearMonth.of(year, number)
                            val monthLong = month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale)
                            val monthShort = month.month.getDisplayName(TextStyle.SHORT_STANDALONE, locale)
                            val monthEvents = totals[number] ?: 0
                            Column(
                                Modifier.weight(1f).testTag("year-month-$number")
                                    .clickable(role = Role.Button) {
                                        onChooseMonth(if (day.monthValue == number) day else month.atDay(1))
                                    }.semantics {
                                        contentDescription = "$monthLong $year, $monthEvents " +
                                            if (monthEvents == 1) "event" else "events"
                                    },
                            ) {
                                Text(
                                    if (number <= 3 || columns == 1) monthLong else monthShort,
                                    fontSize = 13.5.sp, letterSpacing = 0.sp, lineHeight = 18.sp,
                                    fontWeight = FontWeight.SemiBold, color = ink,
                                )
                                Row(Modifier.fillMaxWidth().height(dayRowHeight), verticalAlignment = Alignment.CenterVertically) {
                                    daySymbol.forEach { label ->
                                        Text(label, Modifier.weight(1f), color = muted, fontSize = 10.sp,
                                            letterSpacing = 0.sp, textAlign = TextAlign.Center)
                                    }
                                }
                                val emptyStart = if (sunday) month.atDay(1).dayOfWeek.value % 7 else month.atDay(1).dayOfWeek.value - 1
                                val rowCount = (emptyStart + month.lengthOfMonth() + 6) / 7
                                repeat(rowCount) { row ->
                                    Row(Modifier.fillMaxWidth().height(dayRowHeight)) {
                                        repeat(7) { column ->
                                            val n = row * 7 + column - emptyStart + 1
                                            val date = if (n in 1..month.lengthOfMonth()) month.atDay(n) else null
                                            val selected = date == day
                                            val dots = date?.let { byDay[it] }.orEmpty().map { it.category }.distinct().take(3)
                                            Box(
                                                Modifier.weight(1f).fillMaxHeight(),
                                                contentAlignment = Alignment.TopCenter,
                                            ) {
                                                if (date != null) {
                                                    Box(
                                                        Modifier.padding(top = 0.6.dp)
                                                            .height((14f * scale * fontScale.coerceAtLeast(1f)).dp)
                                                            .fillMaxWidth()
                                                            .padding(horizontal = 0.6.dp)
                                                            .then(if (selected) Modifier.background(Color(0xff426ed1), RoundedCornerShape(3.5.dp)) else Modifier),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Text(
                                                            n.toString(),
                                                            color = if (selected) Color.White else ink,
                                                            fontSize = 10.2.sp, lineHeight = 12.sp, letterSpacing = 0.sp,
                                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                            maxLines = 1,
                                                        )
                                                    }
                                                    if (dots.isNotEmpty() && !selected) Row(
                                                        Modifier.align(Alignment.BottomCenter).padding(bottom = 0.3.dp),
                                                        horizontalArrangement = Arrangement.spacedBy(0.5.dp),
                                                    ) {
                                                        dots.forEach { category ->
                                                            Spacer(Modifier.size(2.dp).background(yearDot(category), CircleShape))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            HorizontalDivider(color = border, thickness = 0.65.dp)
            val countText = NumberFormat.getIntegerInstance(locale).format(count)
            Text(
                "Tap a month to open grid • $countText ${if (count == 1) "event" else "events"} in $year",
                Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 14.dp),
                color = muted, fontSize = calendarEventSp(11), letterSpacing = 0.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable private fun yearDot(category: EventCategory): Color = calendarCategoryAccent(category,when (category) {
    EventCategory.GENERAL -> Color(0xffaaa4a0)
    EventCategory.WORK -> Color(0xff98a9dc)
    EventCategory.PERSONAL -> Color(0xffa6cabb)
    EventCategory.FOCUS -> Color(0xffc2add8)
})
