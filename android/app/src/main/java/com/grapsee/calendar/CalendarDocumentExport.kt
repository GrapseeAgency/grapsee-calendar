package com.grapsee.calendar

import java.io.IOException
import java.io.OutputStream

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
