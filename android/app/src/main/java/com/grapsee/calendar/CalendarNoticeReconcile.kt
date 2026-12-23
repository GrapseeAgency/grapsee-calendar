package com.grapsee.calendar

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** No event content is persisted by this record. */
internal data class NoticeIdentity(val eventId: String, val day: LocalDate, val originalAt: Instant)
internal data class NoticeRecord(
    val identity: NoticeIdentity,
    val due: Instant,
    val snoozed: Boolean = false,
    val delivered: Boolean = false,
    val manualTravel: Boolean = false,
    /** Zone used for a floating/all-day original, not a restriction on a user's accepted snooze. */
    val originalZone: ZoneId? = null,
)
internal data class OriginalNotice(val at: Instant, val manualTravel: Boolean = false)
internal data class NoticeCandidate(
    val event: Entry,
    val record: NoticeRecord,
    /** Replacing the matching original in the new zone must not schedule a second alert. */
    val currentOriginal: NoticeIdentity = record.identity,
)
internal fun NoticeRecord.usesCurrentClock(zone: ZoneId): Boolean =
    snoozed || originalZone == null || originalZone == zone
internal const val NOTICE_CAPACITY = 120
internal const val NOTICE_LATE_SECONDS = 3600L
internal const val MAX_SNOOZE_MINUTES = 120
internal fun normalizedSnoozeMinutes(value: Int): Int = value.coerceIn(1, MAX_SNOOZE_MINUTES)

internal fun noticeMinute(at: Instant, zone: ZoneId): Int = at.atZone(zone).let { it.hour * 60 + it.minute }
internal fun quietAt(minute: Int, start: Int?, end: Int?): Boolean =
    start != null && end != null && start != end &&
        if (start < end) minute in start until end else minute >= start || minute < end

internal fun originalNotices(event: Entry, day: LocalDate, prefs: NoticePreferences, localZone: ZoneId): List<OriginalNotice> {
    val localMinute = event.start ?: prefs.allDayMinute
    val start = if (event.zoneId != null && event.start != null)
        lockedEventInterval(event, day)?.first ?: return emptyList()
    else day.atTime(LocalTime.of(localMinute / 60, localMinute % 60)).atZone(localZone).toInstant()
    if (event.start == null) return listOf(OriginalNotice(start))
    val travelLead = prefs.travelLead
    // If a default lead and the manual buffer land at the same instant, send
    // one reminder with the user's more specific label.
    return listOfNotNull(prefs.firstLead, prefs.secondLead, travelLead).distinct()
        .map { lead -> OriginalNotice(start.minusSeconds(lead * 60L), lead == travelLead) }
}
internal fun originalNoticeTimes(event: Entry, day: LocalDate, prefs: NoticePreferences, localZone: ZoneId): List<Instant> =
    originalNotices(event, day, prefs, localZone).map { it.at }

/** Restored snoozes must still correspond to a valid original reminder, not merely an existing series ID.
 * Refreshes use the current event object (including current title); no content is stored in a record.
 */
internal fun restoreNoticeSnoozes(
    records: Collection<NoticeRecord>, events: List<Entry>, prefs: NoticePreferences, now: Instant, localZone: ZoneId,
): List<NoticeCandidate> {
    if (!prefs.localEnabled) return emptyList()
    val current = events.associateBy { it.id }
    return records.asSequence().filter { it.snoozed && !it.delivered && it.due > it.identity.originalAt &&
        it.due > now.minusSeconds(NOTICE_LATE_SECONDS) && it.due <= now.plusSeconds(MAX_SNOOZE_MINUTES * 60L) }
        .mapNotNull { record ->
            val event = current[record.identity.eventId] ?: return@mapNotNull null
            if (event.bucketId in prefs.mutedCalendarIds) return@mapNotNull null
            val day = record.identity.day
            if (effectiveEventDates(event, day, day).none()) return@mapNotNull null
            // Revalidate against the original wall-time basis, then identify the same configured
            // lead in the current zone. The snooze itself is an elapsed-time promise, never
            // moved to a new wall-clock time. An edited/deleted/muted original still drops it.
            val previous = originalNotices(event, day, prefs, record.originalZone ?: localZone)
            val index = previous.indexOfFirst { it.at == record.identity.originalAt }
            val currentOriginal = originalNotices(event, day, prefs, localZone).getOrNull(index)
                ?: return@mapNotNull null
            // An existing snooze is not an exemption from newly enabled quiet hours.
            val effectiveDelivery = maxOf(now, record.due)
            if (quietAt(noticeMinute(record.due, localZone), prefs.quietStart, prefs.quietEnd) ||
                quietAt(noticeMinute(effectiveDelivery, localZone), prefs.quietStart, prefs.quietEnd)) return@mapNotNull null
            NoticeCandidate(event, record.copy(manualTravel = currentOriginal.manualTravel),
                NoticeIdentity(event.id, day, currentOriginal.at))
        }
        .sortedBy { it.record.due }.distinctBy { it.currentOriginal }.take(NOTICE_CAPACITY).toList()
}
