package com.grapsee.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class MenuMode(
    val mode: CalendarMode,
    val title: String,
    val detail: String,
    val glyph: TactileGlyph,
)

private val tactileModes = listOf(
    MenuMode(CalendarMode.MONTH, "Month View", "Calendar grid with event dots", TactileGlyph.Calendar),
    MenuMode(CalendarMode.AGENDA, "Agenda View", "Chronological list of your events", TactileGlyph.Layers),
    MenuMode(CalendarMode.DAY, "Day Timeline", "24-hour schedule for one date", TactileGlyph.Clock),
    MenuMode(CalendarMode.THREE_DAY, "3-Day View", "Three days shown next to each other", TactileGlyph.Layers),
    MenuMode(CalendarMode.WEEK, "Week View", "Seven-day calendar grid", TactileGlyph.Calendar),
    MenuMode(CalendarMode.YEAR, "Year Overview", "A grid of all twelve months", TactileGlyph.Calendar),
)
private val switchKeys = listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six)

@Composable
internal fun CalendarViewMenu(
    current: CalendarMode, showWeeks: Boolean, onMode: (CalendarMode) -> Unit,
    onWeeks: (Boolean) -> Unit, onDismiss: () -> Unit,
) {
    val smallText = LocalDensity.current.fontScale <= 1.2f
    val screenHeight = LocalConfiguration.current.screenHeightDp
    val listHeight = (screenHeight - 196).coerceIn(85, 398).dp
    val focus = remember { FocusRequester() }
    TactileModal(onDismissRequest = onDismiss, modifier = Modifier.testTag("calendar-view-menu"), maxWidth = 320.dp) {
        Column(
            Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { key ->
                if (key.type != KeyEventType.KeyDown || !key.isCtrlPressed) return@onPreviewKeyEvent false
                val index = switchKeys.indexOf(key.key)
                if (index < 0) false else { onMode(tactileModes[index].mode); true }
            }.focusable(),
        ) {
            TactileHeader("Switch Calendar View")
            Spacer(Modifier.height(9.dp))
            Column(Modifier.fillMaxWidth().heightIn(max = listHeight).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                tactileModes.forEachIndexed { index, item ->
                    val active = current == item.mode
                    TactileOption(item.title,
                        item.detail + if (smallText) " • Ctrl+${index + 1}" else "",
                        glyph = item.glyph, cue = if (active) TactileCue.Check else TactileCue.None,
                        selected = active, modifier = Modifier.testTag("calendar-menu-${item.mode.name}")) {
                        onMode(item.mode)
                    }
                }
                val colors = MaterialTheme.colorScheme
                val shape = RoundedCornerShape(9.dp)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape)
                        .background(colors.surface).border(0.75.dp, colors.outlineVariant, shape)
                        .toggleable(value = showWeeks, role = Role.Checkbox, onValueChange = onWeeks)
                        .testTag("calendar-menu-week-numbers").padding(horizontal = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = showWeeks, onCheckedChange = null)
                    Spacer(Modifier.width(7.dp))
                    Text("Show week numbers", color = colors.onSurface, fontSize = 12.sp, lineHeight = 16.sp)
                }
                Text("Sync across devices unavailable", color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp), fontSize = 10.5.sp, lineHeight = 14.sp)
            }
            TactileFooter(dismiss = { TactileAction("Cancel", onDismiss) })
        }
        LaunchedEffect(Unit) { focus.requestFocus() }
    }
}
