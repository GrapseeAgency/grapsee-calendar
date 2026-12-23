package com.grapsee.calendar

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

internal const val CALENDAR_DIGEST_ACTION = "com.grapsee.calendar.DAILY_DIGEST"
private const val DIGEST_STATE = "calendar_digest_schedule"
private const val DIGEST_NOTIFICATION_TAG = "daily-calendar-digest"
private const val DIGEST_GRACE_MILLIS = 60L * 60 * 1000
internal data class DigestSlot(val date: LocalDate, val due: Instant)

private fun digestState(context: Context) = context.getSharedPreferences(DIGEST_STATE, Context.MODE_PRIVATE)
private fun digestIntent(context: Context, token: String) =
    Intent(context, CalendarNoticeReceiver::class.java).setAction(CALENDAR_DIGEST_ACTION)
        .setData(Uri.parse("calendar-digest://local/$token"))
private fun digestAlarm(context: Context, token: String, create: Boolean): PendingIntent? =
    PendingIntent.getBroadcast(context, 0, digestIntent(context,token),
        PendingIntent.FLAG_IMMUTABLE or if(create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE)
private fun digestDate(raw: String?): LocalDate? = raw?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
private fun minuteAt(at: Instant, zone: ZoneId) = at.atZone(zone).let { it.hour*60+it.minute }
private fun digestDue(date: LocalDate, minute: Int, zone: ZoneId): Instant =
    date.atTime(LocalTime.of(minute/60,minute%60)).atZone(zone).toInstant()

internal fun nextDigestSlot(
    now: Instant, zone: ZoneId, minute: Int, quietStart: Int?, quietEnd: Int?, last: LocalDate?,
): DigestSlot? {
    if(minute !in 0..1439 || quietAt(minute,quietStart,quietEnd)) return null
    val today=now.atZone(zone).toLocalDate()
    var date=if(last!=null && last>=today) last.plusDays(1) else today
    // DST may move one nonexistent wall-clock moment; skip it if the resulting instant is quiet.
    repeat(8) {
        val due=digestDue(date,minute,zone)
        if(due>now && due.atZone(zone).toLocalDate()==date &&
            !quietAt(minuteAt(due,zone),quietStart,quietEnd)) return DigestSlot(date,due)
        date=date.plusDays(1)
    }
    return null
}

private fun clearDigest(context: Context, cancelVisible: Boolean = false) {
    val state=digestState(context)
    val old=state.getString("token",null)
    // Invalidate before canceling: an already queued broadcast cannot pass the stored token check.
    if(!state.edit().remove("token").remove("due").remove("date").remove("minute").remove("zone").commit()) return
    if(old!=null) digestAlarm(context,old,false)?.let {
        context.getSystemService(AlarmManager::class.java).cancel(it);it.cancel()
    }
    if(cancelVisible)context.getSystemService(NotificationManager::class.java).cancel(DIGEST_NOTIFICATION_TAG,1)
}

/** One non-exact, local alarm. Called only after successful saved settings/events and on normal app reopen. */
internal fun reconcileCalendarDigest(context: Context, prefs: NoticePreferences) {
    val app=context.applicationContext
    synchronized(CalendarNoticeReceiver::class.java) {
        val minute=prefs.digestMinute
        if(!prefs.localEnabled || minute==null || minute !in 0..1439 ||
            !noticePermissionGranted(app) || quietAt(minute,prefs.quietStart,prefs.quietEnd)) {
            clearDigest(app,cancelVisible=true);return
        }
        val state=digestState(app)
        val now=Instant.now()
        val zone=ZoneId.systemDefault()
        val today=now.atZone(zone).toLocalDate()
        val last=digestDate(state.getString("deliveredDate",null))
        val priorToken=state.getString("token",null)
        val priorDate=digestDate(state.getString("date",null))
        val priorDue=state.getLong("due",-1L)
        val preserve=priorToken!=null && priorDate!=null && priorDate>=today &&
            (last==null || priorDate>last) && priorDue>0 &&
            state.getInt("minute",-1)==minute && state.getString("zone",null)==zone.id &&
            priorDue==digestDue(priorDate,minute,zone).toEpochMilli() &&
            priorDue>=now.toEpochMilli()-DIGEST_GRACE_MILLIS &&
            !quietAt(minuteAt(Instant.ofEpochMilli(priorDue),zone),prefs.quietStart,prefs.quietEnd)
        val slot=if(preserve)DigestSlot(requireNotNull(priorDate),Instant.ofEpochMilli(priorDue))
            else nextDigestSlot(now,zone,minute,prefs.quietStart,prefs.quietEnd,last)
        if(slot==null) {clearDigest(app);return}
        val token=if(preserve)requireNotNull(priorToken) else UUID.randomUUID().toString()
        if(!preserve && priorToken!=null)clearDigest(app)
        if(!state.edit().putString("token",token).putString("date",slot.date.toString())
                .putLong("due",slot.due.toEpochMilli()).putInt("minute",minute).putString("zone",zone.id).commit())return
        val alarm=digestAlarm(app,token,true) ?: return
        // Re-arm the same identity after reopen if Android discarded the alarm (e.g. reboot).
        // No exact alarm privilege and no boot receiver: Android may defer or drop it until reopen.
        runCatching {
            app.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP, maxOf(slot.due.toEpochMilli(),now.toEpochMilli()+1000),alarm)
        }
    }
}

