package com.umar.tailly.ui.tasks

import android.app.Activity
import android.content.Context
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.umar.tailly.R
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.entry.EntryUi
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** How the Tasks screens write dates, amounts and repeats (as in the Figma frames). */
internal object TaskFormat {

    private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val dayMonthYear = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    private val weekdayDayMonth = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)
    private val time = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

    /** Chip label: "1 Dec" (year added when it isn't this year). */
    fun chipDate(date: LocalDate, today: LocalDate = LocalDate.now()): String =
        date.format(if (date.year == today.year) dayMonth else dayMonthYear)

    /** "1 Dec", used in snackbars ("next due 1 Dec"). */
    fun shortDate(date: LocalDate): String = chipDate(date)

    /** Settings row value: "Today, 10 Nov", "Tomorrow, 11 Nov", "Sat, 14 Nov". */
    fun rowDate(ctx: Context, date: LocalDate, today: LocalDate = LocalDate.now()): String = when (date) {
        today -> ctx.getString(R.string.tasks_edit_today_date, date.format(dayMonth))
        today.plusDays(1) -> ctx.getString(R.string.tasks_edit_tomorrow_date, date.format(dayMonth))
        else -> if (date.year == today.year) date.format(weekdayDayMonth) else date.format(dayMonthYear)
    }

    fun time(minutes: Int): String = LocalTime.of(minutes / 60, minutes % 60).format(time)

    fun repeatLabel(f: Frequency): Int = when (f) {
        Frequency.WEEKLY -> R.string.picker_task_weekly
        Frequency.MONTHLY -> R.string.picker_task_monthly
        Frequency.DAILY -> R.string.picker_task_daily
        Frequency.YEARLY -> R.string.picker_task_yearly
    }

    /** "PKR 3,200" in the chosen currency, with a non-breaking space, never wraps. Editing screens: never hidden. */
    @Suppress("UNUSED_PARAMETER")
    fun pkr(ctx: Context, paisa: Long): String = MoneyFormat.money(paisa)

    /** 320000 → "3200" for editing. */
    fun plainAmount(paisa: Long): String = BigDecimal.valueOf(paisa, 2).stripTrailingZeros().toPlainString()

    /** "3,200.5" → 320050 paisa; null when it isn't a positive number. */
    fun parsePaisa(text: String): Long? = runCatching {
        BigDecimal(text.replace(",", "").trim()).movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact()
    }.getOrNull()?.takeIf { it > 0 }
}

/**
 * Snackbars shown as a sheet or screen closes: the same white pill as the Money screens (EntryUi.snackbar),
 * above the SmartAddBox / tab bar when they show. Undo runs in the activity's scope so it still works after
 * the fragment is gone.
 */
internal object TaskSnack {
    fun show(activity: Activity, message: String, undo: (suspend () -> Unit)? = null) {
        val host = activity as? FragmentActivity ?: return
        val onUndo: (() -> Unit)? = if (undo == null) null else fun() { host.lifecycleScope.launch { undo() } }
        EntryUi.snackbar(host, message, onUndo = onUndo)
    }
}
