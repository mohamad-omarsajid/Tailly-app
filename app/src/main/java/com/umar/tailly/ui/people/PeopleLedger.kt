package com.umar.tailly.ui.people

import com.umar.tailly.data.local.DebtDirection
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Person
import com.umar.tailly.data.people.DebtMath
import com.umar.tailly.data.people.DebtSummary
import com.umar.tailly.data.people.InstallmentState
import com.umar.tailly.data.people.InstallmentStatus
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Everything the People screens work out about one person, from their debts.
 *
 * Opening balance ("Before Tailly"): a debt with NO lending/borrowing entry. It changes what the person owes
 * but never touched an account (see [OpeningBalances]).
 */
class PersonLedger(val person: Person, val debts: List<DebtSummary>, val today: LocalDate) {

    val opening: DebtSummary? = debts.firstOrNull { isOpening(it) }
    val loans: List<DebtSummary> = debts.filter { !isOpening(it) }

    /** Positive = they owe me, negative = I owe them. */
    val net: Long = DebtMath.netWithPerson(debts)

    val open: List<DebtSummary> = debts.filter { !it.isSettled }

    /** The oldest overdue installment across all open debts, with its debt. */
    val overdue: Pair<DebtSummary, InstallmentStatus>? = open
        .flatMap { d -> d.installments.filter { it.state == InstallmentState.OVERDUE }.map { d to it } }
        .minByOrNull { it.second.dueDate ?: LocalDate.MAX }

    val overdueDays: Int get() = overdue?.second?.dueDate?.let { ChronoUnit.DAYS.between(it, today).toInt() } ?: 0

    /** The soonest unpaid installment with a due date, across open debts. */
    val nextDue: Pair<DebtSummary, InstallmentStatus>? = open
        .mapNotNull { d -> d.nextDue?.let { d to it } }
        .filter { it.second.dueDate != null }
        .minByOrNull { it.second.dueDate!! }

    /** "Lent" or "Borrowed" stat: what moved through accounts, opening balance excluded. */
    fun principalOf(direction: DebtDirection): Long = loans.filter { it.details.debt.direction == direction }.sumOf { it.principalPaisa }

    /** "Paid back" stat: repayments on debts of this direction. */
    fun repaidOf(direction: DebtDirection): Long = debts.filter { it.details.debt.direction == direction }.sumOf { it.repaidPaisa }

    /** Which way the screen leans: towards "they owe me" unless I owe them. */
    val direction: DebtDirection get() = when {
        net < 0 -> DebtDirection.BORROWED
        net > 0 -> DebtDirection.LENT
        loans.any { it.details.debt.direction == DebtDirection.BORROWED } && loans.none { it.details.debt.direction == DebtDirection.LENT } -> DebtDirection.BORROWED
        else -> DebtDirection.LENT
    }

    /** Sort key for Money › People: overdue first (most late first), then soonest due, then the rest. */
    val sortKey: Long get() = when {
        overdue != null -> -1_000_000L - overdueDays
        nextDue != null -> nextDue.second.dueDate!!.toEpochDay()
        open.isNotEmpty() -> Long.MAX_VALUE / 2
        else -> Long.MAX_VALUE
    }

    companion object {
        fun isOpening(debt: DebtSummary) =
            debt.details.entries.none { it.type == EntryType.LENT || it.type == EntryType.BORROWED }

        /** Repayment entries of a debt, oldest first: the order money is shared across installments. */
        fun repayments(debt: DebtSummary): List<Entry> = debt.details.entries
            .filter { it.type == EntryType.GOT_BACK || it.type == EntryType.PAID_BACK }
            .sortedWith(compareBy({ it.date }, { it.id }))

        /** For each fully paid installment number: the repayment that finished it. */
        fun completedBy(debt: DebtSummary): Map<Int, Entry> {
            val result = mutableMapOf<Int, Entry>()
            val payments = repayments(debt)
            var i = 0
            var leftInPayment = payments.firstOrNull()?.amountPaisa ?: 0L
            for (inst in debt.installments.sortedBy { it.number }) {
                var need = inst.amountPaisa
                while (need > 0 && i < payments.size) {
                    val take = minOf(need, leftInPayment)
                    need -= take
                    leftInPayment -= take
                    if (need == 0L) result[inst.number] = payments[i]
                    if (leftInPayment == 0L) { i++; leftInPayment = payments.getOrNull(i)?.amountPaisa ?: 0L }
                }
                if (i >= payments.size && need > 0) break
            }
            return result
        }

        /** For each repayment entry id: the first installment number it paid into. */
        fun firstInstallmentOf(debt: DebtSummary): Map<Long, Int> {
            val result = mutableMapOf<Long, Int>()
            val installments = debt.installments.sortedBy { it.number }
            var idx = 0
            var leftInInstallment = installments.firstOrNull()?.amountPaisa ?: 0L
            for (payment in repayments(debt)) {
                if (idx >= installments.size) break
                result[payment.id] = installments[idx].number
                var money = payment.amountPaisa
                while (money > 0 && idx < installments.size) {
                    val take = minOf(money, leftInInstallment)
                    money -= take
                    leftInInstallment -= take
                    if (leftInInstallment == 0L) { idx++; leftInInstallment = installments.getOrNull(idx)?.amountPaisa ?: 0L }
                }
            }
            return result
        }

        /** "Ali Raza" → "AR", "bilal" → "B". */
        fun initials(name: String): String = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            .take(2).joinToString("") { it.first().uppercase() }

        fun firstName(name: String): String = name.trim().substringBefore(' ')

        /** "2,000" / "2000.5" → paisa. null when it isn't a positive amount. */
        fun parsePaisa(text: String): Long? {
            val clean = text.replace(",", "").replace(" ", "").trim()
            if (clean.isEmpty()) return null
            val value = clean.toBigDecimalOrNull() ?: return null
            if (value.signum() <= 0) return null
            return value.movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).toLong()
        }
    }
}
