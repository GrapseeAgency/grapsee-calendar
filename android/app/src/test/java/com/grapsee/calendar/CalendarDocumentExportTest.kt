package com.grapsee.calendar

import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CalendarDocumentExportTest {
    @get:Rule val folder = TemporaryFolder()

    private val existing = Entry(
        "550e8400-e29b-41d4-a716-446655440000",
        "Synthetic library visit",
        LocalDate.parse("2032-02-29"),
        540, 570,
        "Fictional private notes",
    )
    private val timestamp = Instant.parse("2026-12-21T06:50:13Z")

    private fun snapshot(includeNotes: Boolean = false) =
        CalendarExport.bytes(existing, includeNotes = includeNotes, exportedAt = timestamp)

    private fun provider(): FakeProvider = FakeProvider(folder.root.toPath())

    @Test fun cancellationDoesNotOpenOrCreateAnythingEvenWithNotesApproved() {
        val dest = provider()
        assertEquals(CalendarDocumentResult.CANCELLED,
            writeCalendarDocument(null, snapshot(includeNotes = true), dest::open))
        assertEquals(emptyList<Path>(), dest.requests)
        assertEquals(emptyList<Path>(), dest.files())
    }

    @Test fun choosingOneDestinationWritesExactlyTheRedactedSingleEvent() {
        val dest = provider()
        val confirmed = dest.choose("grapsee-event.ics")
        val untouched = dest.choose("another-folder.ics")
        val approved = snapshot()
        assertEquals(CalendarDocumentResult.SAVED,
            writeCalendarDocument(confirmed, approved, dest::open))
        assertEquals(listOf(confirmed), dest.requests)
        assertEquals(listOf(confirmed), dest.files())
        assertFalse(Files.exists(untouched))
        assertArrayEquals(approved, Files.readAllBytes(confirmed))
        val lines = Files.readAllBytes(confirmed).decodeToString(throwOnInvalidSequence = true).split("\r\n")
        assertEquals("BEGIN:VCALENDAR", lines.first())
        assertEquals(1, lines.count { it == "BEGIN:VEVENT" })
        assertTrue("SUMMARY:Synthetic library visit" in lines)
        assertTrue("DTSTART:20320229T090000" in lines)
        assertTrue("DTEND:20320229T093000" in lines)
        assertTrue(lines.none { it.startsWith("DESCRIPTION:") || it.contains("Fictional private notes") })
        assertEquals(listOf("END:VEVENT", "END:VCALENDAR", ""), lines.takeLast(3))
    }

    @Test fun choosingWithNotesWritesTheApprovedSnapshotWithoutASecondWrite() {
        val dest = provider()
        val choice = dest.choose("approved.ics")
        val approved = snapshot(includeNotes = true)
        assertEquals(CalendarDocumentResult.SAVED,
            writeCalendarDocument(choice, approved, dest::open))
        val lateResult = dest.choose("late-result.ics")
        // The activity clears its pending snapshot when it handles a picker result.
        assertEquals(CalendarDocumentResult.NO_SNAPSHOT,
            writeCalendarDocument(lateResult, null, dest::open))
        assertEquals(listOf(choice), dest.requests)
        assertEquals(listOf(choice), dest.files())
        assertArrayEquals(approved, Files.readAllBytes(choice))
        assertTrue("\r\nDESCRIPTION:Fictional private notes\r\n" in Files.readAllBytes(choice).decodeToString(throwOnInvalidSequence = true))
    }

    @Test fun aRestoredDestinationWithoutBytesIsNotOpenedOrReportedAsSaved() {
        val dest = provider()
        val choice = dest.choose("expired.ics")
        for (payload in listOf(null, byteArrayOf())) {
            assertEquals(CalendarDocumentResult.NO_SNAPSHOT,
                writeCalendarDocument(choice, payload, dest::open))
        }
        assertEquals(emptyList<Path>(), dest.requests)
        assertEquals(emptyList<Path>(), dest.files())
    }

    @Test fun missingProviderStreamFailsRatherThanReportingSuccess() {
        val dest = provider()
        val choice = dest.choose("unavailable.ics")
        val requests = mutableListOf<Path>()
        assertThrows(IOException::class.java) {
            writeCalendarDocument(choice, snapshot()) { selection ->
                requests.add(selection)
                null
            }
        }
        assertEquals(listOf(choice), requests)
        assertEquals(emptyList<Path>(), dest.files())
    }

    @Test fun aWriteFailureClosesTheSelectedStreamAndDoesNotReportSuccess() {
        val dest = provider()
        val choice = dest.choose("write-error.ics")
        var streamClosed = false
        assertThrows(IOException::class.java) {
            writeCalendarDocument(choice, snapshot()) { selection ->
                val actual = dest.open(selection)
                object : OutputStream() {
                    override fun write(b: Int) { throw IOException("Fictional provider failure") }
                    override fun close() {
                        streamClosed = true
                        actual.close()
                    }
                }
            }
        }
        assertTrue(streamClosed)
        assertEquals(listOf(choice), dest.requests)
        assertEquals(listOf(choice), dest.files())
        // A provider can create the placeholder before it fails; the app must not claim a save.
        assertEquals(0L, Files.size(choice))
    }

    @Test fun aCloseFailureIsAlsoNotASuccessfulSave() {
        val dest = provider()
        val choice = dest.choose("close-error.ics")
        val approved = snapshot()
        assertThrows(IOException::class.java) {
            writeCalendarDocument(choice, approved) { selection ->
                val actual = dest.open(selection)
                object : OutputStream() {
                    override fun write(b: Int) = actual.write(b)
                    override fun write(bytes: ByteArray) = actual.write(bytes)
                    override fun close() {
                        actual.close()
                        throw IOException("Fictional provider commit failure")
                    }
                }
            }
        }
        assertEquals(listOf(choice), dest.requests)
        assertArrayEquals(approved, Files.readAllBytes(choice))
    }

    private class FakeProvider(private val root: Path) {
        val requests = mutableListOf<Path>()

        // Like a picker result, this names a destination; unlike a real provider it creates
        // nothing until the application asks to open the isolated test destination.
        fun choose(filename: String): Path = root.resolve(filename)

        fun open(selected: Path): OutputStream {
            require(selected.parent == root)
            requests.add(selected)
            return Files.newOutputStream(selected, CREATE_NEW, WRITE)
        }

        fun files(): List<Path> = Files.list(root).use { it.sorted().toList() }
    }
}
