package com.umar.tailly.ui.pickers

import com.umar.tailly.data.local.EntryType
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.local.CategoryKind
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.people.DebtMath
import com.umar.tailly.data.people.PlannedInstallment
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.entry.CategoryPickerSheet
import com.umar.tailly.ui.entry.EntryLogic
import com.umar.tailly.ui.entry.PersonPickerSheet
import com.umar.tailly.ui.entry.RadioPickerSheet
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Pickers used by money screens (Figma "12 · Pickers and prompts"): Account, Category (More), Person (search),
 * Installment plan. The API below is FIXED (other screens call it). The sheets live in ui/entry/PickerSheets.kt.
 */
object MoneyPickers {

    /** Figma "Picker · Account" (269:13623): radio cards "Cash · PKR 4,100". */
    fun account(host: Fragment, selectedId: Long?, title: String? = null, onPick: (Long) -> Unit) {
        host.viewLifecycleOwner.lifecycleScope.launch {
            val balances = host.requireContext().app.moneyRepository.balances.first()
            RadioPickerSheet().apply {
                sheetTitle = title ?: host.getString(R.string.picker_account)
                labels = balances.map { host.getString(R.string.picker_account_option, it.account.name, MoneyFormat.money(it.balancePaisa)) }
                selected = balances.indexOfFirst { it.account.id == selectedId }
                this.onPick = { i -> onPick(balances[i].account.id) }
            }.showOn(host, "pickAccount")
        }
    }

    /** Figma "Picker · Category (More)" (269:14194). */
    fun category(host: Fragment, kind: CategoryKind, selectedId: Long?, onPick: (Long) -> Unit) {
        CategoryPickerSheet().apply {
            this.kind = kind
            this.onPick = onPick
        }.showOn(host, "pickCategory")
    }

    /**
     * "What do you want to add?" (Home › Quick add › More): every expense and income category behind an
     * Expense | Income switch, plus Transfer and People. [onPick] gets the type, and the category for an
     * expense or income (null for Transfer and People).
     */
    fun anything(host: Fragment, onPick: (EntryType, Long?) -> Unit) {
        CategoryPickerSheet().apply { onPickAny = onPick }.showOn(host, "pickAnything")
    }

    /** Figma "Picker · Person (search)" (269:14351). null = None (only when [allowNone]). */
    fun person(host: Fragment, selectedId: Long?, allowNone: Boolean, onPick: (Long?) -> Unit) {
        PersonPickerSheet().apply {
            this.selectedId = selectedId
            this.allowNone = allowNone
            this.onPick = onPick
        }.showOn(host, "pickPerson")
    }

    /**
     * Figma "Picker · Installment plan" (381:23895): 2 / 3 / 4 / 6 monthly installments, or weekly instead.
     * Returns the planned installments (sum = total). The first due date is kept from [current]
     * (a month from today when there is none). While no amount is typed the amounts are 0.
     */
    fun installmentPlan(host: Fragment, totalPaisa: Long, current: List<PlannedInstallment>, onPick: (List<PlannedInstallment>) -> Unit) {
        val firstDue = current.firstOrNull()?.dueDate ?: LocalDate.now().plusMonths(1)
        val weekly = frequencyOf(current) == Frequency.WEEKLY
        val counts = EntryLogic.PLAN_OPTIONS
        val labels = counts.map {
            host.getString(if (weekly) R.string.picker_weekly_installments else R.string.picker_monthly_installments, it)
        } +host.getString(if (weekly) R.string.picker_monthly_instead else R.string.picker_weekly_instead)
        RadioPickerSheet().apply {
            sheetTitle = host.getString(R.string.picker_installment_plan)
            this.labels = labels
            selected = counts.indexOf(current.size)
            this.onPick = { i ->
                val count = counts.getOrNull(i) ?: current.size.coerceAtLeast(2)
                val frequency = when {
                    i == counts.size -> if (weekly) Frequency.MONTHLY else Frequency.WEEKLY
                    weekly -> Frequency.WEEKLY
                    else -> Frequency.MONTHLY
                }
                onPick(plan(totalPaisa, count, firstDue, frequency))
            }
        }.showOn(host, "pickPlan")
    }

    /** DebtMath's split when the amount allows it; otherwise the right count and dates with 0 amounts. */
    fun plan(totalPaisa: Long, count: Int, firstDue: LocalDate, frequency: Frequency): List<PlannedInstallment> =
        if (totalPaisa >= count && count > 0) DebtMath.planInstallments(totalPaisa, count, firstDue, frequency)
        else (1..count).map { n ->
            val due = if (frequency == Frequency.WEEKLY) firstDue.plusWeeks(n - 1L) else firstDue.plusMonths(n - 1L)
            PlannedInstallment(n, due, 0)
        }

    /** Weekly when the first two dates are a week apart. */
    fun frequencyOf(plan: List<PlannedInstallment>): Frequency {
        val a = plan.getOrNull(0)?.dueDate
        val b = plan.getOrNull(1)?.dueDate
        return if (a != null && b != null && ChronoUnit.DAYS.between(a, b) == 7L) Frequency.WEEKLY else Frequency.MONTHLY
    }
}
