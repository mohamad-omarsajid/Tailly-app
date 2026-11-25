package com.umar.tailly.ui.tasks

import com.umar.tailly.ui.common.TaillySnackbar
import android.app.Activity
import android.content.Context
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.umar.tailly.R
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.ui.common.DateText
import com.umar.tailly.ui.entry.EntryUi
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** How the Tasks screens write dates, amounts and repeats (as in the Figma frames). */
internal object TaskFormat {

    private val weekdayCommaDayMonth = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)

    /** Settings row value: "Today, 10 Nov", "Tomorrow, 11 Nov", "Sat, 14 Nov". */
    fun rowDate(ctx: Context, date: LocalDate, today: LocalDate = LocalDate.now()): String = when (date) {
        today -> ctx.getString(R.string.tasks_edit_today_date, DateText.short(date))
        today.plusDays(1) -> ctx.getString(R.string.tasks_edit_tomorrow_date, DateText.short(date))
        else -> if (date.year == today.year) date.format(weekdayCommaDayMonth) else DateText.long(date)
    }

    /** "Monthly", "Weekly"... (Edit task, Quick add, Home and Tasks rows). */
    fun repeatLabel(f: Frequency): Int = when (f) {
        Frequency.WEEKLY -> R.string.picker_task_weekly
        Frequency.MONTHLY -> R.string.picker_task_monthly
        Frequency.DAILY -> R.string.picker_task_daily
        Frequency.YEARLY -> R.string.picker_task_yearly
    }

    /** 320000 → "3200" for editing. */
    fun plainAmount(paisa: Long): String = BigDecimal.valueOf(paisa, 2).stripTrailingZeros().toPlainString()

    /** "3,200.5" / "2 000" → paisa; null when it isn't a positive number. Also used by the People forms. */
    fun parsePaisa(text: String): Long? = runCatching {
        BigDecimal(text.replace(",", "").replace(" ", "").trim())
            .movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact()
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
        TaillySnackbar.show(host, message, onUndo = onUndo)
    }
}
