package com.grapsee.calendar

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.pow

class CalendarSurfacePaletteTest {
    @Test fun savedAppearanceOverridesOperatingSystemOnlyWhenExplicitlyChosen() {
        assertFalse(calendarAppearanceIsDark("light", true))
        assertTrue(calendarAppearanceIsDark("dark", false))
        assertFalse(calendarAppearanceIsDark("system", false))
        assertTrue(calendarAppearanceIsDark("system", true))
        assertTrue(calendarAppearanceIsDark("legacy", true))
    }

    @Test fun exactHomePageAgendaCardsAndRulesAreTheSharedSource() {
        val light = calendarSurfacePalette(false)
        assertEquals(listOf(0xfffaf9f4L,0xfff8f5efL,0xfffdfcf8L,0xffddd9d1L),listOf(light.page,light.agenda,light.card,light.border))
        val dark = calendarSurfacePalette(true)
        assertEquals(listOf(0xff17191dL,0xff1e2025L,0xff25282eL,0xff40434aL),listOf(dark.page,dark.agenda,dark.card,dark.border))
        assertFalse(listOf(dark.page,dark.agenda,dark.card,dark.addField,dark.segment,dark.border).any {
            it in setOf(0xff28231fL,0xff322c27L,0xff211d1aL,0xff594b40L)
        })
        assertEquals(0xff3867cbL,dark.primary)
        assertEquals(0xff4672d4L,dark.primaryEdge)
    }

    @Test fun textActionsFieldsSelectedAndStatusColorsMeetNormalTextContrast() {
        for (p in listOf(calendarSurfacePalette(false),calendarSurfacePalette(true))) {
            val pairs = listOf(p.ink to p.page,p.ink to p.card,p.secondary to p.agenda,p.secondary to p.segment,
                p.quiet to p.addField,p.accent to p.onAccent,p.primary to p.onPrimary,p.primaryEdge to p.onPrimary,
                p.todayInk to p.todaySurface,p.error to p.card,p.error to p.onError,
                p.success to p.card,p.warning to p.card,p.slateInk to p.slateSurface,p.violetInk to p.violetSurface)
            pairs.forEach { (fg,bg) -> assertTrue("contrast ${fg.toString(16)} on ${bg.toString(16)}",contrast(fg,bg)>=4.5) }
        }
    }

    private fun luminance(rgb:Long):Double {
        fun component(shift:Int):Double {
            val c=((rgb shr shift) and 255).toDouble()/255
            return if(c<=.04045)c/12.92 else ((c+.055)/1.055).pow(2.4)
        }
        return .2126*component(16)+.7152*component(8)+.0722*component(0)
    }
    private fun contrast(a:Long,b:Long):Double {
        val values=listOf(luminance(a),luminance(b)).sorted()
        return (values[1]+.05)/(values[0]+.05)
    }
}
