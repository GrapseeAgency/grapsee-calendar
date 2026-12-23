package com.grapsee.calendar

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

internal const val CALENDAR_NOTICE_CHANNEL = "calendar-event-reminders"
private const val NOTICE_STORE = "calendar_notice_schedule"
private const val NOTICE_ACTION = "com.grapsee.calendar.DELIVER_NOTICE"
private const val SNOOZE_ACTION = "com.grapsee.calendar.SNOOZE_NOTICE"

internal fun noticePermissionGranted(context: Context): Boolean =
    (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
        context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

internal fun ensureCalendarNoticeChannel(context: Context) {
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(
        NotificationChannel(CALENDAR_NOTICE_CHANNEL, "Calendar reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Local reminders for calendar events"
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
    )
}

internal fun quietAt(minute: Int, start: Int?, end: Int?): Boolean =
    start != null && end != null && start != end &&
        if (start < end) minute in start until end else minute >= start || minute < end

private fun minuteOfDay(instant: Instant): Int = ZonedDateTime.ofInstant(instant, ZoneId.systemDefault()).let { it.hour * 60 + it.minute }
private fun noticeStore(context: Context) = context.getSharedPreferences(NOTICE_STORE, Context.MODE_PRIVATE)
private fun noticeIntent(context: Context, token: String, action: String = NOTICE_ACTION) =
    Intent(context, CalendarNoticeReceiver::class.java).setAction(action).setData(Uri.parse("calendar-notice://local/$token"))
private fun alarmFor(context: Context, token: String, data: Intent?, create: Boolean): PendingIntent? =
    PendingIntent.getBroadcast(context, 0, data ?: noticeIntent(context, token),
        PendingIntent.FLAG_IMMUTABLE or if (create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE)

/**
 * Reconcile saved events/preferences with OS alarms. Non-exact, local, without special alarm access.
 * Android may defer delivery or drop alarms on reboot; reconcile when app opens and after durable saves.
 * Pass the saved series list (not projected UI rows); expand actual occurrence dates and locked zones.
 */
internal fun syncCalendarNotices(context: Context, events: List<Entry>, prefs: NoticePreferences) {
    val context = context.applicationContext
    val store = noticeStore(context)
    val alarm = context.getSystemService(AlarmManager::class.java)
    val notificationManager = context.getSystemService(NotificationManager::class.java)
    synchronized(CalendarNoticeReceiver::class.java) {
        val existing = store.getStringSet("tokens", emptySet()).orEmpty()
        // Invalidate old broadcasts first (including pending snoozes) so stale event details cannot fire.
        if (!store.edit().putStringSet("tokens", emptySet()).putBoolean("enabled", false).commit()) return
        existing.forEach { token ->
            alarmFor(context, token, null, false)?.let { alarm.cancel(it); it.cancel() }
            notificationManager.cancel(token, 1)
        }
        if (!prefs.localEnabled || !noticePermissionGranted(context)) return
        ensureCalendarNoticeChannel(context)
        val now = Instant.now()
        // Schedule the earliest future reminders; avoids a large backlog of platform alarms.
        val limit = now.plusSeconds(366L * 24 * 3600)
        data class Candidate(val event: Entry, val whenAt: Instant)
        val localZone=ZoneId.systemDefault()
        val from=now.atZone(localZone).toLocalDate().minusDays(2)
        val until=limit.atZone(localZone).toLocalDate().plusDays(2)
        // Retain only the earliest bounded candidates in memory even for dense recurring series.
        val earliest=java.util.PriorityQueue<Candidate>(compareByDescending { it.whenAt })
        events.asSequence().filter { it.bucketId !in prefs.mutedCalendarIds }.forEach { event ->
            effectiveEventDates(event,from,until).forEach dateLoop@{ day ->
                val localMinute = event.start ?: prefs.allDayMinute
                val start = if(event.zoneId!=null && event.start!=null)
                    lockedEventInterval(event,day)?.first ?: return@dateLoop
                else day.atTime(LocalTime.of(localMinute / 60, localMinute % 60)).atZone(localZone).toInstant()
                val times = if (event.start == null) listOf(start)
                    else listOfNotNull(prefs.firstLead, prefs.secondLead).distinct().map { start.minusSeconds(it * 60L) }
                times.filter { it>now && it<=limit && !quietAt(minuteOfDay(it),prefs.quietStart,prefs.quietEnd) }.forEach { at ->
                    val candidate=Candidate(event,at)
                    if(earliest.size<120) earliest.add(candidate)
                    else if(at<earliest.peek().whenAt) { earliest.poll();earliest.add(candidate) }
                }
            }
        }
        val candidates=earliest.sortedBy { it.whenAt }
        val planned = candidates.map { candidate -> UUID.randomUUID().toString() to candidate }
        if (!store.edit().putStringSet("tokens", planned.map { it.first }.toSet())
                .putBoolean("enabled", true)
                .putInt("quietStart", prefs.quietStart ?: -1)
                .putInt("quietEnd", prefs.quietEnd ?: -1)
                .putInt("snooze", prefs.snoozeMinutes).commit()) return
        planned.forEach { (token, candidate) ->
            val intent = noticeIntent(context, token).putExtra("title", candidate.event.title).putExtra("due", candidate.whenAt.toEpochMilli())
            alarmFor(context, token, intent, true)?.let {
                runCatching { alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, candidate.whenAt.toEpochMilli(), it) }
            }
        }
    }
}

/** Explicit, non-exported broadcast. Quiet periods suppress a delayed alarm or snooze too. */
class CalendarNoticeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val token = intent.data?.lastPathSegment ?: return
        val title = intent.getStringExtra("title") ?: return
        val store = noticeStore(context)
        synchronized(CalendarNoticeReceiver::class.java) {
            if (!store.getBoolean("enabled", false) || token !in store.getStringSet("tokens", emptySet()).orEmpty() || !noticePermissionGranted(context)) return
            val q1 = store.getInt("quietStart", -1).takeIf { it >= 0 }
            val q2 = store.getInt("quietEnd", -1).takeIf { it >= 0 }
            val notificationManager = context.getSystemService(NotificationManager::class.java)
            if (intent.action == SNOOZE_ACTION) {
                notificationManager.cancel(token, 1)
                val due = Instant.now().plusSeconds(store.getInt("snooze", 5).coerceIn(1, 60) * 60L)
                if (quietAt(minuteOfDay(due), q1, q2)) return
                val next = noticeIntent(context, token).putExtra("title", title).putExtra("due", due.toEpochMilli())
                alarmFor(context, token, next, true)?.let {
                    runCatching { context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due.toEpochMilli(), it) }
                }
                return
            }
            if (intent.action != NOTICE_ACTION || quietAt(minuteOfDay(Instant.now()), q1, q2)) return
            val due = intent.getLongExtra("due", -1L)
            // Avoid delivering an outdated reminder long after OS postponement.
            if (due < 0 || Instant.now().toEpochMilli() - due > 60L * 60 * 1000) return
            ensureCalendarNoticeChannel(context)
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val snooze = PendingIntent.getBroadcast(context, 0, noticeIntent(context, token, SNOOZE_ACTION).putExtra("title", title),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val minutes = store.getInt("snooze", 5)
            val notification = Notification.Builder(context, CALENDAR_NOTICE_CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title).setContentText("Calendar event reminder").setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(Notification.Builder(context, CALENDAR_NOTICE_CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Calendar reminder").build())
                .setContentIntent(open).addAction(Notification.Action.Builder(null, "Snooze ${minutes}m", snooze).build()).build()
            runCatching { notificationManager.notify(token, 1, notification) }
        }
    }
}
