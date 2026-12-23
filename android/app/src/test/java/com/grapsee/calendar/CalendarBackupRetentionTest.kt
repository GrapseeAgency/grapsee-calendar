package com.grapsee.calendar

import org.junit.Assert.*
import org.junit.Test

class CalendarBackupRetentionTest {
    @Test fun retainsCommittedBackupWhenThirteenBackupsHaveSameSecond() {
        val old = (1..12).map { "20261223T120000-%08x.json".format(it) }
        val committed = "20261223T120000-00000000.json"
        // Previous rule would delete the newly verified safety copy.
        assertTrue(committed in (old + committed).sortedDescending().drop(12))
        val evicted = evictCalendarBackups(old + committed, committed)
        assertEquals(setOf(old.first()), evicted)
        assertFalse(committed in evicted)
        assertEquals(12, (old + committed).toSet().minus(evicted).size)
    }

    @Test fun keepsCommittedBackupAfterClockRollback() {
        val old = (1..12).map { "20261223T120000-%08x.json".format(it) }
        val committed = "20261222T100000-deadbeef.json"
        assertEquals(setOf(old.first()), evictCalendarBackups(old + committed, committed))
    }

    @Test fun neverPrunesBelowLimit() {
        val committed = "new"
        assertTrue(evictCalendarBackups(listOf("old", committed), committed).isEmpty())
        assertEquals(setOf("old"), evictCalendarBackups(listOf("old", committed), committed, maxRetained=1))
    }

    @Test(expected = IllegalArgumentException::class)
    fun cannotPruneUnlessCommittedFileIsPresent() {
        evictCalendarBackups(listOf("old"), "missing")
    }

    @Test fun duplicateListingDoesNotConsumeRetentionSlots() {
        assertTrue(evictCalendarBackups(listOf("old", "old", "new"), "new", 2).isEmpty())
    }
}
