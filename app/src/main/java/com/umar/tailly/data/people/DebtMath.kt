package com.umar.tailly.data.people

import com.umar.tailly.data.local.DebtDirection
import com.umar.tailly.data.local.DebtWithDetails
import com.umar.tailly.data.local.isRepayment
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.Installment
import java.time.LocalDate

/** An installment before it's saved (no database id yet). */
data class PlannedInstallment(val number: Int, val dueDate: LocalDate?, val amountPaisa: Long)

enum class InstallmentState {
    PAID,
    PARTLY_PAID,  // some paid, not yet due
    OVERDUE,      // due date passed, not fully paid
    DUE_TODAY,
    UPCOMING,     // due later, nothing paid yet
    NO_DUE_DATE,  // no deadline agreed, nothing paid yet
}

data class InstallmentStatus(
    val number: Int,
    val dueDate: LocalDate?,
    val amountPaisa: Long,
    val paidPaisa: Long,
    val state: InstallmentState,
) {
    val remainingPaisa: Long get() = amountPaisa - paidPaisa
}

/** Everything a screen needs to show about one debt. */
data class DebtSummary(
    val details: DebtWithDetails,
    val repaidPaisa: Long,
    val installments: List<InstallmentStatus>,
) {
    val principalPaisa: Long get() = details.debt.principalPaisa
    val outstandingPaisa: Long get() = (principalPaisa - repaidPaisa).coerceAtLeast(0)
    val isSettled: Boolean get() = outstandingPaisa == 0L
    val isOverdue: Boolean get() = installments.any { it.state == InstallmentState.OVERDUE }
    /** The first installment that still needs money. null when fully repaid. */
    val nextDue: InstallmentStatus? get() = installments.firstOrNull { it.remainingPaisa > 0 }
}

/** The People numbers every screen shows: one rule, worked out in [DebtMath.totals]. */
data class PeopleTotals(
    val owedToMePaisa: Long,
    val iOwePaisa: Long,
    /** People with something still open, either way. */
    val peopleCount: Int,
    /** People with at least one overdue installment. */
    val overdueCount: Int,
)

/**
 * Debt calculations: splitting into installments, and working out what's paid and overdue.
 * No interest anywhere: the amount to repay is exactly the amount lent or borrowed.
 */
object DebtMath {

    const val MAX_INSTALLMENTS = 120 // 10 years of monthly payments

    /** Repaid in one go: a single installment (with or without a deadline). */
    fun planOneTime(principalPaisa: Long, dueDate: LocalDate?): List<PlannedInstallment> {
        require(principalPaisa > 0) { "Amount must be more than zero" }
        return listOf(PlannedInstallment(1, dueDate, principalPaisa))
    }

    /**
     * Splits a debt into equal installments.
     * Whole-rupee amounts are split in whole rupees: Rs 10,000 in 3 = 3,333 + 3,333 + 3,334.
     * The LAST installment absorbs whatever doesn't divide evenly, so the total is always exact.
     */
    fun planInstallments(
        principalPaisa: Long,
        count: Int,
        firstDueDate: LocalDate,
        frequency: Frequency,
    ): List<PlannedInstallment> {
        require(count in 1..MAX_INSTALLMENTS) { "Installments must be between 1 and $MAX_INSTALLMENTS" }
        val (regular, last) = split(principalPaisa, count)
        return (1..count).map { number ->
            // Always count from the FIRST date. Monthly from 31 Jan gives 28 Feb, then 31 Mar (not 28 Mar).
            val due = when (frequency) {
                Frequency.WEEKLY -> firstDueDate.plusWeeks((number - 1).toLong())
                Frequency.MONTHLY -> firstDueDate.plusMonths((number - 1).toLong())
                // Not offered for debts, but kept correct if ever used
                Frequency.DAILY -> firstDueDate.plusDays((number - 1).toLong())
                Frequency.YEARLY -> firstDueDate.plusYears((number - 1).toLong())
            }
            PlannedInstallment(number, due, if (number == count) last else regular)
        }
    }

