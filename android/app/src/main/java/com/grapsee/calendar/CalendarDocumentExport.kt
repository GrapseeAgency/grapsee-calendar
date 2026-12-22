package com.grapsee.calendar

import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class CalendarDocumentResult { CANCELLED, NO_SNAPSHOT, SAVED }

/** Write the one reviewed snapshot only after the document picker returns a destination. */
internal fun <Destination : Any> writeCalendarDocument(
    destination: Destination?,
    snapshot: ByteArray?,
    open: (Destination) -> OutputStream?,
): CalendarDocumentResult {
    if (destination == null) return CalendarDocumentResult.CANCELLED
    if (snapshot == null || snapshot.isEmpty()) return CalendarDocumentResult.NO_SNAPSHOT
    val output = open(destination) ?: throw IOException("The document provider did not open a stream.")
    output.use { it.write(snapshot) }
    return CalendarDocumentResult.SAVED
}

/** Await the provider in the calendar screen's scope, not the dismissible event editor. */
internal fun <Destination : Any> launchCalendarDocumentWrite(
    screenScope: CoroutineScope,
    io: CoroutineDispatcher,
    destination: Destination?,
    snapshot: ByteArray?,
    open: (Destination) -> OutputStream?,
    onFinished: (Result<CalendarDocumentResult>) -> Unit,
): Job = screenScope.launch {
    val result = try {
        Result.success(withContext(io) { writeCalendarDocument(destination, snapshot, open) })
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failed: Exception) {
        Result.failure(failed)
    }
    onFinished(result)
}
