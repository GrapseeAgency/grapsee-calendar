package com.grapsee.calendar

import org.junit.Assert.*
import org.junit.Test

class CalendarPrivateBackupBytesTest {
    @Test fun privateSnapshotRejectsMalformedUtf8RatherThanReplacingCharacters() {
        assertEquals("test", "test".byteInputStream().readPrivateCalendarBackup())
        assertThrows(java.nio.charset.MalformedInputException::class.java) {
            byteArrayOf(0xC3.toByte(), 0x28).inputStream().readPrivateCalendarBackup()
        }
    }

    @Test fun privateSnapshotCanVerifyAboveExternalImportLimit() {
        val bytes = ByteArray(5 * 1024 * 1024) { (it % 127).toByte() }
        assertTrue(bytes.inputStream().matchesCalendarBackupBytes(bytes))
        assertFalse(bytes.copyOf(bytes.size - 1).inputStream().matchesCalendarBackupBytes(bytes))
        assertFalse(bytes.copyOf(bytes.size + 1).inputStream().matchesCalendarBackupBytes(bytes))
        val corrupted = bytes.copyOf().also { it[it.lastIndex] = (it.last() + 1).toByte() }
        assertFalse(corrupted.inputStream().matchesCalendarBackupBytes(bytes))
        assertThrows(IllegalArgumentException::class.java) { bytes.inputStream().readCalendarFile() }
    }
}