/** A digest shows only the count of today's saved events, excluding muted calendars. */
internal fun eventCountForDigest(events: List<Entry>, date: LocalDate, localZone: ZoneId, prefs: NoticePreferences): Int =
    events.asSequence().filterNot { it.bucketId in prefs.mutedCalendarIds }.sumOf { event ->
        if(event.zoneId==null || event.start==null) {
            effectiveEventDates(event,date,date).count()
        } else {
            // A locked event may begin on a different civil day in the device zone.
            effectiveEventDates(event,date.minusDays(2),date.plusDays(2)).count { occurrence ->
                lockedEventInterval(event,occurrence)?.first?.atZone(localZone)?.toLocalDate()==date
            }
        }
    }

private fun showDigest(context: Context, count: Int) {
    ensureCalendarNoticeChannel(context)
    val open=PendingIntent.getActivity(context,0,Intent(context,MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val summary=when(count) {
        0 -> "No calendar events begin today."
        1 -> "1 calendar event begins today."
        else -> "$count calendar events begin today."
    }
    val public=Notification.Builder(context,CALENDAR_NOTICE_CHANNEL)
        .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Calendar update").build()
    val notice=Notification.Builder(context,CALENDAR_NOTICE_CHANNEL)
        .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Daily calendar digest")
        .setContentText(summary).setAutoCancel(true).setContentIntent(open)
        .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(public).build()
    runCatching { context.getSystemService(NotificationManager::class.java).notify(DIGEST_NOTIFICATION_TAG,1,notice) }
}

/** Uses the receiver's goAsync lifetime and durable, private normal-calendar records only. */
internal fun deliverCalendarDigest(context: Context, intent: Intent, finished: () -> Unit) {
    val app=context.applicationContext
    val acceptedToken=intent.data?.lastPathSegment
    if(intent.action!=CALENDAR_DIGEST_ACTION || acceptedToken==null) {finished();return}
    val task=Thread {
        try {
            synchronized(CalendarNoticeReceiver::class.java) {
                val state=digestState(app)
                if(acceptedToken!=state.getString("token",null))return@synchronized
                val scheduledDate=digestDate(state.getString("date",null))
                val scheduledDue=state.getLong("due",-1L)
                val scheduledZone=state.getString("zone",null)
                val scheduledMinute=state.getInt("minute",-1)
                val previous=digestDate(state.getString("deliveredDate",null))
                val stored=Store(app)
                val prefs=runCatching { stored.workspace.load(CalendarWorkspace()).notice }.getOrNull()
                // Never deliver a digest using stale settings or unreadable data.
                if(prefs==null) {clearDigest(app);return@synchronized}
                val now=Instant.now()
                val zone=ZoneId.systemDefault()
                val today=now.atZone(zone).toLocalDate()
                val dueValid=scheduledDate==today && scheduledDue>0 &&
                    scheduledMinute in 0..1439 &&
                    scheduledZone==zone.id && prefs.digestMinute==scheduledMinute &&
                    scheduledDue==digestDue(today,scheduledMinute,zone).toEpochMilli() &&
                    now.toEpochMilli()>=scheduledDue &&
                    now.toEpochMilli()-scheduledDue<=DIGEST_GRACE_MILLIS
                if(now.toEpochMilli()<scheduledDue && prefs.localEnabled && scheduledZone==zone.id) {
                    reconcileCalendarDigest(app,prefs);return@synchronized
                }
                clearDigest(app)
                if(dueValid && (previous==null || today>previous) && prefs.localEnabled &&
                    noticePermissionGranted(app) && !quietAt(minuteAt(now,zone),prefs.quietStart,prefs.quietEnd)) {
                    val count=runCatching { eventCountForDigest(stored.load(),today,zone,prefs) }.getOrNull()
                    if(count!=null && noticePermissionGranted(app) &&
                        state.edit().putString("deliveredDate",today.toString()).commit()) {
                        showDigest(app,count)
                    }
                }
                reconcileCalendarDigest(app,prefs)
            }
        } catch (_: Exception) {
            // Corrupt files or unavailable platform services never reveal calendar data.
        } finally { finished() }
    }
    try { task.start() } catch (_: Exception) { finished() }
}
