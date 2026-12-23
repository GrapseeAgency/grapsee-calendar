package com.grapsee.calendar

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Compose projection of the very same tokens used by Home, full screens and app-owned sheets. */
internal class CalendarSurfaceColors(private val p: CalendarSurfacePalette) {
    val dark get() = p.dark
    val page get() = Color(p.page)
    val agenda get() = Color(p.agenda)
    val card get() = Color(p.card)
    val border get() = Color(p.border)
    val segment get() = Color(p.segment)
    val addField get() = Color(p.addField)
    val avatarSurface get() = Color(p.avatarSurface)
    val avatarInk get() = Color(p.avatarInk)
    val ink get() = Color(p.ink)
    val secondary get() = Color(p.secondary)
    val muted get() = Color(p.muted)
    val todaySurface get() = Color(p.todaySurface)
    val todayInk get() = Color(p.todayInk)
    val primary get() = Color(p.primary)
    val primaryEdge get() = Color(p.primaryEdge)
    val onPrimary get() = Color(p.onPrimary)
    val fabStart get() = Color(p.fabStart)
    val fabEnd get() = Color(p.fabEnd)
    val accent get() = Color(p.accent)
    val onAccent get() = Color(p.onAccent)
    val selectedLine get() = Color(p.selectedLine)
    val error get() = Color(p.error)
    val onError get() = Color(p.onError)
    val success get() = Color(p.success)
    val warning get() = Color(p.warning)
    val slateSurface get() = Color(p.slateSurface)
    val slateInk get() = Color(p.slateInk)
    val violetSurface get() = Color(p.violetSurface)
    val violetInk get() = Color(p.violetInk)
    val scrim get() = Color(p.scrim)
    val shadow get() = Color(p.shadow)
    val switchOff get() = Color(p.switchOff)
    val quiet get() = Color(p.quiet)
}

private val lightCalendarColors = CalendarSurfaceColors(calendarSurfacePalette(false))
private val darkCalendarColors = CalendarSurfaceColors(calendarSurfacePalette(true))
internal fun calendarSurfaceColors(dark: Boolean): CalendarSurfaceColors =
    if (dark) darkCalendarColors else lightCalendarColors

@Composable internal fun calendarSurfaceColors(): CalendarSurfaceColors =
    calendarSurfaceColors(calendarDarkTheme())

/** A dialog inherits its caller's saved appearance, not the system default Material color set. */
internal fun calendarMaterialScheme(p: CalendarSurfaceColors): ColorScheme {
    return if (p.dark) darkColorScheme(
        primary = p.accent, onPrimary = p.onAccent,
        primaryContainer = p.todaySurface, onPrimaryContainer = p.todayInk,
        secondary = p.secondary, onSecondary = p.page,
        secondaryContainer = p.slateSurface, onSecondaryContainer = p.slateInk,
        tertiary = p.violetInk, onTertiary = p.page,
        tertiaryContainer = p.violetSurface, onTertiaryContainer = p.violetInk,
        background = p.page, onBackground = p.ink,
        surface = p.agenda, onSurface = p.ink,
        surfaceVariant = p.addField, onSurfaceVariant = p.secondary,
        outline = p.border, outlineVariant = p.border,
        surfaceTint = p.accent, inverseSurface = p.ink, inverseOnSurface = p.page,
        inversePrimary = p.primary, error = p.error, onError = p.onError,
        errorContainer = p.card, onErrorContainer = p.error, scrim = p.scrim,
        surfaceDim = p.page, surfaceBright = p.card,
        surfaceContainer = p.agenda, surfaceContainerLow = p.page,
        surfaceContainerLowest = p.page, surfaceContainerHigh = p.card, surfaceContainerHighest = p.segment,
    ) else lightColorScheme(
        primary = p.accent, onPrimary = p.onAccent,
        primaryContainer = p.todaySurface, onPrimaryContainer = p.todayInk,
        secondary = p.secondary, onSecondary = p.page,
        secondaryContainer = p.slateSurface, onSecondaryContainer = p.slateInk,
        tertiary = p.violetInk, onTertiary = p.page,
        tertiaryContainer = p.violetSurface, onTertiaryContainer = p.violetInk,
        background = p.page, onBackground = p.ink,
        surface = p.agenda, onSurface = p.ink,
        surfaceVariant = p.addField, onSurfaceVariant = p.secondary,
        outline = p.border, outlineVariant = p.border,
        surfaceTint = p.accent, inverseSurface = p.ink, inverseOnSurface = p.page,
        inversePrimary = p.primary, error = p.error, onError = p.onError,
        errorContainer = p.card, onErrorContainer = p.error, scrim = p.scrim,
        surfaceDim = p.page, surfaceBright = p.card,
        surfaceContainer = p.agenda, surfaceContainerLow = p.page,
        surfaceContainerLowest = p.page, surfaceContainerHigh = p.card, surfaceContainerHighest = p.segment,
    )
}
