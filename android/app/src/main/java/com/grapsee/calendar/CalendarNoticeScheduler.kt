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
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import org.json.JSONObject

internal const val CALENDAR_NOTICE_CHANNEL = "calendar-event-reminders"
private const val NOTICE_STORE = "calendar_notice_schedule"
private const val NOTICE_ACTION = "com.grapsee.calendar.DELIVER_NOTICE"
private const val SNOOZE_ACTION = "com.grapsee.calendar.SNOOZE_NOTICE"

internal fun noticePermissionGranted(context: Context): Boolean =
    (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
        context.getSystemService(NotificationManager::class.java).let { manager ->
            manager.areNotificationsEnabled() &&
                manager.getNotificationChannel(CALENDAR_NOTICE_CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        }

internal fun ensureCalendarNoticeChannel(context: Context) {
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(
        NotificationChannel(CALENDAR_NOTICE_CHANNEL, "Calendar reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Local reminders for calendar events"
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
    )
}

private fun noticeStore(context: Context) = context.getSharedPreferences(NOTICE_STORE, Context.MODE_PRIVATE)
private fun noticeIntent(context: Context, token: String, action: String = NOTICE_ACTION) =
    Intent(context, CalendarNoticeReceiver::class.java).setAction(action).setData(Uri.parse("calendar-notice://local/$token"))
private fun alarmFor(context: Context, token: String, data: Intent?, create: Boolean): PendingIntent? =
    PendingIntent.getBroadcast(context, 0, data ?: noticeIntent(context, token),
        PendingIntent.FLAG_IMMUTABLE or if (create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE)

private fun readNoticeRecords(store: android.content.SharedPreferences): Map<String, NoticeRecord> =
    runCatching {
        val json = JSONObject(store.getString("records", "{}") ?: "{}")
        json.keys().asSequence().take(NOTICE_CAPACITY).mapNotNull { token ->
            runCatching {
                val item = json.getJSONObject(token)
                token to NoticeRecord(
                    NoticeIdentity(item.getString("eventId"), LocalDate.parse(item.getString("day")), Instant.ofEpochMilli(item.getLong("original"))),
                    Instant.ofEpochMilli(item.getLong("due")), item.getBoolean("snoozed"),
                    item.optBoolean("delivered", false), item.optBoolean("manualTravel", false),
                    item.optString("originalZone").takeIf(String::isNotEmpty)?.let(ZoneId::of))
            }.getOrNull()
        }.toMap()
    }.getOrDefault(emptyMap())
private fun encodeNoticeRecords(records: Map<String, NoticeRecord>): String = JSONObject().apply {
    records.forEach { (token, r) ->
        put(token, JSONObject().put("eventId", r.identity.eventId).put("day", r.identity.day.toString())
            .put("original", r.identity.originalAt.toEpochMilli()).put("due", r.due.toEpochMilli())
            .put("snoozed", r.snoozed).put("delivered", r.delivered).put("manualTravel", r.manualTravel)
            .put("originalZone", r.originalZone?.id))
    }
}.toString()

/**
 * Reconcile saved events/preferences with OS alarms. Non-exact, local, without special alarm access.
 * Android may defer delivery or drop alarms on reboot; reconcile when the app opens,
 * after durable saves, and when Android reports a time or time zone change.
 * Pass the saved series list (not projected UI rows); expand actual occurrence dates and locked zones.
 */
internal fun syncCalendarNotices(context: Context, events: List<Entry>, prefs: NoticePreferences) {
    val context = context.applicationContext
    val store = noticeStore(context)
    val alarm = context.getSystemService(AlarmManager::class.java)
    val notificationManager = context.getSystemService(NotificationManager::class.java)
    synchronized(CalendarNoticeReceiver::class.java) {
        val existing = store.getStringSet("tokens", emptySet()).orEmpty()
        val currentRecords = readNoticeRecords(store)
        val now = Instant.now()
        val localZone = ZoneId.systemDefault()
        val enabled = prefs.localEnabled && noticePermissionGranted(context)
        val restored = if (enabled) restoreNoticeSnoozes(
            currentRecords.filterKeys { it in existing }.values, events, prefs, now, localZone
        ) else emptyList()
        // Reserve capacity for snoozes before scheduling future original alerts.
        val room = NOTICE_CAPACITY - restored.size
        val restoredIdentities = restored.map { it.currentOriginal }.toSet()
        val limit = now.plusSeconds(366L * 24 * 3600)
        val from=now.atZone(localZone).toLocalDate().minusDays(2)
        val longestLead = listOfNotNull(prefs.firstLead, prefs.secondLead, prefs.travelLead).maxOrNull() ?: 0
        // Events can start outside the alarm horizon and still have a buffer inside it.
        val until=limit.atZone(localZone).toLocalDate().plusDays(longestLead / 1440L + 2L)
        val earliest=java.util.PriorityQueue<NoticeCandidate>(compareByDescending { it.record.due })
        if (enabled && room > 0) events.asSequence().filter { it.bucketId !in prefs.mutedCalendarIds }.forEach { event ->
            effectiveEventDates(event,from,until).forEach { day ->
                originalNotices(event,day,prefs,localZone).filter { original ->
                    original.at>now && original.at<=limit &&
                        !quietAt(noticeMinute(original.at,localZone),prefs.quietStart,prefs.quietEnd)
                }.forEach { original ->
                    val at = original.at
                    val identity=NoticeIdentity(event.id,day,at)
                    if(identity !in restoredIdentities){
                        val candidate=NoticeCandidate(event,NoticeRecord(identity,at,manualTravel=original.manualTravel,
                            originalZone=localZone.takeIf { event.zoneId == null || event.start == null }))
                        if(earliest.size<room) earliest.add(candidate)
                        else if(at<earliest.peek().record.due) { earliest.poll();earliest.add(candidate) }
                    }
                }
            }
        }
        val planned = (restored + earliest.sortedBy { it.record.due }).map { UUID.randomUUID().toString() to it }
        // Atomically publish generation and metadata before cancelling old intents. A failed
        // write leaves valid old alarms intact; new tokens reject stale old broadcasts.
        if (!store.edit().putStringSet("tokens", planned.map { it.first }.toSet())
                .putString("records", encodeNoticeRecords(planned.associate { (token,candidate) -> token to candidate.record }))
                .putBoolean("enabled", enabled)
                .putInt("quietStart", prefs.quietStart ?: -1)
                .putInt("quietEnd", prefs.quietEnd ?: -1)
                .putInt("snooze", prefs.snoozeMinutes).commit()) return
        existing.forEach { token ->
            alarmFor(context, token, null, false)?.let { alarm.cancel(it); it.cancel() }
            notificationManager.cancel(token, 1)
        }
        if (!enabled) return
        ensureCalendarNoticeChannel(context)
        planned.forEach { (token, candidate) ->
            val due = candidate.record.due.toEpochMilli()
            val intent = noticeIntent(context, token).putExtra("title", candidate.event.title).putExtra("due", due)
            alarmFor(context, token, intent, true)?.let {
                runCatching { alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, maxOf(now.toEpochMilli(),due), it) }
            }
        }
    }
}

/** Rebuild from durable normal-calendar data; never use preview records or supplied broadcast extras. */
private fun refreshCalendarAfterClockChange(context: Context) {
    val app = context.applicationContext
    synchronized(CalendarNoticeReceiver::class.java) {
        val store = Store(app)
        val defaults = NoticePreferences()
        val prefs = runCatching { store.workspace.load(CalendarWorkspace()).notice }.getOrDefault(defaults)
        val events = if (prefs.localEnabled && noticePermissionGranted(app)) runCatching { store.load() }.getOrNull()
            else emptyList()
        // Unreadable records invalidate stale notifications rather than trusting previous intent titles.
        val effective = if (events == null) defaults else prefs
        val data = events.orEmpty()
        runCatching { syncCalendarNotices(app, data, effective) }
            .onFailure { android.util.Log.w("CalendarNotices", "Local reminders could not be refreshed.") }
        runCatching { reconcileCalendarDigest(app, effective) }
            .onFailure { android.util.Log.w("CalendarNotices", "Local digest could not be refreshed.") }
    }
}

/** Non-exported. Only explicit alarm intents and the protected Android clock broadcasts are handled. */
class CalendarNoticeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_TIMEZONE_CHANGED || intent.action == Intent.ACTION_TIME_CHANGED) {
            val pending = goAsync()
            val app = context.applicationContext
            try {
                Thread({
                    try {
                        refreshCalendarAfterClockChange(app)
                    } catch (_: Exception) {
                        android.util.Log.w("CalendarNotices", "Calendar clock changes could not be reconciled.")
                    } finally {
                        pending.finish()
                    }
                }, "CalendarClockReconcile").start()
            } catch (_: Exception) {
                pending.finish()
            }
            return
        }
        if (intent.action == CALENDAR_DIGEST_ACTION) {
            val pending = goAsync()
            try {
                deliverCalendarDigest(context, intent) { pending.finish() }
            } catch (failure: Exception) {
                pending.finish()
                android.util.Log.w("CalendarDigest", "The local digest could not be delivered.", failure)
            }
            return
        }
        if (intent.action != NOTICE_ACTION && intent.action != SNOOZE_ACTION) return
        val token = intent.data?.lastPathSegment ?: return
        val title = intent.getStringExtra("title") ?: return
        val store = noticeStore(context)
        synchronized(CalendarNoticeReceiver::class.java) {
            if (!store.getBoolean("enabled", false) || token !in store.getStringSet("tokens", emptySet()).orEmpty() || !noticePermissionGranted(context)) return
            val records = readNoticeRecords(store)
            val record = records[token] ?: return
            val intentDue = intent.getLongExtra("due", -1L)
            if (intentDue != record.due.toEpochMilli()) return
            val now = Instant.now()
            if (now.isBefore(record.due) || now.isAfter(record.due.plusSeconds(NOTICE_LATE_SECONDS))) return
            val localZone = ZoneId.systemDefault()
            // Reject a previously planned floating alert if its alarm wins the race with the refresh.
            if (!record.usesCurrentClock(localZone)) return
            val q1 = store.getInt("quietStart", -1).takeIf { it >= 0 }
            val q2 = store.getInt("quietEnd", -1).takeIf { it >= 0 }
            val notificationManager = context.getSystemService(NotificationManager::class.java)
            if (intent.action == SNOOZE_ACTION) {
                if (!record.delivered) return
                val due = Instant.ofEpochMilli(now.plusSeconds(normalizedSnoozeMinutes(store.getInt("snooze", 5)) * 60L).toEpochMilli())
                if (quietAt(noticeMinute(due,localZone), q1, q2)) {
                    notificationManager.cancel(token,1)
                    return
                }
                // Save the accepted snooze before replacing the platform alarm.
                val update=record.copy(due=due,snoozed=true,delivered=false)
                if (!store.edit().putString("records",encodeNoticeRecords(records + (token to update))).commit()) return
                notificationManager.cancel(token, 1)
                val next = noticeIntent(context, token).putExtra("title", title).putExtra("due", due.toEpochMilli())
                alarmFor(context, token, next, true)?.let {
                    runCatching { context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due.toEpochMilli(), it) }
                }
                return
            }
            if (intent.action != NOTICE_ACTION || record.delivered || quietAt(noticeMinute(now,localZone), q1, q2)) return
            ensureCalendarNoticeChannel(context)
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val snooze = PendingIntent.getBroadcast(context, 0, noticeIntent(context, token, SNOOZE_ACTION).putExtra("title", title).putExtra("due", intentDue),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val minutes = normalizedSnoozeMinutes(store.getInt("snooze", 5))
            val notification = Notification.Builder(context, CALENDAR_NOTICE_CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(if (record.manualTravel) "Time to leave (manual buffer)" else "Calendar event reminder")
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(Notification.Builder(context, CALENDAR_NOTICE_CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Calendar reminder").build())
                .setContentIntent(open).addAction(Notification.Action.Builder(null, "Snooze ${minutes}m", snooze).build()).build()
            if (!store.edit().putString("records",encodeNoticeRecords(records + (token to record.copy(delivered=true)))).commit()) return
            runCatching { notificationManager.notify(token, 1, notification) }
        }
    }
}
