package com.grapsee.calendar

import org.junit.Assert.*
import org.junit.Test

class CalendarSheetLayoutTest {
    @Test fun referencePortraitStaysUnchanged() {
        for (height in listOf(480f,620f,760f,840f)) {
            val layout=calendarSheetLayout(height,1f)
            assertFalse(layout.scrollWholeSheet)
            assertEquals(height,layout.contentHeightDp,0f)
        }
    }
    @Test fun shallowOrEnlargedTextUsesBoundedNestedScroll() {
        for ((height,scale) in listOf(208f to 1f,120f to 1.4f,480f to 2f,320f to 1.3f)) {
            val layout=calendarSheetLayout(height,scale)
            assertTrue(layout.scrollWholeSheet)
            assertTrue(layout.contentHeightDp.isFinite())
            assertTrue(layout.contentHeightDp > height)
        }
    }
}
