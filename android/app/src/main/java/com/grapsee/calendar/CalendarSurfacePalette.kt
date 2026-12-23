package com.grapsee.calendar

/** Shared application chrome. Category color palettes are intentionally separate from the surface theme. */
internal data class CalendarSurfacePalette(
    val dark: Boolean,
    val page: Long, val agenda: Long, val card: Long, val border: Long,
    val segment: Long, val addField: Long, val avatarSurface: Long, val avatarInk: Long,
    val ink: Long, val secondary: Long, val muted: Long,
    val todaySurface: Long, val todayInk: Long,
    val primary: Long, val primaryEdge: Long, val onPrimary: Long, val fabStart: Long, val fabEnd: Long,
    val accent: Long, val onAccent: Long, val selectedLine: Long,
    val error: Long, val onError: Long, val success: Long, val warning: Long,
    val slateSurface: Long, val slateInk: Long, val violetSurface: Long, val violetInk: Long,
    val scrim: Long, val shadow: Long, val switchOff: Long, val quiet: Long,
)

private val calendarLightSurface = CalendarSurfacePalette(
    false,
    0xfffaf9f4, 0xfff8f5ef, 0xfffdfcf8, 0xffddd9d1,
    0xfff1eee8, 0xfffffefa, 0xffdcd4c7, 0xff4b473f,
    0xff161714, 0xff565550, 0xff77766f,
    0xffe8edf9, 0xff2858aa,
    0xff3867cb, 0xff4672d4, 0xffffffff, 0xff376ce6, 0xff2b5bcf,
    0xff2858aa, 0xffffffff, 0xff7390c9,
    0xff992d39, 0xffffffff, 0xff326b46, 0xff805200,
    0xffe7e9ef, 0xff46536a, 0xffeee8f6, 0xff62408a,
    0x6017191d, 0x4017191d, 0xff8e8d86, 0xff696862,
)

private val calendarDarkSurface = CalendarSurfacePalette(
    true,
    0xff17191d, 0xff1e2025, 0xff25282e, 0xff40434a,
    0xff24272d, 0xff25282e, 0xff454138, 0xffece4d5,
    0xfff2f1ec, 0xffc5c4bd, 0xffaaa9a3,
    0xff283958, 0xffbdd0ff,
    0xff3867cb, 0xff4672d4, 0xffffffff, 0xff376ce6, 0xff2b5bcf,
    0xffbdd0ff, 0xff17191d, 0xff7894d0,
    0xffffb4bc, 0xff17191d, 0xff9dccb7, 0xfff0c78a,
    0xff30343c, 0xffd5d9e5, 0xff393347, 0xffddd0f4,
    0x6b12151a, 0x800c0f13, 0xff62666c, 0xffaaa9a3,
)

internal fun calendarSurfacePalette(dark: Boolean): CalendarSurfacePalette =
    if (dark) calendarDarkSurface else calendarLightSurface

internal fun calendarAppearanceIsDark(savedAppearance: String, systemDark: Boolean): Boolean =
    when (savedAppearance) {
        "light" -> false
        "dark" -> true
        else -> systemDark
    }
