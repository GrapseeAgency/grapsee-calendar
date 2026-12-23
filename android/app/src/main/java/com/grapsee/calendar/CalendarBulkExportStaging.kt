package com.grapsee.calendar

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.FileTime
import java.util.UUID

internal class CalendarBulkExportUnavailable :
    IOException("The prepared export is no longer available. Generate it again.")

/**
 * Private, disposable staging for exact already-filtered export bytes. The
 * caller gives a dedicated child of the app cache and saves only our token.
 * No provider URI, access grants, format options, or unfiltered source records live here.
 * Call on the IO dispatcher, not on the Activity main thread.
 */
internal class CalendarBulkExportStaging(
    directory: File,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    private val root = directory.toPath().toAbsolutePath().normalize()

    fun stage(bytes: ByteArray): String = synchronized(stagingLock) {
        require(bytes.isNotEmpty()) { "There are no bytes to export." }
        require(bytes.size <= MAX_BYTES) { "This export is too large. Choose a smaller date range." }
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) Files.createDirectories(root)
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            throw IOException("Could not open private export storage.")
        }
        val now = nowMillis()
        purge(now)
        if (managedFiles().size >= MAX_FILES) {
            throw IOException("Finish or cancel an existing export before generating another.")
        }
        val token = UUID.randomUUID().toString().replace("-", "")
        val temporary = root.resolve("$token.partial")
        val ready = root.resolve("$token.ready")
        try {
            // CREATE_NEW cannot follow an existing file or link. The complete
            // immutable file is only published after closing the writer.
            Files.newOutputStream(temporary, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { out ->
                out.write(bytes)
            }
            Files.setLastModifiedTime(temporary, FileTime.fromMillis(now))
            Files.move(temporary, ready, StandardCopyOption.ATOMIC_MOVE)
            token
        } finally {
            remove(temporary)
        }
    }

    /**
     * Consumes once even when the destination fails. Open the destination only
     * after taking the private claim so a stale token cannot create/truncate a
     * file. Every provider write and close exception is propagated to the caller.
     */
    fun consume(token: String, openOutput: () -> OutputStream?) {
        val (claimed, input) = synchronized(stagingLock) {
            val ready = existingReady(token) ?: throw CalendarBulkExportUnavailable()
            val next = root.resolve("$token.writing")
            if (Files.exists(next, LinkOption.NOFOLLOW_LINKS)) throw CalendarBulkExportUnavailable()
            try {
                Files.move(ready, next, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: NoSuchFileException) {
                throw CalendarBulkExportUnavailable()
            }
            try {
                // Open while holding the purge lock. A later unlink does not
                // invalidate an already opened file descriptor.
                next to Files.newInputStream(next, LinkOption.NOFOLLOW_LINKS)
            } catch (failure: Exception) {
                remove(next)
                if (failure is NoSuchFileException) throw CalendarBulkExportUnavailable()
                throw failure
            }
        }
        try {
            input.use { from ->
                val output = openOutput() ?: throw IOException("The document provider did not open a file.")
                output.use { to -> from.copyTo(to) }
            }
        } finally {
            // The public token is already gone. If the filesystem refuses
            // this final unlink, purge can remove the abandoned claim later.
            remove(claimed)
        }
    }

    fun discard(token: String?) {
        synchronized(stagingLock) {
            if (token != null && tokenShape.matches(token) && Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
                // Cancellation cannot interfere with an already claimed write.
                remove(root.resolve("$token.ready"))
            }
        }
    }

    fun purgeExpired() {
        synchronized(stagingLock) {
            if (Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) purge(nowMillis())
        }
    }

    private fun existingReady(token: String): Path? {
        if (!tokenShape.matches(token) || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) return null
        val ready = root.resolve("$token.ready")
        if (!Files.isRegularFile(ready, LinkOption.NOFOLLOW_LINKS)) return null
        return try {
            if (!expired(ready, nowMillis()) && Files.size(ready) in 1L..MAX_BYTES.toLong()) ready
            else { remove(ready); null }
        } catch (_: NoSuchFileException) {
            null
        }
    }

    private fun managedFiles(): List<Path> = Files.newDirectoryStream(root).use { entries ->
        entries.filter { stagedFileShape.matches(it.fileName.toString()) }
    }

    private fun purge(now: Long) {
        managedFiles().forEach { path ->
            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) ||
                runCatching { expired(path, now) }.getOrDefault(false)) remove(path)
        }
    }

    private fun expired(file: Path, now: Long): Boolean {
        val written = Files.getLastModifiedTime(file, LinkOption.NOFOLLOW_LINKS).toMillis()
        // Drop implausibly future files after a large wall-clock change too.
        return written <= now - RETENTION_MS || written > now + CLOCK_SKEW_MS
    }

    private fun remove(file: Path) {
        runCatching { Files.deleteIfExists(file) }
    }

    private companion object {
        val stagingLock = Any()
        val tokenShape = Regex("[a-f0-9]{32}")
        val stagedFileShape = Regex("[a-f0-9]{32}\\.(ready|writing|partial)")
        const val RETENTION_MS = 60 * 60 * 1_000L
        const val CLOCK_SKEW_MS = 2 * 60 * 1_000L
        const val MAX_FILES = 4
        const val MAX_BYTES = 128 * 1024 * 1024
    }
}
