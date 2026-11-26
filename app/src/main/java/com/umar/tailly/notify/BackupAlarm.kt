package com.umar.tailly.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.umar.tailly.data.backup.AutoBackup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Wakes Tailly once a day, around 2 AM, to make the automatic backup (AutoBackup).
 *
 * "Around": this is an inexact alarm on purpose. Android groups such alarms to save battery, so it may
 * run some minutes later. A backup doesn't need the exact minute, and inexact alarms need no permission.
 *
 * If the phone is off at that time, nothing is lost: the app also checks when it is opened and when it
 * is left (MainActivity), and backs up then if today's backup is still missing.
 */
object BackupAlarm {

    private const val ACTION = "com.umar.tailly.action.AUTO_BACKUP"
    private val TIME: LocalTime = LocalTime.of(2, 0)

    /** Sets (or resets) the daily alarm. Safe to call often: it replaces the one already set. */
    fun schedule(context: Context) {
        val ctx = context.applicationContext
        val am = ctx.getSystemService(AlarmManager::class.java)
        var first = LocalDate.now().atTime(TIME)
        if (!first.isAfter(java.time.LocalDateTime.now())) first = first.plusDays(1)
        val at = first.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        am.setInexactRepeating(AlarmManager.RTC_WAKEUP, at, AlarmManager.INTERVAL_DAY, intent(ctx))
    }

    private fun intent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context, 9100, Intent(context, BackupAlarmReceiver::class.java).setAction(ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    internal fun isOurs(intent: Intent) = intent.action == ACTION
}

/** The daily alarm went off: back up if today has no backup yet. */
class BackupAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!BackupAlarm.isOurs(intent)) return
        // goAsync: tells Android "I'm still working" so the process isn't stopped before the file is written
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try { runCatching { AutoBackup.runIfDue(context.applicationContext) } } finally { pending.finish() }
        }
    }
}
