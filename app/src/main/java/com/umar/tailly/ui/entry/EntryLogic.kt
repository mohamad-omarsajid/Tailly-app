package com.umar.tailly.ui.entry

import com.umar.tailly.data.local.DebtDirection
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.people.DebtSummary
import com.umar.tailly.data.people.InstallmentState
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** The four side keys of the AmountKeypad change per entry type (Figma "7 · Add entry"). */
enum class FieldKey { ACCOUNT, FROM, TO, DATE, PERSON, PAYER, NOTE, DUE, FIRST_DUE, PLAN, APPLIES_TO }

/** "3 × monthly" in Figma's Plan key. */
data class PlanSpec(val count: Int, val frequency: Frequency)

/** The one line under the big amount (AmountDisplay helper). The sheet turns it into text. */
sealed class Helper {
    /** Nothing typed: "Type an amount to save". */
    data object NoAmount : Helper()
    /** Edit mode: "Editing Lunch with friends · from Cash". */
    data class Editing(val title: String, val account: String) : Helper()
    /** Money going out would take the account below zero (warning colour). */
    data class BelowZero(val account: String, val balanceAfter: Long) : Helper()
    /** "From Meezan Bank · matches the bank at PKR 98,300" (missing spend from a balance check). */
    data class MatchesBank(val account: String, val balanceAfter: Long) : Helper()
    /** "From Cash · PKR 3,650 left after this". */
    data class LeftAfter(val account: String, val balanceAfter: Long) : Helper()
    /** "Into Meezan Bank · PKR 125,084 after this". */
    data class IncomeAfter(val account: String, val balanceAfter: Long) : Helper()
    /** "JazzCash has PKR 12,250". */
    data class TransferHas(val account: String, val balance: Long) : Helper()
    /** "3 monthly installments of PKR 1,000 · first on 15 Dec". */
    data class Installments(val count: Int, val frequency: Frequency, val eachPaisa: Long, val firstDue: LocalDate) : Helper()
    /**
     * People types: "From Cash · Ali will owe you PKR 6,500", "Into JazzCash · you'll owe Sara PKR 5,000",
     * "From JazzCash · clears what you owe Sara". [netAfter] > 0 = they owe me.
     */
    data class PersonNet(val moneyIn: Boolean, val account: String, val firstName: String, val netAfter: Long, val repayment: Boolean, val iWasOwed: Boolean) : Helper()
    /** A repayment bigger than what's left on the debt. */
    data class TooMuch(val outstandingPaisa: Long) : Helper()
    /** A repayment more than everything they owe across all their loans. */
    data class TooMuchTotal(val outstandingPaisa: Long) : Helper()
    /** Lent / borrowed amount can't change in edit mode (the debt's plan depends on it). */
    data object AmountLocked : Helper()
}

/** Plain rules for the Add entry sheet, kept apart so unit tests can check them. */
object EntryLogic {

    val PEOPLE_TYPES = listOf(EntryType.LENT, EntryType.BORROWED, EntryType.GOT_BACK, EntryType.PAID_BACK)

    fun isPeople(type: EntryType) = type in PEOPLE_TYPES

    fun fields(type: EntryType, installments: Boolean): List<FieldKey> = when (type) {
        EntryType.EXPENSE -> listOf(FieldKey.ACCOUNT, FieldKey.DATE, FieldKey.PERSON, FieldKey.NOTE)
        EntryType.INCOME -> listOf(FieldKey.ACCOUNT, FieldKey.DATE, FieldKey.PAYER, FieldKey.NOTE)
        EntryType.TRANSFER -> listOf(FieldKey.FROM, FieldKey.TO, FieldKey.DATE, FieldKey.NOTE)
        EntryType.LENT, EntryType.BORROWED ->
            if (installments) listOf(FieldKey.ACCOUNT, FieldKey.DATE, FieldKey.FIRST_DUE, FieldKey.PLAN)
            else listOf(FieldKey.ACCOUNT, FieldKey.DATE, FieldKey.DUE, FieldKey.NOTE)
        else -> listOf(FieldKey.ACCOUNT, FieldKey.DATE, FieldKey.APPLIES_TO, FieldKey.NOTE)
    }

    /** Does this type take money OUT of the account it uses? */
    fun moneyOut(type: EntryType) = type.balanceSign < 0 || type == EntryType.TRANSFER

    /** The account's balance after saving [amount] as [type]. */
    fun balanceAfter(type: EntryType, balance: Long, amount: Long): Long =
        if (moneyOut(type)) balance - amount else balance + amount

    /** Net with a person after this entry. Positive = they owe me. */
    fun netAfter(type: EntryType, net: Long, amount: Long): Long = when (type) {
        EntryType.LENT, EntryType.PAID_BACK -> net + amount
        EntryType.BORROWED, EntryType.GOT_BACK -> net - amount
        else -> net
    }

    /** Which debt direction a repayment type settles. */
    fun directionFor(type: EntryType): DebtDirection =
        if (type == EntryType.LENT || type == EntryType.GOT_BACK) DebtDirection.LENT else DebtDirection.BORROWED

