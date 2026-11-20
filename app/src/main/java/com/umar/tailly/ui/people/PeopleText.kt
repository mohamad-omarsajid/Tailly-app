package com.umar.tailly.ui.people

import android.content.Context
import com.umar.tailly.R
import com.umar.tailly.data.people.InstallmentState
import com.umar.tailly.ui.common.MoneyFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** How the People screens write dates and amounts (as in Figma). */
internal object PeopleText {
    private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val dayMonthYear = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

    /** "15 Nov" (adds the year when it isn't this year). */
    fun date(day: LocalDate, today: LocalDate): String =
        day.format(if (day.year == today.year) dayMonth else dayMonthYear)

    /** "today" or "15 Nov". */
    fun dateOrToday(ctx: Context, day: LocalDate, today: LocalDate): String =
        if (day == today) ctx.getString(R.string.people_today) else date(day, today)

    /** "PKR 1,500" in the chosen currency, with a non-breaking space so it never wraps; "PKR ••••" when [hidden]. */
    fun money(ctx: Context, paisa: Long, hidden: Boolean = false): String = MoneyFormat.money(paisa, hidden)

    fun moneyIn(ctx: Context, paisa: Long, hidden: Boolean = false): String = MoneyFormat.moneyIn(paisa, hidden)
    fun moneyOut(ctx: Context, paisa: Long, hidden: Boolean = false): String = MoneyFormat.moneyOut(paisa, hidden)

    fun overdueDays(ctx: Context, days: Int): String =
        if (days == 1) ctx.getString(R.string.people_overdue_one_day) else ctx.getString(R.string.people_overdue_days, days)

    /** The grey line under a person in Money › People. Second value: show it in red. */
    fun personMeta(ctx: Context, ledger: PersonLedger): Pair<String, Boolean> {
        val dot = ctx.getString(R.string.dot_separator)
        ledger.overdue?.let { (debt, _) ->
            val parts = mutableListOf(overdueDays(ctx, ledger.overdueDays))
            if (debt.installments.size > 1) parts += ctx.getString(
                R.string.people_paid_of, debt.installments.count { it.state == InstallmentState.PAID }, debt.installments.size,
            )
            return parts.joinToString(dot) to true
        }
        ledger.nextDue?.let { (debt, inst) ->
            val due = date(inst.dueDate!!, ledger.today)
            return if (debt.installments.size > 1) {
                ctx.getString(R.string.people_next_due, due) + dot + ctx.getString(
                    R.string.people_paid_of, debt.installments.count { it.state == InstallmentState.PAID }, debt.installments.size,
                )
            } else {
                ctx.getString(R.string.people_due_one_time, due)
            } to false
        }
        return ctx.getString(if (ledger.open.isNotEmpty()) R.string.people_no_due_date else R.string.people_all_settled) to false
    }
}
