package com.umar.tailly.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import androidx.core.content.res.ResourcesCompat
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.Task
import com.umar.tailly.data.money.AccountBalance
import com.umar.tailly.notify.Reminders
import com.umar.tailly.notify.TaillyLaunch
import com.umar.tailly.ui.common.AccountCards
import com.umar.tailly.ui.common.MoneyFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Tailly's home screen widgets (Figma 13 · Widgets and notifications):
 * Balance (301:20051) and Today (301:20072), with "amounts hidden" (301:20152), "app lock on" (364:23438)
 * and "nothing due today" (364:23482).
 *
 * Call [refresh] whenever balances, tasks, accounts, "Hide amounts" or "App lock" change. The widgets also
 * refresh every 30 minutes (Android's minimum), at midnight, at boot and when a reminder fires.
 */
object Widgets {

    internal const val ACTION_REFRESH = "com.umar.tailly.widget.REFRESH"
    internal const val ACTION_TOGGLE_HIDDEN = "com.umar.tailly.widget.TOGGLE_HIDDEN"
    internal const val ACTION_TICK = "com.umar.tailly.widget.TICK"
    internal const val EXTRA_TASK = "taskId"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Fire-and-forget: redraws every Tailly widget on the home screen. Safe from the main thread. */
    fun refresh(context: Context) {
        val app = context.applicationContext
        scope.launch { runCatching { update(app) } }
    }

    /** Redraws every Tailly widget now. */
    suspend fun update(context: Context) {
        val ctx = context.applicationContext
        val manager = AppWidgetManager.getInstance(ctx)
        val balanceIds = manager.getAppWidgetIds(ComponentName(ctx, BalanceWidget::class.java))
        val todayIds = manager.getAppWidgetIds(ComponentName(ctx, TodayWidget::class.java))
        if (balanceIds.isEmpty() && todayIds.isEmpty()) return

        val data = load(ctx)
        balanceIds.forEach { manager.updateAppWidget(it, balanceViews(ctx, data)) }
        todayIds.forEach { id -> manager.updateAppWidget(id, todayViews(ctx, data, manager.getAppWidgetOptions(id))) }
        scheduleMidnight(ctx)
    }

    // ───────────── Data ─────────────

    private class Data(
        val locked: Boolean,
        val hidden: Boolean,
        val total: Long,
        val balances: List<AccountBalance>,
        val accounts: Map<Long, Account>,
        val listNames: Map<Long, String>,
        val overdue: List<Task>,
        val dueToday: List<Task>,
        val tomorrowCount: Int,
        val today: LocalDate,
    )

    private suspend fun load(ctx: Context): Data {
        val app = ctx.app
        val store = app.profileStore
        val hasProfile = store.profile.first() != null
        val today = LocalDate.now()
        val balances = if (hasProfile) app.moneyRepository.balances.first() else emptyList()
        val tasks = if (hasProfile) app.taskRepository.allTasks.first() else emptyList()
        val lists = if (hasProfile) app.taskRepository.lists.first() else emptyList()
        // Same rules as Home › Today (HomeMath.summarize)
        val open = tasks.filter { it.completedAt == null && it.parentId == null && it.dueDate != null }
        val locked = !hasProfile || store.appLockEnabled.first()
        // Widgets can draw before any screen opened: read the chosen code here, not only from TaillyApp's collector
        MoneyFormat.currency = store.currency.first()
        return Data(
            locked = locked,
            hidden = locked || store.amountsHidden.first(),
            total = balances.sumOf { it.balancePaisa },
            balances = balances,
            accounts = balances.associate { it.account.id to it.account },
            listNames = lists.associate { it.id to it.name },
            overdue = open.filter { it.dueDate!! < today }.sortedWith(compareBy({ it.dueDate }, { it.dueTimeMinutes ?: -1 })),
            dueToday = open.filter { it.dueDate == today }.sortedWith(compareBy({ it.dueTimeMinutes ?: -1 }, { it.sortOrder })),
            tomorrowCount = open.count { it.dueDate == today.plusDays(1) },
            today = today,
        )
    }

    // ───────────── Balance ─────────────

    private val ACCOUNT_CELLS = listOf(
        Triple(R.id.widgetAcc1, R.id.widgetAcc1Name, R.id.widgetAcc1Amount),
        Triple(R.id.widgetAcc2, R.id.widgetAcc2Name, R.id.widgetAcc2Amount),
        Triple(R.id.widgetAcc3, R.id.widgetAcc3Name, R.id.widgetAcc3Amount),
        Triple(R.id.widgetAcc4, R.id.widgetAcc4Name, R.id.widgetAcc4Amount),
    )

    private fun balanceViews(ctx: Context, d: Data): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_balance)
        v.setOnClickPendingIntent(R.id.widgetRoot, TaillyLaunch.pending(ctx, TaillyLaunch.Open.HOME, requestCode = 7001))

        // App lock on (364:23438): amounts hidden, "Locked · tap to unlock"; any tap opens Tailly's lock screen
        v.setTextViewText(R.id.widgetLabel, ctx.getString(if (d.locked) R.string.widget_locked_label else R.string.widget_total_balance))
        v.setImageViewResource(R.id.widgetEye, if (d.hidden) R.drawable.ic_eye_slash else R.drawable.ic_eye)
        v.setContentDescription(R.id.widgetEye, ctx.getString(if (d.hidden) R.string.widget_show_amounts else R.string.widget_hide_amounts))
        v.setOnClickPendingIntent(
            R.id.widgetEye,
            if (d.locked) TaillyLaunch.pending(ctx, TaillyLaunch.Open.HOME, requestCode = 7003)
            else broadcast(ctx, BalanceWidget::class.java, ACTION_TOGGLE_HIDDEN, 7002),
        )

        v.setImageViewBitmap(R.id.widgetAmount, amountBitmap(ctx, if (d.hidden) null else MoneyFormat.amount(d.total)))
        v.setContentDescription(
            R.id.widgetAmount,
            MoneyFormat.money(d.total, d.hidden),
        )

        val shown = d.balances.take(ACCOUNT_CELLS.size)
        ACCOUNT_CELLS.forEachIndexed { i, (cell, name, amount) ->
            val b = shown.getOrNull(i)
            v.setViewVisibility(cell, if (b == null) View.INVISIBLE else View.VISIBLE)
            if (b != null) {
                v.setTextViewText(name, AccountCards.shortName(b.account.name))
                v.setTextViewText(amount, if (d.hidden) ctx.getString(R.string.widget_hidden_small, MoneyFormat.currency) else MoneyFormat.amount(b.balancePaisa))
            }
        }
        v.setViewVisibility(R.id.widgetAccRow1, if (shown.isEmpty()) View.GONE else View.VISIBLE)
        v.setViewVisibility(R.id.widgetAccRow2, if (shown.size <= 2) View.GONE else View.VISIBLE)
        return v
    }

    /**
     * display/balance as a picture: "PKR" Anton 32 text/secondary + the number Anton 72 text/primary,
     * sharing a baseline, 72dp tall. [amount] null = hidden: six 24dp dots (Figma 301:20152).
     * Widgets can't load the app's fonts (the home screen inflates them in a restricted context).
     */
    private fun amountBitmap(ctx: Context, amount: String?): Bitmap {
        val dp = ctx.resources.displayMetrics.density
        val anton = ResourcesCompat.getFont(ctx, R.font.anton_regular)
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = anton; textSize = 32 * dp; color = ContextCompat.getColor(ctx, R.color.text_secondary)
        }
        val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = anton; textSize = 72 * dp; color = ContextCompat.getColor(ctx, R.color.text_primary)
        }
        val height = (72 * dp).toInt()
        // Line height 1 (as Figma/CSS): the glyph box is centred in the 72dp line, half-leading each side
        val fm = big.fontMetrics
        val baseline = (height - (fm.descent - fm.ascent)) / 2f - fm.ascent
        val currency = MoneyFormat.currency
        val gap = 8 * dp
        val currencyWidth = small.measureText(currency)

        val dot = 24 * dp
        val dotGap = 1.5f * dp
        val bodyWidth = if (amount == null) 6 * dot + 5 * dotGap else big.measureText(amount)
        val width = (currencyWidth + gap + bodyWidth + 2 * dp).toInt().coerceAtLeast(1)

        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawText(currency, 0f, baseline, small)
        val x = currencyWidth + gap
        if (amount != null) {
            canvas.drawText(amount, x, baseline, big)
        } else {
            // Dots sit around the middle of the digits' height
            val digit = Rect().also { big.getTextBounds("0", 0, 1, it) }
            val cy = baseline - digit.height() * 0.55f
            for (i in 0 until 6) canvas.drawCircle(x + dot / 2 + i * (dot + dotGap), cy, dot / 2, big)
        }
        return bmp
    }

    // ───────────── Today ─────────────

    private fun todayViews(ctx: Context, d: Data, options: Bundle?): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_today)
        v.setOnClickPendingIntent(R.id.widgetRoot, TaillyLaunch.pending(ctx, TaillyLaunch.Open.TASKS, requestCode = 7101))
        v.setOnClickPendingIntent(R.id.widgetAdd, TaillyLaunch.pending(ctx, TaillyLaunch.Open.QUICK_ADD_TASK, requestCode = 7102))
        v.setOnClickPendingIntent(R.id.widgetFooter, TaillyLaunch.pending(ctx, TaillyLaunch.Open.TASKS, requestCode = 7103))
        v.removeAllViews(R.id.widgetRows)

        val total = d.overdue.size + d.dueToday.size
        v.setTextViewText(R.id.widgetCount, total.toString())
        v.setTextViewText(
            R.id.widgetTomorrow,
            if (d.tomorrowCount > 0) ctx.resources.getQuantityString(R.plurals.widget_tomorrow, d.tomorrowCount, d.tomorrowCount)
            else ctx.getString(R.string.widget_nothing_tomorrow),
        )
        v.setViewVisibility(R.id.widgetRows, if (total == 0) View.GONE else View.VISIBLE)
        v.setViewVisibility(R.id.widgetEmpty, if (total == 0) View.VISIBLE else View.GONE)
        if (total == 0) return v

        // How many rows fit: card padding 32, header 36, gaps 12, footer 32, a label ~17 per group
        val heightDp = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)?.takeIf { it > 0 } ?: 398
        val groups = (if (d.overdue.isNotEmpty()) 1 else 0) + (if (d.dueToday.isNotEmpty()) 1 else 0)
        var room = ((heightDp - 32 - 36 - 12 - 32 - groups * 17 - (if (groups == 2) 12 else 0)) / 60).coerceAtLeast(1)

        if (d.overdue.isNotEmpty() && room > 0) {
            v.addView(R.id.widgetRows, label(ctx, ctx.getString(R.string.widget_overdue, d.overdue.size), R.color.status_error_text))
            d.overdue.take(room).forEach { v.addView(R.id.widgetRows, row(ctx, d, it, overdue = true)) }
            room -= d.overdue.size.coerceAtMost(room)
        }
        if (d.dueToday.isNotEmpty() && room > 0) {
            if (d.overdue.isNotEmpty()) v.addView(R.id.widgetRows, RemoteViews(ctx.packageName, R.layout.widget_today_gap))
            v.addView(R.id.widgetRows, label(ctx, ctx.getString(R.string.widget_due_today, d.dueToday.size), R.color.text_secondary))
            d.dueToday.take(room).forEach { v.addView(R.id.widgetRows, row(ctx, d, it, overdue = false)) }
        }
        return v
    }

    private fun label(ctx: Context, text: String, color: Int) =
        RemoteViews(ctx.packageName, R.layout.widget_today_label).apply {
            setTextViewText(R.id.widgetLabel, text)
            setTextColor(R.id.widgetLabel, ContextCompat.getColor(ctx, color))
        }

    private fun row(ctx: Context, d: Data, task: Task, overdue: Boolean): RemoteViews {
        val r = RemoteViews(ctx.packageName, R.layout.widget_today_row)
        r.setTextViewText(R.id.widgetRowTitle, task.title)

        val account = task.accountId?.let { d.accounts[it] }
        val where = account?.let { AccountCards.shortName(it.name) } ?: d.listNames[task.listId].orEmpty()
        val second = when {
            overdue -> {
                val late = ChronoUnit.DAYS.between(task.dueDate, d.today).toInt()
                if (late == 1) ctx.getString(R.string.widget_one_day_late) else ctx.getString(R.string.widget_days_late, late)
            }
            task.dueTimeMinutes != null -> LocalTime.of(task.dueTimeMinutes / 60, task.dueTimeMinutes % 60)
                .format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))
            task.repeat == Frequency.MONTHLY -> ctx.getString(R.string.widget_monthly)
            task.repeat == Frequency.WEEKLY -> ctx.getString(R.string.widget_weekly)
            task.repeat == Frequency.DAILY -> ctx.getString(R.string.repeat_daily)
            task.repeat == Frequency.YEARLY -> ctx.getString(R.string.repeat_yearly)
            else -> null
        }
        val meta = listOfNotNull(where.ifBlank { null }, second).joinToString(" · ")
        r.setTextViewText(R.id.widgetRowMeta, meta)
        r.setViewVisibility(R.id.widgetRowMeta, if (meta.isBlank()) View.GONE else View.VISIBLE)
        r.setTextColor(R.id.widgetRowMeta, ContextCompat.getColor(ctx, if (overdue) R.color.status_error_text else R.color.text_secondary))

        val amount = task.amountPaisa
        r.setViewVisibility(R.id.widgetRowAmount, if (amount == null) View.GONE else View.VISIBLE)
        if (amount != null) {
            r.setTextViewText(
                R.id.widgetRowAmount,
                if (d.hidden) ctx.getString(if (task.moneyIn) R.string.widget_hidden_in else R.string.widget_hidden_out, MoneyFormat.currency)
                else if (task.moneyIn) MoneyFormat.moneyIn(amount) else MoneyFormat.moneyOut(amount),
            )
        }

        // Row opens the task; the box ticks it. A money task asks how it was paid first (Log money task).
        r.setOnClickPendingIntent(R.id.widgetRow, TaillyLaunch.pending(ctx, TaillyLaunch.Open.EDIT_TASK, task.id, requestCode = (100_000 + task.id).toInt()))
        val tick = if (d.locked) {
            // Locked: the app must be unlocked before anything changes
            TaillyLaunch.pending(ctx, TaillyLaunch.Open.EDIT_TASK, task.id, requestCode = (100_000 + task.id).toInt())
        } else if (amount != null) {
            TaillyLaunch.pending(ctx, TaillyLaunch.Open.LOG_MONEY_TASK, task.id, requestCode = (200_000 + task.id).toInt(), dueDay = task.dueDate?.toEpochDay() ?: -1L)
        } else {
            PendingIntent.getBroadcast(
                ctx, (300_000 + task.id).toInt(),
                Intent(ctx, TodayWidget::class.java).setAction(ACTION_TICK)
                    .setData(Uri.parse("tailly://widget/tick/${task.id}"))
                    .putExtra(EXTRA_TASK, task.id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        r.setOnClickPendingIntent(R.id.widgetRowCheck, tick)
        return r
    }

    private fun broadcast(ctx: Context, cls: Class<out AppWidgetProvider>, action: String, requestCode: Int) =
        PendingIntent.getBroadcast(
            ctx, requestCode, Intent(ctx, cls).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** Today/overdue change at midnight: redraw then (inexact is fine). */
    private fun scheduleMidnight(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val at = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() + 60_000
        am.setAndAllowWhileIdle(AlarmManager.RTC, at, broadcast(ctx, TodayWidget::class.java, ACTION_REFRESH, 7999))
    }

    // ───────────── Actions from the widgets ─────────────

    internal suspend fun handle(context: Context, intent: Intent) {
        val ctx = context.applicationContext
        val app = ctx.app
        when (intent.action) {
            ACTION_TOGGLE_HIDDEN -> {
                val store = app.profileStore
                store.setAmountsHidden(!store.amountsHidden.first())
            }
            ACTION_TICK -> {
                if (app.profileStore.appLockEnabled.first()) return
                val id = intent.getLongExtra(EXTRA_TASK, -1L)
                val task = app.taskRepository.get(id)
                if (task != null && task.completedAt == null && task.amountPaisa == null) {
                    app.taskRepository.tick(task)
                    Reminders.rescheduleAll(ctx)
                }
            }
        }
        update(ctx)
    }

}

/** Base for both providers: draws on every update and handles the widget's own buttons. */
abstract class TaillyWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        runAsync { Widgets.update(context) }
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        runAsync { Widgets.update(context) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Widgets.ACTION_REFRESH -> runAsync { Widgets.update(context) }
            Widgets.ACTION_TOGGLE_HIDDEN, Widgets.ACTION_TICK -> runAsync { Widgets.handle(context, intent) }
            else -> super.onReceive(context, intent)
        }
    }

    private fun runAsync(block: suspend () -> Unit) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try { runCatching { block() } } finally { pending.finish() }
        }
    }
}