    /**
     * Open debts a repayment can go to, oldest first ("Goes to the oldest unpaid installment first").
     */
    fun openDebts(type: EntryType, personDebts: List<DebtSummary>): List<DebtSummary> =
        personDebts.filter { it.details.debt.direction == directionFor(type) && !it.isSettled }
            .sortedWith(compareBy({ it.details.debt.startDate }, { it.details.debt.id }))

    /** The default target of a repayment. */
    fun repaymentTarget(type: EntryType, personDebts: List<DebtSummary>): DebtSummary? = openDebts(type, personDebts).firstOrNull()

    /** "Installment 2" (number of the next unpaid one) or null for a one-time debt. */
    fun appliesToInstallment(debt: DebtSummary): Int? =
        if (debt.installments.size > 1) debt.nextDue?.number else null

    /**
     * Picks the helper line. [balance] is the chosen account's balance (null if unknown).
     */
    fun helper(
        type: EntryType,
        amount: Long?,
        account: String,
        balance: Long?,
        fromBalanceCheck: Boolean,
        editingTitle: String?,
    ): Helper? {
        if (amount == null) return Helper.NoAmount
        if (editingTitle != null) return Helper.Editing(editingTitle, account)
        if (balance == null) return null
        val after = balanceAfter(type, balance, amount)
        if (moneyOut(type) && after < 0) return Helper.BelowZero(account, after)
        return when (type) {
            EntryType.EXPENSE -> if (fromBalanceCheck) Helper.MatchesBank(account, after) else Helper.LeftAfter(account, after)
            EntryType.INCOME -> Helper.IncomeAfter(account, after)
            EntryType.TRANSFER -> Helper.TransferHas(account, balance)
            else -> null
        }
    }

    /** Helper for people types (account + who will owe what). */
    fun personHelper(type: EntryType, account: String, balance: Long?, amount: Long?, firstName: String, net: Long): Helper {
        if (amount == null) return Helper.NoAmount
        if (balance != null && moneyOut(type)) {
            val after = balanceAfter(type, balance, amount)
            if (after < 0) return Helper.BelowZero(account, after)
        }
        val repayment = type == EntryType.GOT_BACK || type == EntryType.PAID_BACK
        return Helper.PersonNet(
            moneyIn = !moneyOut(type), account = account, firstName = firstName,
            netAfter = netAfter(type, net, amount), repayment = repayment, iWasOwed = net > 0,
        )
    }

    // ── Plan ──

    val PLAN_OPTIONS = listOf(2, 3, 4, 6)

    /** Each installment as DebtMath splits it (whole rupees when it can). */
    fun eachInstallment(totalPaisa: Long, count: Int): Long {
        val wholeRupees = totalPaisa % 100 == 0L && totalPaisa / 100 >= count
        val unit = if (wholeRupees) 100L else 1L
        return (totalPaisa / unit / count) * unit
    }

    // ── Person row ("Next due 15 Nov · 2 of 5 paid") ──

    sealed class PersonMeta {
        data class Overdue(val days: Int, val paid: Int, val total: Int) : PersonMeta()
        data class NextDue(val date: LocalDate, val paid: Int, val total: Int) : PersonMeta()
        data class OneTimeDue(val date: LocalDate) : PersonMeta()
        data object OneTimeNoDate : PersonMeta()
        data object NothingOpen : PersonMeta()
    }

    /** What the PersonRow's grey line says about [debt] (the debt in focus), as of [today]. */
    fun personMeta(debt: DebtSummary?, today: LocalDate): PersonMeta {
        if (debt == null || debt.isSettled) return PersonMeta.NothingOpen
        val total = debt.installments.size
        val paid = debt.installments.count { it.state == InstallmentState.PAID }
        val firstOverdue = debt.installments.firstOrNull { it.state == InstallmentState.OVERDUE }
        if (firstOverdue?.dueDate != null) {
            return PersonMeta.Overdue(ChronoUnit.DAYS.between(firstOverdue.dueDate, today).toInt(), paid, total)
        }
        val next = debt.nextDue ?: return PersonMeta.NothingOpen
        return when {
            total > 1 && next.dueDate != null -> PersonMeta.NextDue(next.dueDate, paid, total)
            total > 1 -> PersonMeta.NothingOpen
            next.dueDate != null -> PersonMeta.OneTimeDue(next.dueDate)
            else -> PersonMeta.OneTimeNoDate
        }
    }

    /** The debt a person row talks about: the repayment target, else the first open one with a due date. */
    fun debtInFocus(personDebts: List<DebtSummary>): DebtSummary? =
        personDebts.filter { !it.isSettled }.sortedWith(compareBy({ it.nextDue?.dueDate ?: LocalDate.MAX }, { it.details.debt.id })).firstOrNull()

    /** First word of a name ("Ali Raza" → "Ali"). */
    fun firstName(name: String) = name.trim().substringBefore(' ')

    /** "Ali Raza" → "AR", "Sara" → "SA". */
    fun initials(name: String): String {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return when {
            parts.isEmpty() -> "?"
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> (parts[0].take(1) + parts[1].take(1)).uppercase()
        }
    }
}
