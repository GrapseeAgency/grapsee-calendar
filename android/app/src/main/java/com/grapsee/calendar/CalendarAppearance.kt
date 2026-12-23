package com.grapsee.calendar

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** Additional user preference multiplier; SP still respects the OS accessibility font scale. */
internal fun eventTypographyMultiplier(value:String):Float=when(value) {
    "compact"->.90f
    "large"->1.20f
    else->1f
}

@Composable internal fun calendarEventScale():Float=
    eventTypographyMultiplier(LocalCalendarWorkspace.current.eventTypography)

@Composable internal fun calendarEventSp(value:Number):TextUnit=
    (value.toFloat()*calendarEventScale()).sp

internal data class CalendarCategoryTones(
    val accent:Color,val fill:Color,val border:Color,val label:Color,val pill:Color,val name:String,
)

/** Classic uses existing view-specific values to keep the approved default exactly unchanged. */
internal fun alternateCalendarTones(style:String,category:EventCategory,dark:Boolean):CalendarCategoryTones? {
    if(style=="classic")return null
    if(style=="earth")return if(dark)when(category) {
        EventCategory.WORK->CalendarCategoryTones(Color(0xFFF3A985),Color(0xFF452D23),Color(0xFF86583F),Color(0xFFFFD5BF),Color(0xFF613D2E),"Terracotta")
        EventCategory.PERSONAL->CalendarCategoryTones(Color(0xFFACD28B),Color(0xFF283B25),Color(0xFF56734A),Color(0xFFD8F1C6),Color(0xFF394D30),"Moss Green")
        EventCategory.FOCUS->CalendarCategoryTones(Color(0xFFE7AAC4),Color(0xFF422D39),Color(0xFF775368),Color(0xFFFFD9EA),Color(0xFF593C50),"Rosewood")
        EventCategory.GENERAL->CalendarCategoryTones(Color(0xFFCBB59A),Color(0xFF3B342A),Color(0xFF73614D),Color(0xFFF0DDC7),Color(0xFF4D4032),"Sandstone")
    } else when(category) {
        EventCategory.WORK->CalendarCategoryTones(Color(0xFFA54A27),Color(0xFFFFF0E8),Color(0xFFE0B69F),Color(0xFF78351D),Color(0xFFF8D8C5),"Terracotta")
        EventCategory.PERSONAL->CalendarCategoryTones(Color(0xFF527437),Color(0xFFF1F7EA),Color(0xFFC7D6B9),Color(0xFF365221),Color(0xFFE1EDD4),"Moss Green")
        EventCategory.FOCUS->CalendarCategoryTones(Color(0xFF985575),Color(0xFFF9EDF3),Color(0xFFDCC0CF),Color(0xFF713B56),Color(0xFFF0D8E5),"Rosewood")
        EventCategory.GENERAL->CalendarCategoryTones(Color(0xFF83705B),Color(0xFFF6EFE6),Color(0xFFD8CCBA),Color(0xFF584A3B),Color(0xFFEDE0CE),"Sandstone")
    }
    if(style=="monochrome")return if(dark)when(category) {
        EventCategory.WORK->CalendarCategoryTones(Color(0xFFF0F0F0),Color(0xFF303030),Color(0xFF626262),Color(0xFFF6F6F6),Color(0xFF494949),"Bright Gray")
        EventCategory.PERSONAL->CalendarCategoryTones(Color(0xFFC2C2C2),Color(0xFF282828),Color(0xFF585858),Color(0xFFE7E7E7),Color(0xFF414141),"Silver Gray")
        EventCategory.FOCUS->CalendarCategoryTones(Color(0xFFA7A7A7),Color(0xFF393939),Color(0xFF686868),Color(0xFFEAEAEA),Color(0xFF515151),"Medium Gray")
        EventCategory.GENERAL->CalendarCategoryTones(Color(0xFFDEDEDE),Color(0xFF222222),Color(0xFF505050),Color(0xFFEFEFEF),Color(0xFF3A3A3A),"Pale Gray")
    } else when(category) {
        EventCategory.WORK->CalendarCategoryTones(Color(0xFF292929),Color(0xFFEEEEEE),Color(0xFFC7C7C7),Color(0xFF252525),Color(0xFFD5D5D5),"Charcoal")
        EventCategory.PERSONAL->CalendarCategoryTones(Color(0xFF575757),Color(0xFFF7F7F7),Color(0xFFD1D1D1),Color(0xFF444444),Color(0xFFE5E5E5),"Slate Gray")
        EventCategory.FOCUS->CalendarCategoryTones(Color(0xFF737373),Color(0xFFE8E8E8),Color(0xFFBEBEBE),Color(0xFF3D3D3D),Color(0xFFCDCDCD),"Medium Gray")
        EventCategory.GENERAL->CalendarCategoryTones(Color(0xFF919191),Color(0xFFFCFCFC),Color(0xFFDEDEDE),Color(0xFF505050),Color(0xFFF0F0F0),"Light Gray")
    }
    return null
}

@Composable internal fun calendarAlternativeTones(category:EventCategory):CalendarCategoryTones?=
    alternateCalendarTones(LocalCalendarWorkspace.current.colorPalette,category,calendarDarkTheme())

@Composable internal fun calendarCategoryAccent(category:EventCategory,classic:Color):Color=
    calendarAlternativeTones(category)?.accent ?: classic

@Composable internal fun calendarCategoryName(category:EventCategory,classic:String):String=
    calendarAlternativeTones(category)?.name ?: classic
