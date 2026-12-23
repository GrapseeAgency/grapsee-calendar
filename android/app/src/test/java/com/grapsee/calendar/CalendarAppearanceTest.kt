package com.grapsee.calendar

import org.junit.Assert.*
import org.junit.Test

class CalendarAppearanceTest {
    @Test fun typographyPreferenceHasStableDefaultAndAccessibleAlternatives() {
        assertEquals(1f,eventTypographyMultiplier("standard"),0f)
        assertEquals(1f,eventTypographyMultiplier("unknown"),0f)
        assertTrue(eventTypographyMultiplier("compact")<1f)
        assertTrue(eventTypographyMultiplier("large")>1f)
    }
    @Test fun classicReturnsNoOverrideAndUnknownFallsBackToClassic() {
        EventCategory.entries.forEach { category ->
            assertNull(alternateCalendarTones("classic",category,false))
            assertNull(alternateCalendarTones("classic",category,true))
            assertNull(alternateCalendarTones("unknown",category,false))
        }
    }
    @Test fun earthAndMonochromeHaveRealDistinctCategoryTonesInBothThemes() {
        for(dark in listOf(false,true)) {
            for(style in listOf("earth","monochrome")) {
                val colors=EventCategory.entries.map { requireNotNull(alternateCalendarTones(style,it,dark)) }
                assertEquals(4,colors.map {it.accent}.distinct().size)
                assertEquals(4,colors.map {it.name}.distinct().size)
                assertTrue(colors.all {it.fill!=it.label})
                if(style=="monochrome") assertTrue(colors.all {it.accent.red==it.accent.green && it.accent.green==it.accent.blue})
            }
        }
    }
    @Test fun alternateTonesAdaptToDarkTheme() {
        EventCategory.entries.forEach { category ->
            assertNotEquals(alternateCalendarTones("earth",category,false)?.fill,alternateCalendarTones("earth",category,true)?.fill)
            assertNotEquals(alternateCalendarTones("monochrome",category,false)?.label,alternateCalendarTones("monochrome",category,true)?.label)
        }
    }
}
