package com.umar.tailly.ui.people

import android.content.Context
import com.umar.tailly.R
import com.umar.tailly.data.people.InstallmentState
import com.umar.tailly.ui.common.DateText
import java.time.LocalDate

/** The People screens' own phrases (dates and amounts come from DateText and MoneyFormat). */
internal object PeopleText {

    /** "today" or "15 Nov" (adds the year when it isn't this year). */
    fun dateOrToday(ctx: Context, day: LocalDate, today: LocalDate): String =
        if (day == today) ctx.getString(R.string.people_today) else DateText.shortOrLong(day, today)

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
            val due = DateText.shortOrLong(inst.dueDate!!, ledger.today)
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

/**
 * "Add a person": first ask HOW. Most people you owe or lend to are already in your phone, so
 * "Pick from contacts" comes first; "Type the details" is for everyone else.
 * (The contacts button used to sit inside the form, where it was easy to miss.)
 */
object AddPerson {
    fun start(host: androidx.fragment.app.Fragment) {
        val options = listOf(host.getString(com.umar.tailly.R.string.people_pick_contact), host.getString(com.umar.tailly.R.string.people_type_details))
        com.umar.tailly.ui.pickers.TaskPickers.radio(host, host.getString(com.umar.tailly.R.string.people_add_title), options, -1) { choice ->
            com.umar.tailly.ui.common.Routes.newPerson(host, fromContacts = choice == 0)
        }
    }
}