    /**
     * A debt's amount was edited: keeps the same number of installments and their due dates,
     * and splits [principalPaisa] across them the same way planInstallments does (last one absorbs the rest).
     */
    fun resplit(installments: List<Installment>, principalPaisa: Long): List<Installment> {
        val sorted = installments.sortedBy { it.number }
        require(sorted.isNotEmpty()) { "A debt needs at least one installment" }
        val count = sorted.size
        val (regular, last) = split(principalPaisa, count)
        return sorted.mapIndexed { i, inst -> inst.copy(amountPaisa = if (i == count - 1) last else regular) }
    }

    /**
     * (regular installment, last installment) for [total] split [count] ways.
     * Whole rupees when the amount is whole rupees AND there's at least Rs 1 per installment, otherwise paisa.
     * Either way no installment is ever zero, and the last one absorbs the rest.
     */
    private fun split(total: Long, count: Int): Pair<Long, Long> {
        require(total >= count) { "Amount is too small to split into $count installments" }
        val regular = regularInstallment(total, count)
        return regular to total - regular * (count - 1)
    }

    /**
     * The size of every installment except the last, for [total] split [count] ways.
     * The Add entry sheet shows this while typing, so it is the same number that gets saved.
     */
    fun regularInstallment(total: Long, count: Int): Long {
        val unit = if (total % 100 == 0L && total / 100 >= count) 100L else 1L
        return (total / unit / count) * unit
    }

    /**
     * Shares the total repaid across installments, OLDEST FIRST, then labels each one.
     * Example: 3 x Rs 1,000 and Rs 1,500 repaid → #1 PAID, #2 half paid, #3 nothing yet.
     */
    fun statuses(installments: List<Installment>, repaidPaisa: Long, today: LocalDate): List<InstallmentStatus> {
        var moneyLeft = repaidPaisa
        return installments.sortedBy { it.number }.map { installment ->
            val paid = minOf(moneyLeft, installment.amountPaisa).coerceAtLeast(0)
            moneyLeft -= paid
            val remaining = installment.amountPaisa - paid
            val due = installment.dueDate

            val state = when {
                remaining == 0L -> InstallmentState.PAID
                due != null && due.isBefore(today) -> InstallmentState.OVERDUE
                due != null && due == today -> InstallmentState.DUE_TODAY
                paid > 0 -> InstallmentState.PARTLY_PAID
                due == null -> InstallmentState.NO_DUE_DATE
                else -> InstallmentState.UPCOMING
            }
            InstallmentStatus(installment.number, due, installment.amountPaisa, paid, state)
        }
    }

    /** Repayments only (not the original lending/borrowing entry). */
    fun repaidOf(details: DebtWithDetails): Long =
        details.entries.filter { it.type.isRepayment }.sumOf { it.amountPaisa }

    fun summarize(details: DebtWithDetails, today: LocalDate): DebtSummary {
        val repaid = repaidOf(details)
        return DebtSummary(details, repaid, statuses(details.installments, repaid, today))
    }

    /**
     * One number per person: positive = they owe me, negative = I owe them.
     * (If I lent Ahmed 5,000 and borrowed 2,000 from him, he owes me 3,000 overall.)
     */
    fun netWithPerson(summaries: List<DebtSummary>): Long = summaries.sumOf { summary ->
        when (summary.details.debt.direction) {
            DebtDirection.LENT -> summary.outstandingPaisa
            DebtDirection.BORROWED -> -summary.outstandingPaisa
        }
    }

    /**
     * "Owed to me" and "I owe" across everyone. Home and Money › People both call this, so they always agree.
     *
     * It is added up PER PERSON, after netting: if Ali owes me 1,000 and I owe Ali 300, Ali owes me 700
     * and I owe nobody. (Adding the two directions separately would say "owed 1,000, I owe 300",
     * which is not what would actually change hands.)
     */
    fun totals(debts: List<DebtSummary>): PeopleTotals {
        val open = debts.filter { !it.isSettled }
        val netPerPerson = open.groupBy { it.details.debt.personId }.mapValues { (_, theirs) -> netWithPerson(theirs) }
        return PeopleTotals(
            owedToMePaisa = netPerPerson.values.sumOf { it.coerceAtLeast(0) },
            iOwePaisa = netPerPerson.values.sumOf { (-it).coerceAtLeast(0) },
            peopleCount = netPerPerson.size,
            overdueCount = open.filter { it.isOverdue }.map { it.details.debt.personId }.distinct().size,
        )
    }
}
