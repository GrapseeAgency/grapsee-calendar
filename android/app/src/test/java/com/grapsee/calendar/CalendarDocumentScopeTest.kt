package com.grapsee.calendar

import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlin.coroutines.CoroutineContext
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CalendarDocumentScopeTest {
    @get:Rule val folder = TemporaryFolder()
    private val preview = Entry(
        "550e8400-e29b-41d4-a716-446655440000",
        "Synthetic export lifecycle",
        LocalDate.parse("2032-02-29"),
        null, null,
        "Fictional notes that are not approved",
    )
    private val approved = CalendarExport.bytes(preview, exportedAt = Instant.parse("2026-12-21T07:59:46Z"))

    @Test fun grantedFileFinishesWhenAnEditorClosesBeforeIoStarts() {
        val pickerPlaceholder = folder.newFile("granted.ics").toPath()
        val calendar = Job()
        val editor = Job(calendar)
        val main = QueueDispatcher()
        val io = QueueDispatcher()
        var openCount = 0
        val results = mutableListOf<Result<CalendarDocumentResult>>()
        launchCalendarDocumentWrite(
            CoroutineScope(calendar + main), io, pickerPlaceholder, approved,
            open = { chosen -> openCount++; Files.newOutputStream(chosen) },
            onFinished = { results.add(it) },
        )
        main.drain()
        assertEquals(0, openCount)
        editor.cancel()
        io.drain()
        main.drain()
        assertEquals(1, openCount)
        assertEquals(CalendarDocumentResult.SAVED, results.single().getOrThrow())
        assertArrayEquals(approved, Files.readAllBytes(pickerPlaceholder))
        assertFalse(Files.readAllBytes(pickerPlaceholder).decodeToString().contains(preview.notes))
        calendar.cancel()
    }

    @Test fun reopeningAndReplayingWithoutAnApprovedSnapshotDoesNotWriteAgain() {
        val chosen = folder.newFile("single-export.ics").toPath()
        val calendar = Job()
        val editor = Job(calendar)
        val main = QueueDispatcher()
        val io = QueueDispatcher()
        val scope = CoroutineScope(calendar + main)
        var openCount = 0
        val results = mutableListOf<Result<CalendarDocumentResult>>()
        val open: (java.nio.file.Path) -> OutputStream = { target ->
            openCount++
            Files.newOutputStream(target)
        }
        launchCalendarDocumentWrite(scope, io, chosen, approved, open) { results.add(it) }
        main.drain()
        editor.cancel()
        val reopenedEditor = Job(calendar)
        io.drain()
        main.drain()

        // Consuming the ActivityResult clears the editor's pending bytes. A replay has none.
        launchCalendarDocumentWrite(scope, io, chosen, null, open) { results.add(it) }
        main.drain()
        io.drain()
        main.drain()
        assertEquals(1, openCount)
        assertEquals(
            listOf(CalendarDocumentResult.SAVED, CalendarDocumentResult.NO_SNAPSHOT),
            results.map { it.getOrThrow() },
        )
        assertArrayEquals(approved, Files.readAllBytes(chosen))
        reopenedEditor.cancel()
        calendar.cancel()
    }

    @Test fun providerOpenWriteAndCloseFailuresStillReachCalendarAfterEditorCloses() {
        for (phase in listOf("open", "write", "close")) {
            val chosen = folder.root.toPath().resolve("$phase-error.ics")
            val calendar = Job()
            val editor = Job(calendar)
            val main = QueueDispatcher()
            val io = QueueDispatcher()
            val results = mutableListOf<Result<CalendarDocumentResult>>()
            var closed = false
            launchCalendarDocumentWrite(
                CoroutineScope(calendar + main), io, chosen, approved,
                open = {
                    if (phase == "open") throw IOException("Synthetic $phase failure")
                    val actual = Files.newOutputStream(it)
                    object : OutputStream() {
                        override fun write(value: Int) {
                            if (phase == "write") throw IOException("Synthetic $phase failure")
                            actual.write(value)
                        }
                        override fun close() {
                            actual.close()
                            closed = true
                            if (phase == "close") throw IOException("Synthetic $phase failure")
                        }
                    }
                },
                onFinished = { results.add(it) },
            )
            main.drain()
            editor.cancel()
            io.drain()
            main.drain()
            assertEquals("Synthetic $phase failure", results.single().exceptionOrNull()?.message)
            assertEquals(phase != "open", closed)
            assertEquals(phase != "open", Files.exists(chosen))
            if (phase == "write") assertEquals(0L, Files.size(chosen))
            if (phase == "close") assertArrayEquals(approved, Files.readAllBytes(chosen))
            calendar.cancel()
        }
    }

    @Test fun cancellingBeforeChoosingDoesNotOpenOrCreateAnything() {
        val calendar = Job()
        val main = QueueDispatcher()
        val io = QueueDispatcher()
        val explicitlyApproved = CalendarExport.bytes(preview, includeNotes = true)
        val results = mutableListOf<Result<CalendarDocumentResult>>()
        launchCalendarDocumentWrite<String>(
            CoroutineScope(calendar + main), io, null, explicitlyApproved,
            open = { error("The cancelled picker must not open a provider") },
            onFinished = { results.add(it) },
        )
        main.drain()
        io.drain()
        main.drain()
        assertEquals(CalendarDocumentResult.CANCELLED, results.single().getOrThrow())
        assertTrue(folder.root.listFiles()?.isEmpty() == true)
        calendar.cancel()
    }

    @Test fun leavingCalendarBeforeIoDoesNotContinueInTheBackground() {
        val chosen = folder.root.toPath().resolve("never-opened.ics")
        val calendar = Job()
        val main = QueueDispatcher()
        val io = QueueDispatcher()
        launchCalendarDocumentWrite(
            CoroutineScope(calendar + main), io, chosen, approved,
            open = { error("Provider must not open after the calendar scope is cancelled") },
            onFinished = { fail("No completion after leaving Calendar") },
        )
        main.drain()
        calendar.cancel()
        io.drain()
        main.drain()
        assertFalse(Files.exists(chosen))
    }

    private class QueueDispatcher : CoroutineDispatcher() {
        private val pending = ArrayDeque<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { pending.addLast(block) }
        fun drain() {
            while (pending.isNotEmpty()) pending.removeFirst().run()
        }
    }
}
