package com.umar.tailly.notify

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.umar.tailly.ui.common.AccountCards
import java.time.temporal.ChronoUnit
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.local.DebtDirection
import com.umar.tailly.data.local.Task
import com.umar.tailly.notify.ReminderPlanner.Kind
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.widget.Widgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Tailly's reminders in the notification shade (Figma 301:20257): task and debt reminders,
 * money task due, balance check day and the night "Anything to log today?".
 * Scheduled with AlarmManager (exact when Android allows it, otherwise inexact).
 *
 * Call [rescheduleAll] / [rescheduleAllAsync] after anything that changes them: a task or debt saved,
 * ticked or deleted, and the Settings · Notifications switches / night time / balance check day.
 * Boot, app update and time-zone changes are handled by [ReminderBootReceiver].
 */
object Reminders {

    const val CHANNEL_REMINDERS = "reminders"
    const val CHANNEL_MONEY = "money_due"
    const val CHANNEL_BALANCE = "balance_check"
    const val CHANNEL_NIGHT = "night"

    private const val ACTION_REMIND = "com.umar.tailly.action.REMIND"
    private const val EXTRA_KEY = "key"
    private const val EXTRA_AT = "at"
    private const val PREFS = "notify_alarms"
    private const val PREF_KEYS = "keys"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java)
        fun ch(id: String, name: Int, desc: Int, importance: Int) =
            NotificationChannel(id, context.getString(name), importance).apply { description = context.getString(desc) }
        nm.createNotificationChannels(listOf(
            ch(CHANNEL_REMINDERS, R.string.notify_channel_reminders, R.string.notify_channel_reminders_desc, NotificationManager.IMPORTANCE_HIGH),
            ch(CHANNEL_MONEY, R.string.notify_channel_money, R.string.notify_channel_money_desc, NotificationManager.IMPORTANCE_HIGH),
            ch(CHANNEL_BALANCE, R.string.notify_channel_balance, R.string.notify_channel_balance_desc, NotificationManager.IMPORTANCE_DEFAULT),
            ch(CHANNEL_NIGHT, R.string.notify_channel_night, R.string.notify_channel_night_desc, NotificationManager.IMPORTANCE_DEFAULT),
        ))
    }

    /** Fire-and-forget version of [rescheduleAll] (safe from the main thread). */
    fun rescheduleAllAsync(context: Context) {
        val app = context.applicationContext
        scope.launch { runCatching { rescheduleAll(app) } }
    }

    /** Cancels every Tailly alarm and sets them again from the saved tasks, debts and settings. */
    suspend fun rescheduleAll(context: Context) {
        val ctx = context.applicationContext
        ensureChannels(ctx)
        val plan = currentPlan(ctx, LocalDateTime.now())
        val am = ctx.getSystemService(AlarmManager::class.java)
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        val old = prefs.getStringSet(PREF_KEYS, emptySet()).orEmpty()
        val keep = plan.map { it.key }.toSet()
        (old - keep).forEach { am.cancel(alarmIntent(ctx, it, 0L)) }

        val zone = ZoneId.systemDefault()
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        for (p in plan) {
            val millis = p.at.atZone(zone).toInstant().toEpochMilli()
            val pi = alarmIntent(ctx, p.key, millis)
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
        }
        prefs.edit().putStringSet(PREF_KEYS, keep).apply()
    }

    private fun alarmIntent(context: Context, key: String, atMillis: Long): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java)
            .setAction(ACTION_REMIND)
            .setData(Uri.parse("tailly://reminder/" + Uri.encode(key)))
            .putExtra(EXTRA_KEY, key)
            .putExtra(EXTRA_AT, atMillis)
        return PendingIntent.getBroadcast(context, key.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private suspend fun currentPlan(ctx: Context, now: LocalDateTime): List<ReminderPlanner.Planned> {
        val app = ctx.app
        val store = app.profileStore
        if (store.profile.first() == null) return emptyList()
        val settings = ReminderPlanner.Settings(
            taskAndDebtReminders = store.notifyReminders.first(),
            moneyTaskDue = store.notifyMoneyTasks.first(),
            balanceCheck = store.notifyBalanceCheck.first(),
            balanceCheckDay = store.balanceCheckDay.first(),
            night = store.nightReminder.first(),
            nightTimes = store.nightReminderTimes.first(),
        )
        val tasks = app.taskRepository.allTasks.first()
        val debts = if (settings.taskAndDebtReminders) {
            app.peopleRepository.allDebts(now.toLocalDate()).first()
                .filter { !it.isSettled }
                .map { ReminderPlanner.DebtDue(it.details.debt.id, it.details.debt.direction, it.details.debt.reminder, it.nextDue?.dueDate) }
        } else emptyList()
        return ReminderPlanner.plan(now, tasks, debts, settings)
    }

    // ───────────── Posting ─────────────

    /** An alarm went off: check it's still wanted (the task may be done, the switch off), then post. */
    internal suspend fun onAlarm(context: Context, key: String, atMillis: Long) {
        val ctx = context.applicationContext
        val zone = ZoneId.systemDefault()
        val at = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(atMillis), zone)
        // Plan as of just before the alarm: the same reminder must still be there at the same time
        val planned = currentPlan(ctx, at.minusMinutes(1)).firstOrNull { it.key == key }
        val onTime = planned != null && Duration.between(planned.at, at).abs().toMinutes() <= 1
        if (onTime) post(ctx, planned!!)
        rescheduleAll(ctx)
        Widgets.update(ctx)
    }

    /**
     * Posts a reminder right now, for Settings › Notifications › "Send a test reminder".
     * Returns false when Android won't let Tailly show notifications at all.
     */
    fun postTest(context: Context): Boolean {
        val ctx = context.applicationContext
        if (!canPost(ctx)) return false
        ensureChannels(ctx)
        val notification = base(ctx, CHANNEL_REMINDERS)
            .setContentTitle(ctx.getString(R.string.notify_test_title))
            .setContentText(ctx.getString(R.string.notify_test_text))
            .setContentIntent(TaillyLaunch.pending(ctx, TaillyLaunch.Open.HOME, requestCode = 9003))
            .build()
        NotificationManagerCompat.from(ctx).notify(9003, notification)
        return true
    }

    /** True when Android lets Tailly ring at the exact minute. False = reminders can arrive late (Android 12+). */
    fun exactTimingAllowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    /** True when the phone's battery saver is told to leave Tailly alone, so alarms still fire when it is closed. */
    fun batteryUnrestricted(context: Context): Boolean =
        context.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    private fun canPost(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    }

    private suspend fun post(ctx: Context, p: ReminderPlanner.Planned) {
        if (!canPost(ctx)) return
        ensureChannels(ctx)
        val app = ctx.app
        val hidden = app.profileStore.amountsHidden.first()
        MoneyFormat.currency = app.profileStore.currency.first()
        val today = LocalDate.now()
        val builder: NotificationCompat.Builder = when (p.kind) {
            // Figma 301:20257 "Anything to log today?"
            Kind.NIGHT -> base(ctx, CHANNEL_NIGHT)
                .setContentTitle(ctx.getString(R.string.notify_night_title))
                .setContentText(ctx.getString(R.string.notify_night_text))
                .setContentIntent(TaillyLaunch.pending(ctx, TaillyLaunch.Open.ADD_ENTRY, requestCode = 9001))

            // "Balance check · 4 accounts, about 2 minutes. Compare Tailly with your bank apps."
            Kind.BALANCE_CHECK -> {
                val n = app.moneyRepository.activeAccounts.first().size
                val minutes = ((n + 1) / 2).coerceAtLeast(1)
                val text = if (minutes == 1) ctx.getString(R.string.notify_balance_text_one_minute, n)
                else ctx.resources.getQuantityString(R.plurals.notify_balance_text, n, n, minutes)
                base(ctx, CHANNEL_BALANCE)
                    .setContentTitle(ctx.getString(R.string.notify_balance_title))
                    .setContentText(text)
                    .setContentIntent(TaillyLaunch.pending(ctx, TaillyLaunch.Open.BALANCE_CHECK, requestCode = 9002))
            }

            Kind.TASK, Kind.MONEY_TASK -> {
                val task = app.taskRepository.get(p.refId) ?: return
                val money = task.amountPaisa != null
                if (money && task.dueDate == today) {
                    // "Internet bill is due today · PKR 3,200 from JazzCash. Tick it in Tailly to log it."
                    val amount = MoneyFormat.money(task.amountPaisa!!, hidden)
                    val account = task.accountId?.let { id -> app.moneyRepository.account(id)?.takeIf { !it.isArchived } }
                    val text = if (account != null) ctx.getString(R.string.notify_money_text, amount, AccountCards.shortName(account.name))
                    else ctx.getString(R.string.notify_money_text_no_account, amount)
                    base(ctx, CHANNEL_MONEY)
                        .setContentTitle(ctx.getString(R.string.notify_money_title, task.title))
                        .setContentText(text)
                        .setContentIntent(TaillyLaunch.pending(ctx, TaillyLaunch.Open.LOG_MONEY_TASK, task.id, requestCode = p.key.hashCode(), dueDay = today.toEpochDay()))
                        .setPublicVersion(base(ctx, CHANNEL_MONEY).setContentTitle(ctx.getString(R.string.notify_money_title, task.title)).build())
                } else {
                    val open = if (money) TaillyLaunch.Open.LOG_MONEY_TASK else TaillyLaunch.Open.EDIT_TASK
                    base(ctx, if (money) CHANNEL_MONEY else CHANNEL_REMINDERS)
                        .setContentTitle(task.title)
                        .setContentText(dueText(ctx, task, today))
                        .setContentIntent(TaillyLaunch.pending(ctx, open, task.id, requestCode = p.key.hashCode(), dueDay = task.dueDate?.toEpochDay() ?: -1L))
                }
            }

            // "Hamza's installment is 2 days late · PKR 1,000 was due on 7 Nov."
            Kind.DEBT -> {
                val debt = app.peopleRepository.debt(p.refId, today) ?: return
                val person = app.peopleRepository.activePerson(debt.details.debt.personId)?.name.orEmpty()
                val due = debt.nextDue?.dueDate ?: return
                val amount = MoneyFormat.money(debt.nextDue?.remainingPaisa ?: debt.outstandingPaisa, hidden)
                val lent = debt.details.debt.direction == DebtDirection.LENT
                val days = ChronoUnit.DAYS.between(today, due).toInt()
                val dueDay = due.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))
                val title = if (days < 0) {
                    val late = if (days == -1) ctx.getString(R.string.notify_one_day) else ctx.getString(R.string.notify_days, -days)
                    ctx.getString(if (lent) R.string.notify_debt_lent_late else R.string.notify_debt_borrowed_late, person, late)
                } else {
                    val whenText = when (days) {
                        0 -> ctx.getString(R.string.notify_when_today)
                        1 -> ctx.getString(R.string.notify_when_tomorrow)
                        else -> ctx.getString(R.string.notify_when_in_days, days)
                    }
                    ctx.getString(if (lent) R.string.notify_debt_lent_due else R.string.notify_debt_borrowed_due, person, whenText)
                }
                val text = ctx.getString(if (days < 0) R.string.notify_debt_was_due else R.string.notify_debt_is_due, amount, dueDay)
                base(ctx, CHANNEL_REMINDERS)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setContentIntent(TaillyLaunch.pending(ctx, TaillyLaunch.Open.PERSON, debt.details.debt.personId, requestCode = p.key.hashCode()))
                    .setPublicVersion(base(ctx, CHANNEL_REMINDERS).setContentTitle(title).build())
            }
        }
        @Suppress("MissingPermission")
        NotificationManagerCompat.from(ctx).notify(p.key.hashCode(), builder.build())
    }

    private fun base(ctx: Context, channel: String) =
        NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.notify_ic_small)
            .setShowWhen(true)
            .setColor(ContextCompat.getColor(ctx, R.color.bg_brand))
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)

    /** "Due today · 5:00 PM", "Due tomorrow", "Due Fri 13 Nov". */
    private fun dueText(ctx: Context, task: Task, today: LocalDate): String {
        val due = task.dueDate ?: return ""
        val time = task.dueTimeMinutes?.let {
            LocalTime.of(it / 60, it % 60).format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))
        }
        return when (due) {
            today -> if (time != null) ctx.getString(R.string.notify_due_today_at, time) else ctx.getString(R.string.notify_due_today)
            today.plusDays(1) -> if (time != null) ctx.getString(R.string.notify_due_tomorrow_at, time) else ctx.getString(R.string.notify_due_tomorrow)
            else -> ctx.getString(R.string.notify_due_on, due.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)))
        }
    }

    internal fun keyOf(intent: Intent) = intent.getStringExtra(EXTRA_KEY)
    internal fun atOf(intent: Intent) = intent.getLongExtra(EXTRA_AT, 0L)
    internal fun isRemind(intent: Intent) = intent.action == ACTION_REMIND
}

/** Posts a reminder when its alarm goes off. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!Reminders.isRemind(intent)) return
        val key = Reminders.keyOf(intent) ?: return
        val at = Reminders.atOf(intent)
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try { runCatching { Reminders.onAlarm(context, key, at) } } finally { pending.finish() }
        }
    }
}

private val RESCHEDULE_ACTIONS = setOf(
    Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
    // The user just allowed (or took away) exact timing in Android settings: set the alarms again so they use it
    AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
)

/** Alarms don't survive a reboot or an app update, and times move with the time zone: set them again. */
class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Only the system events listed in the manifest: never act on a spoofed or empty intent
        if (intent.action !in RESCHEDULE_ACTIONS) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                runCatching { Reminders.rescheduleAll(context) }
                runCatching { Widgets.update(context) }
                // Alarms are forgotten on a restart: set the daily backup alarm again too
                runCatching { BackupAlarm.schedule(context) }
            } finally { pending.finish() }
        }
    }
}
