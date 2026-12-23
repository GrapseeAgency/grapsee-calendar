package com.grapsee.calendar

/**
 * Return only older candidates for pruning, reserving one slot for the new
 * successfully committed safety snapshot irrespective of wall-clock rollback,
 * equal timestamps, or random file-name ordering.
 */
internal fun evictCalendarBackups(existing: List<String>, committed: String, maxRetained: Int = 12): Set<String> {
    require(maxRetained > 0)
    val names = existing.toSet()
    require(committed in names) { "The committed backup is missing." }
    return names.asSequence()
        .filter { it != committed }
        .sortedDescending()
        .drop(maxRetained - 1)
        .toSet()
}
