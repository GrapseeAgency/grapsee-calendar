package com.grapsee.calendar

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class RepeatUnit { DAYS, WEEKS, MONTHS, YEARS }

/**
 * A local civil rule anchored to the original start date. Weekdays are ISO 1–7.
 * Monthly rules with the anchor weekday use its ordinal, e.g. the second Tuesday;
 * empty monthly weekdays use the numeric day of month and skip invalid dates.
 */
data class CalendarRepeat(
    val unit: RepeatUnit,
    val interval: Int = 1,
    val weekdays: Set<Int> = emptySet(),
    val until: LocalDate? = null,
    val count: Int? = null,
) {
    fun validate(start: LocalDate): CalendarRepeat {
        require(start in CALENDAR_FIRST_DAY..CALENDAR_LAST_DAY)
        require(interval in 1..366) { "Repeat interval must be between 1 and 366." }
        require(weekdays.all { it in 1..7 }) { "Choose valid repeat weekdays." }
        val anchor = start.dayOfWeek.value
        when (unit) {
            RepeatUnit.WEEKS -> require(weekdays.isEmpty() || anchor in weekdays) {
                "Include the start date’s weekday, or change the start date."
            }
            RepeatUnit.MONTHS -> require(weekdays.isEmpty() || weekdays == setOf(anchor)) {
                "Monthly weekday repeats use the start date’s weekday."
            }
            else -> require(weekdays.isEmpty()) { "This repeat frequency does not take weekdays." }
        }
        require(until == null || count == null) { "Choose only one way to end this repeat." }
        require(until == null || until in start..CALENDAR_LAST_DAY) { "Repeat cannot end before it starts or after 2100." }
        require(count == null || count in 1..10000) { "Choose 1–10,000 occurrences." }
        return this
    }
}

internal val CALENDAR_FIRST_DAY: LocalDate = LocalDate.of(1900, 1, 1)
internal val CALENDAR_LAST_DAY: LocalDate = LocalDate.of(2100, 12, 31)
private val supportedZones: Set<String> by lazy { ZoneId.getAvailableZoneIds() + "UTC" }

internal fun calendarZone(id: String): ZoneId {
    require(id in supportedZones) { "Choose a recognized IANA time zone." }
    return ZoneId.of(id)
}

internal fun wallTime(day: LocalDate, minute: Int): LocalDateTime =
    day.atStartOfDay().plusMinutes(minute.toLong())

/** The first instant in an overlap (RFC 5545), or null for a spring-gap wall time. */
internal fun lockedWallInstant(day: LocalDate, minute: Int, zone: ZoneId): Instant? {
    val local = wallTime(day, minute)
    return zone.rules.getValidOffsets(local).firstOrNull()?.let(local::toInstant)
}

/**
 * One locked event’s resolved interval. Repeats keep the local start in the
 * selected zone and the same exact elapsed duration as the original (RFC 5545
 * DTSTART/DTEND semantics). An invalid recurring start is skipped, not shifted.
 */
fun lockedEventInterval(event: Entry, occurrenceDay: LocalDate = event.day): Pair<Instant, Instant>? {
    require(event.displaySegment==null) { "Resolve the original series, not a device display segment." }
    val zone = calendarZone(event.zoneId ?: return null)
    val start = event.start ?: return null
    val end = event.end ?: return null
    val anchor = event.seriesStartDay ?: event.day
    val baseStart = lockedWallInstant(anchor, start, zone) ?: return null
    val baseEnd = lockedWallInstant(anchor, end, zone) ?: return null
    if (baseEnd <= baseStart) return null
    val first = if (occurrenceDay == anchor) baseStart else lockedWallInstant(occurrenceDay, start, zone) ?: return null
    return first to first.plus(Duration.between(baseStart, baseEnd))
}

private fun monday(day: LocalDate): LocalDate = day.minusDays((day.dayOfWeek.value - 1).toLong())