/** Balance widget (Figma 301:20051). */
class BalanceWidget : TaillyWidgetProvider()

/** Today widget (Figma 301:20072). */
class TodayWidget : TaillyWidgetProvider()

/**
 * Quick add widget: Expense · Income · Task · Voice, each one tap into Tailly (after the lock, if it is on).
 * Shows no money or tasks, so it never needs refreshing: drawn once whenever Android asks.
 */
class QuickWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val v = RemoteViews(context.packageName, R.layout.widget_quick).apply {
            setOnClickPendingIntent(R.id.quickExpense, TaillyLaunch.pending(context, TaillyLaunch.Open.ADD_ENTRY, requestCode = 7201))
            setOnClickPendingIntent(R.id.quickIncome, TaillyLaunch.pending(context, TaillyLaunch.Open.ADD_INCOME, requestCode = 7202))
            setOnClickPendingIntent(R.id.quickTask, TaillyLaunch.pending(context, TaillyLaunch.Open.QUICK_ADD_TASK, requestCode = 7203))
            setOnClickPendingIntent(R.id.quickVoice, TaillyLaunch.pending(context, TaillyLaunch.Open.VOICE, requestCode = 7204))
        }
        appWidgetIds.forEach { appWidgetManager.updateAppWidget(it, v) }
    }
}
