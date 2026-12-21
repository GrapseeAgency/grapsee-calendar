package com.grapsee.calendar

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class EntryTest {
    private val day = LocalDate.of(2028, 2, 29)

    private fun at(s: Int?, e: Int?, title: String = " Planning ", d: LocalDate = day) =
        Entry.create(title, d, s, e, " note ", "fixed")

    @Test
    fun leapDayAndTrim() {
        val e = at(null, null)
        assertEquals("Planning", e.title)
        assertEquals("note", e.notes)
        assertEquals("2028-02-29", e.day.toString())
    }

    @Test
    fun rejectBlank() {
        assertThrows(IllegalArgumentException::class.java) { at(null, null, "    ") }
    }

    @Test
    fun rejectLong() {
        assertThrows(IllegalArgumentException::class.java) { at(null, null, "x".repeat(161)) }
    }

    @Test
    fun rejectLongNotes() {
        assertThrows(IllegalArgumentException::class.java) {
            Entry.create("x", day, null, null, "x".repeat(4001))
        }
    }

    @Test
    fun rejectUnpairedTimes() {
        for (p in listOf(null to 1, 1 to null)) {
            assertThrows(IllegalArgumentException::class.java) { at(p.first, p.second) }
        }
    }

    @Test
    fun rejectInvertedOrEqual() {
        for (p in listOf(2 to 1, 1 to 1)) {
            assertThrows(IllegalArgumentException::class.java) { at(p.first, p.second) }
        }
    }

    @Test
    fun rejectMinuteBounds() {
        for (p in listOf(-1 to 1, 1 to 1440)) {
            assertThrows(IllegalArgumentException::class.java) { at(p.first, p.second) }
        }
    }

    @Test
    fun rejectYear() {
        assertThrows(IllegalArgumentException::class.java) {
            at(0, 1, d = LocalDate.of(2101, 1, 1))
        }
    }

    @Test
    fun acceptFirstAndLastMinute() {
        assertEquals(1, at(0, 1).end)
        assertEquals(1439, at(1438, 1439).end)
    }

    @Test
    fun agendaOrdering() {
        val morning = at(10, 20)
        val all = at(null, null)
        val late = at(100, 200)
        val tomorrow = at(null, null, d = day.plusDays(1))
        assertEquals(
            listOf(all, morning, late, tomorrow),
            listOf(late, tomorrow, morning, all).sortedWith(Entry.order),
        )
    }

    @Test
    fun editKeepsId() {
        val e = at(10, 20)
        assertEquals(e.id, Entry.create("Revised", day, 30, 40, "", e.id).id)
    }
}