/** Generates at most the supported civil calendar, jumping near [floor] for unlimited rules. */
private fun candidates(start: LocalDate, rule: CalendarRepeat, floor: LocalDate, ceiling: LocalDate): Sequence<LocalDate> = sequence {
    val interval = rule.interval.toLong()
    when (rule.unit) {
        RepeatUnit.DAYS -> {
            var day = start.plusDays((ChronoUnit.DAYS.between(start, floor) / interval) * interval)
            while (day <= ceiling) {
                if (day >= floor) yield(day)
                day = day.plusDays(interval)
            }
        }
        RepeatUnit.WEEKS -> {
            val anchor = monday(start)
            val offsets = (rule.weekdays.ifEmpty { setOf(start.dayOfWeek.value) }).sorted().map { (it - 1).toLong() }
            var week = anchor.plusWeeks((ChronoUnit.WEEKS.between(anchor, monday(floor)) / interval) * interval)
            while (week <= ceiling) {
                offsets.forEach { offset ->
                    val day = week.plusDays(offset)
                    if (day in floor..ceiling) yield(day)
                }
                week = week.plusWeeks(interval)
            }
        }
        RepeatUnit.MONTHS -> {
            val anchor = YearMonth.from(start)
            val last = YearMonth.from(ceiling)
            val ordinal = (start.dayOfMonth - 1) / 7
            var month = anchor.plusMonths((ChronoUnit.MONTHS.between(anchor, YearMonth.from(floor)) / interval) * interval)
            while (month <= last) {
                val monthStart = month.atDay(1)
                val number = if (rule.weekdays.isEmpty()) start.dayOfMonth else {
                    val offset = (start.dayOfWeek.value - monthStart.dayOfWeek.value + 7) % 7
                    1 + offset + 7 * ordinal
                }
                if (number <= month.lengthOfMonth()) {
                    val day = month.atDay(number)
                    if (day in floor..ceiling) yield(day)
                }
                month = month.plusMonths(interval)
            }
        }
        RepeatUnit.YEARS -> {
            var year = start.year.toLong() + ((floor.year.toLong() - start.year) / interval) * interval
            while (year <= ceiling.year) {
                val month = YearMonth.of(year.toInt(), start.month)
                if (start.dayOfMonth <= month.lengthOfMonth()) {
                    val day = month.atDay(start.dayOfMonth)
                    if (day in floor..ceiling) yield(day)
                }
                year += interval
            }
        }
    }
}

private fun scheduledDates(
    start: LocalDate,
    rule: CalendarRepeat,
    from: LocalDate,
    to: LocalDate,
    accepted: (LocalDate) -> Boolean,
): Sequence<LocalDate> {
    rule.validate(start)
    val earliest = maxOf(from, start, CALENDAR_FIRST_DAY)
    val latest = minOf(to, rule.until ?: CALENDAR_LAST_DAY, CALENDAR_LAST_DAY)
    if (earliest > latest) return emptySequence()
    // Count is a series total; earlier valid starts consume the budget even
    // when the caller is currently displaying a later day or month.
    val floor = if (rule.count == null) earliest else start
    val all = candidates(start, rule, floor, latest).filter(accepted)
    return (rule.count?.let(all::take) ?: all).filter { it >= earliest }
}

fun repeatDates(start: LocalDate, rule: CalendarRepeat, from: LocalDate, to: LocalDate): List<LocalDate> =
    scheduledDates(start, rule, from, to) { true }.toList()

internal fun effectiveEventDates(event: Entry, from: LocalDate, to: LocalDate): Sequence<LocalDate> {
    val rule = event.repeat ?: return if (event.day in from..to) sequenceOf(event.day) else emptySequence()
    val zone = event.zoneId?.let(::calendarZone)
    val startMinute = event.start
    return scheduledDates(event.day, rule, from, to) {
        zone == null || (startMinute != null && lockedWallInstant(it, startMinute, zone) != null)
    }
}

/**
 * UI projections only: id is the actual series id; use occurrenceKey to key
 * multiple rows. Edit/delete/export must look up the saved series by id.
 */
fun occurrencesBetween(events: List<Entry>, from: LocalDate, to: LocalDate): List<Entry> {
    if (from > to) return emptyList()
    return events.asSequence().flatMap { event ->
        effectiveEventDates(event, from, to).map {
            if (it == event.day) event
            else event.copy(day = it, occurrenceDay = it, seriesStartDay = event.day)
        }
    }.sortedWith(Entry.order).toList()
}


/** Next quarter-hour opening in the draft's actual zone. Compare occupied
 * instants (including recurring locked events on neighbouring civil dates).
 * Floating/all-day commitments use the device zone, and invalid DST-gap
 * candidates are never presented as openings. */
internal fun calendarNextTimedOpening(
    events: List<Entry>, day: LocalDate, after: Int, duration: Int,
    editingId: String?, draftZoneId: String?, deviceZone: ZoneId,
): Int? {
    if (day !in CALENDAR_FIRST_DAY..CALENDAR_LAST_DAY || after !in 0..1439 || duration !in 1..1439) return null
    val draftZone = draftZoneId?.let(::calendarZone) ?: deviceZone
    val occupied = occurrencesBetween(
        events.filterNot { it.id == editingId },
        maxOf(CALENDAR_FIRST_DAY, day.minusDays(3)), minOf(CALENDAR_LAST_DAY, day.plusDays(3)),
    ).mapNotNull { event ->
        if (event.start == null || event.end == null) {
            event.day.atStartOfDay(deviceZone).toInstant() to event.day.plusDays(1).atStartOfDay(deviceZone).toInstant()
        } else if (event.zoneId != null) lockedEventInterval(event)
        else {
            wallTime(event.day, event.start).atZone(deviceZone).toInstant() to
                wallTime(event.day, event.end).atZone(deviceZone).toInstant()
        }
    }.filter { (from, to) -> from < to }
    for (minute in ((after / 15 + 1) * 15)..(1439 - duration) step 15) {
        val from = lockedWallInstant(day, minute, draftZone) ?: continue
        val to = lockedWallInstant(day, minute + duration, draftZone) ?: continue
        if (from < to && occupied.none { (a,b) -> from < b && a < to }) return minute
    }
    return null
}
