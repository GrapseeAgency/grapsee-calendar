package com.grapsee.calendar

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CalendarBulkExportStagingTest {
    @get:Rule val temp = TemporaryFolder()
    private val day = LocalDate.of(2027, 1, 12)
    private val epoch = 1_800_000_000_000L

    @Test fun exactLargeRedactedJsonAndIcsSurviveRecreationUsingOnlyOpaqueToken() {
        val records = (1..4800).map { index ->
            val keep = index != 4800
            Entry(UUID(0,index.toLong()).toString(), ("Fictional event $index " + "draft meeting ".repeat(12)).take(156).trimEnd(),
                day, 600,660,"PRIVATE_CUE_XYZ",EventCategory.WORK,"PRIVATE_VENUE_XYZ","https://example.org/PRIVATE_URL_XYZ",
                if (keep) "work" else "other")
        }
        val dir = temp.newFolder()
        for (json in listOf(true, false)) {
            val selection = CalendarDataSelection(calendarIds=setOf("work"),json=json)
            val approved = makeCalendarFile(records,selection)
            val format = if (json) "JSON" else "iCalendar"
            println("Frozen $format fixture: ${approved.size} bytes")
            assertTrue("Exercise binder-size regression with actual $format output",approved.size > 1024 * 1024)
            val unstaged = approved.copyOf()
            val token = CalendarBulkExportStaging(dir) { epoch }.stage(unstaged)
            assertTrue(token.matches(Regex("[a-f0-9]{32}")))
            assertEquals(32,token.encodeToByteArray().size)
            // Subsequent in-memory data or option changes must not affect the frozen export.
            unstaged.fill(42.toByte())
            val alternate = makeCalendarFile(records.take(2),selection.copy(includeNotes=true,includeDetails=true))
            assertTrue(alternate.decodeToString().contains("PRIVATE_CUE_XYZ"))
            val output = ByteArrayOutputStream()
            CalendarBulkExportStaging(dir) { epoch + 500 }.consume(token) { output }
            assertArrayEquals(approved,output.toByteArray())
            val text = output.toString("UTF-8")
            assertFalse(text.contains("PRIVATE_"))
            val count = if(json) Codec.decode(text).size else Regex("BEGIN:VEVENT\r\n").findAll(text).count()
            assertEquals(4799,count)
            assertTrue(dir.list().orEmpty().isEmpty())
            assertUnavailable(CalendarBulkExportStaging(dir) { epoch + 600 },token)
        }
    }

    @Test fun referenceSizedIcsKeepsOnlyTheConfirmedNotesAfterRestoration() {
        val records = (1..4799).map { index ->
            Entry(UUID(0,index.toLong()).toString(),
                ("Fictional event $index " + "draft meeting ".repeat(12)).take(156).trimEnd(),
                day,600,660,"Fictional plan: " + "sample notes line ".repeat(18),EventCategory.WORK,
                "EXCLUDED_DETAIL_CUE","https://example.org/EXCLUDED_LINK_CUE","work")
        }
        val approved = makeCalendarFile(records,CalendarDataSelection(setOf("work"),includeNotes=true))
        assertTrue("Reference-scale export: ${approved.size}",approved.size in 3_000_000..3_350_000)
        println("Frozen reference-scale iCalendar fixture: ${approved.size} bytes")
        val dir = temp.newFolder()
        val token = CalendarBulkExportStaging(dir) { epoch }.stage(approved)
        assertEquals(32,token.length)
        val out = ByteArrayOutputStream()
        CalendarBulkExportStaging(dir) { epoch + 500 }.consume(token) { out }
        assertArrayEquals(approved,out.toByteArray())
        assertTrue(out.toString("UTF-8").contains("DESCRIPTION:Fictional plan:"))
        assertFalse(out.toString("UTF-8").contains("EXCLUDED_"))
        assertTrue(dir.list().orEmpty().isEmpty())
    }

    @Test fun cancellationNeverOpensProviderAndSurvivesRecreation() {
        val dir = temp.newFolder()
        val token = CalendarBulkExportStaging(dir) { epoch }.stage("example".encodeToByteArray())
        val restarted = CalendarBulkExportStaging(dir) { epoch + 500 }
        restarted.discard(token)
        restarted.discard(token)
        assertUnavailable(restarted,token)
        assertTrue(dir.list().orEmpty().isEmpty())
    }

    @Test fun providerOpenWriteAndCloseFailuresAllConsumeTheToken() {
        val dir = temp.newFolder()
        val staging = CalendarBulkExportStaging(dir) { epoch }
        val failures = listOf<() -> OutputStream?>({ null }, { throw IOException("provider refused") },
            { object : OutputStream() { override fun write(b: Int) { throw IOException("provider write failed") } } },
            { object : ByteArrayOutputStream() { override fun close() { throw IOException("provider close failed") } } })
        failures.forEach { provider ->
            val token = staging.stage("example".encodeToByteArray())
            assertThrows(IOException::class.java) { staging.consume(token,provider) }
            assertUnavailable(staging,token)
        }
        assertTrue(dir.list().orEmpty().isEmpty())
    }

    @Test fun onlyOneConsumerCanClaimAndDiscardDoesNotInvalidateAnActiveWrite() {
        val dir = temp.newFolder()
        val staging = CalendarBulkExportStaging(dir) { epoch }
        val token = staging.stage("example".encodeToByteArray())
        val output = ByteArrayOutputStream()
        staging.consume(token) {
            val concurrent = CalendarBulkExportStaging(dir) { epoch }
            concurrent.discard(token)
            assertUnavailable(concurrent,token)
            CalendarBulkExportStaging(dir) { epoch + 3_600_000L }.purgeExpired()
            output
        }
        assertEquals("example",output.toString("UTF-8"))
        assertTrue(dir.list().orEmpty().isEmpty())
    }

    @Test fun expiryDropsAbandonedReadyClaimedAndPartialFilesButNotUnrelatedFiles() {
        val dir = temp.newFolder()
        val staging = CalendarBulkExportStaging(dir) { epoch }
        val token = staging.stage("example".encodeToByteArray())
        val abandoned = listOf("a".repeat(32)+".partial", "b".repeat(32)+".writing")
        abandoned.forEach { name ->
            val path = File(dir,name).apply { writeText("fictional dangling export") }.toPath()
            Files.setLastModifiedTime(path,FileTime.fromMillis(epoch))
        }
        val unrelated = File(dir,"other-cache-entry").apply { writeText("unrelated") }
        val expired = CalendarBulkExportStaging(dir) { epoch + 3_600_000L }
        expired.purgeExpired()
        assertUnavailable(expired,token)
        assertEquals(setOf(unrelated.name),dir.list().orEmpty().toSet())
    }

    @Test fun lostEvictedFileAndInvalidOrLinkedTokenNeverReadArbitraryPaths() {
        val dir = temp.newFolder()
        val staging = CalendarBulkExportStaging(dir) { epoch }
        val token = staging.stage("example".encodeToByteArray())
        assertTrue(File(dir,"$token.ready").delete())
        assertUnavailable(staging,token)
        val outside = temp.newFile().apply { writeText("outside staging") }
        val evil = "f".repeat(32)
        Files.createSymbolicLink(File(dir,"$evil.ready").toPath(),outside.toPath())
        assertUnavailable(staging,evil)
        assertUnavailable(staging,"../${outside.name}")
        staging.discard("../${outside.name}")
        assertEquals("outside staging",outside.readText())
    }

    @Test fun quotaRejectsNewExportWithoutEvictingAnyPendingFile() {
        val staging = CalendarBulkExportStaging(temp.newFolder()) { epoch }
        val pending = List(4) { staging.stage("export-$it".encodeToByteArray()) }
        assertThrows(IOException::class.java) { staging.stage("no room".encodeToByteArray()) }
        pending.forEachIndexed { expected, token ->
            val out = ByteArrayOutputStream()
            staging.consume(token) { out }
            assertEquals("export-$expected",out.toString("UTF-8"))
        }
    }

    private fun assertUnavailable(staging: CalendarBulkExportStaging, token: String) {
        assertThrows(CalendarBulkExportUnavailable::class.java) {
            staging.consume(token) { fail("No stale token should open a provider"); null }
        }
    }
}
