package com.umar.tailly.data

import com.umar.tailly.data.local.Debt
import com.umar.tailly.data.local.DebtDirection
import com.umar.tailly.data.local.DebtWithDetails
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.Installment
import com.umar.tailly.data.people.DebtMath
import com.umar.tailly.data.people.InstallmentState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DebtMathTest {

    private val today = LocalDate.of(2026, 11, 7)

    // ---------- Splitting into installments ----------

    @Test
    fun wholeRupeesSplitInWholeRupeesAndTotalIsExact() {
        val plan = DebtMath.planInstallments(10_000_00, 3, today, Frequency.MONTHLY)
        assertEquals(listOf(3_333_00L, 3_333_00L, 3_334_00L), plan.map { it.amountPaisa })
        assertEquals(10_000_00L, plan.sumOf { it.amountPaisa })
    }

    @Test
    fun paisaAmountsStillAddUpExactly() {
        val plan = DebtMath.planInstallments(1_000_01, 4, today, Frequency.WEEKLY) // Rs 1,000.01
        assertEquals(1_000_01L, plan.sumOf { it.amountPaisa })
        assertTrue(plan.all { it.amountPaisa > 0 })
    }

    @Test
    fun tinyAmountsNeverMakeZeroInstallments() {
        val plan = DebtMath.planInstallments(2_00, 3, today, Frequency.WEEKLY) // Rs 2 in 3 parts
        assertTrue(plan.all { it.amountPaisa > 0 })
        assertEquals(2_00L, plan.sumOf { it.amountPaisa })
    }

    @Test
    fun monthlyDatesHandleShortMonths() {
        val plan = DebtMath.planInstallments(3_000_00, 3, LocalDate.of(2027, 1, 31), Frequency.MONTHLY)
        assertEquals(
            listOf(LocalDate.of(2027, 1, 31), LocalDate.of(2027, 2, 28), LocalDate.of(2027, 3, 31)),
            plan.map { it.dueDate },
        )
    }

    @Test
    fun weeklyDatesAre7DaysApart() {
        val plan = DebtMath.planInstallments(2_000_00, 2, today, Frequency.WEEKLY)
        assertEquals(today.plusDays(7), plan[1].dueDate)
    }

    @Test
    fun badPlansAreRefused() {
        assertThrows(IllegalArgumentException::class.java) { DebtMath.planInstallments(0, 3, today, Frequency.MONTHLY) }
        assertThrows(IllegalArgumentException::class.java) { DebtMath.planInstallments(1_000_00, 0, today, Frequency.MONTHLY) }
        assertThrows(IllegalArgumentException::class.java) { DebtMath.planInstallments(1_000_00, 121, today, Frequency.MONTHLY) }
        assertThrows(IllegalArgumentException::class.java) { DebtMath.planOneTime(-5, null) }
    }

    // ---------- Who has paid what ----------

    private fun installments(vararg dueDates: LocalDate?) =
        dueDates.mapIndexed { i, due -> Installment(id = i + 1L, debtId = 1, number = i + 1, dueDate = due, amountPaisa = 1_000_00) }

    @Test
    fun partialRepaymentFillsOldestInstallmentFirst() {
        val list = installments(today.plusDays(10), today.plusDays(40), today.plusDays(70))
        val statuses = DebtMath.statuses(list, repaidPaisa = 1_500_00, today = today)
        assertEquals(listOf(1_000_00L, 500_00L, 0L), statuses.map { it.paidPaisa })
        assertEquals(
            listOf(InstallmentState.PAID, InstallmentState.PARTLY_PAID, InstallmentState.UPCOMING),
            statuses.map { it.state },
        )
    }

    @Test
    fun pastDueAndNotFullyPaidIsOverdue() {
        val list = installments(today.minusDays(1), today, today.plusDays(1))
        val statuses = DebtMath.statuses(list, repaidPaisa = 200_00, today = today)
        assertEquals(
            listOf(InstallmentState.OVERDUE, InstallmentState.DUE_TODAY, InstallmentState.UPCOMING),
            statuses.map { it.state },
        )
    }

    @Test
    fun noDeadlineIsNeverOverdue() {
        val statuses = DebtMath.statuses(installments(null), repaidPaisa = 0, today = today)
        assertEquals(InstallmentState.NO_DUE_DATE, statuses.single().state)
    }

    // ---------- Whole debts and people ----------

    private fun debt(direction: DebtDirection, principalRupees: Long, repaidRupees: Long, due: LocalDate?, personId: Long = 1): DebtWithDetails {
        val d = Debt(id = 1, personId = personId, direction = direction, principalPaisa = principalRupees * 100, startDate = today)
        val start = Entry(type = EntryType.valueOf(direction.name), amountPaisa = principalRupees * 100, date = today, accountId = 1, personId = 1, debtId = 1)
        val repayType = if (direction == DebtDirection.LENT) EntryType.GOT_BACK else EntryType.PAID_BACK
        val repay = Entry(type = repayType, amountPaisa = repaidRupees * 100, date = today, accountId = 1, personId = 1, debtId = 1)
        val inst = Installment(debtId = 1, number = 1, dueDate = due, amountPaisa = principalRupees * 100)
        return DebtWithDetails(d, listOf(inst), if (repaidRupees > 0) listOf(start, repay) else listOf(start))
    }

    @Test
    fun theOriginalLoanIsNotCountedAsARepayment() {
        val summary = DebtMath.summarize(debt(DebtDirection.LENT, 3_000, 0, null), today)
        assertEquals(0L, summary.repaidPaisa)
        assertEquals(3_000_00L, summary.outstandingPaisa)
    }

    @Test
    fun fullyRepaidDebtIsSettled() {
        val summary = DebtMath.summarize(debt(DebtDirection.LENT, 3_000, 3_000, today.minusDays(5)), today)
        assertTrue(summary.isSettled)
        assertFalse(summary.isOverdue) // paid, so not overdue even though the date passed
        assertNull(summary.nextDue)
    }

    @Test
    fun netWithPersonNetsLendingAgainstBorrowing() {
        val lent = DebtMath.summarize(debt(DebtDirection.LENT, 5_000, 0, null), today)
        val borrowed = DebtMath.summarize(debt(DebtDirection.BORROWED, 2_000, 0, null), today)
        assertEquals(3_000_00L, DebtMath.netWithPerson(listOf(lent, borrowed))) // they owe me 3,000
    }

    // ---------- "Owed to me" and "I owe" (Home and Money › People share this) ----------

    private fun open(direction: DebtDirection, rupees: Long, personId: Long, due: LocalDate? = null) =
        DebtMath.summarize(debt(direction, rupees, 0, due, personId), today)

    @Test
    fun totalsNetEachPersonBeforeAddingUp() {
        // Ali (1) owes me 1,000 and I owe Ali 300: Ali owes me 700, and I owe nobody
        val totals = DebtMath.totals(listOf(open(DebtDirection.LENT, 1_000, 1), open(DebtDirection.BORROWED, 300, 1)))
        assertEquals(700_00L, totals.owedToMePaisa)
        assertEquals(0L, totals.iOwePaisa)
        assertEquals(1, totals.peopleCount)
    }

    @Test
    fun totalsKeepDifferentPeopleApart() {
        // Ali (1) owes me 1,000. I owe Sara (2) 400. One does not cancel the other.
        val totals = DebtMath.totals(listOf(open(DebtDirection.LENT, 1_000, 1), open(DebtDirection.BORROWED, 400, 2)))
        assertEquals(1_000_00L, totals.owedToMePaisa)
        assertEquals(400_00L, totals.iOwePaisa)
        assertEquals(2, totals.peopleCount)
    }

    @Test
    fun totalsLeaveOutSettledDebtsAndCountOverduePeopleOnce() {
        val settled = DebtMath.summarize(debt(DebtDirection.LENT, 500, 500, null, personId = 3), today)
        val late1 = open(DebtDirection.LENT, 200, 1, due = today.minusDays(3))
        val late2 = open(DebtDirection.LENT, 300, 1, due = today.minusDays(9))
        val totals = DebtMath.totals(listOf(settled, late1, late2))
        assertEquals(500_00L, totals.owedToMePaisa)
        assertEquals(1, totals.peopleCount)   // the settled person isn't counted
        assertEquals(1, totals.overdueCount)  // two late loans, one late person
    }

    @Test
    fun ahmedExample() {
        // "I lent Ahmed 3,000 rupees today. He will return the money on November 20."
        val plan = DebtMath.planOneTime(3_000_00, LocalDate.of(2026, 11, 20))
        assertEquals(1, plan.size)
        assertEquals(3_000_00L, plan[0].amountPaisa)
        assertEquals(LocalDate.of(2026, 11, 20), plan[0].dueDate)
    }

    // ---------- Re-splitting after an edit ----------

    private fun inst(n: Int, amount: Long, due: LocalDate?) = Installment(id = n.toLong(), debtId = 9, number = n, dueDate = due, amountPaisa = amount)

    @Test
    fun resplitKeepsCountAndDatesAndTotalIsExact() {
        val old = listOf(inst(1, 3_333_00, today), inst(2, 3_333_00, today.plusMonths(1)), inst(3, 3_334_00, today.plusMonths(2)))
        val new = DebtMath.resplit(old, 12_000_00)
        assertEquals(listOf(4_000_00L, 4_000_00L, 4_000_00L), new.map { it.amountPaisa })
        assertEquals(old.map { it.dueDate }, new.map { it.dueDate })
        assertEquals(old.map { it.id }, new.map { it.id })
    }

    @Test
    fun resplitOneInstallmentTakesTheWholeAmount() =
        assertEquals(listOf(7_550L), DebtMath.resplit(listOf(inst(1, 5_000_00, null)), 7_550).map { it.amountPaisa })

    @Test
    fun resplitRefusesAmountSmallerThanInstallmentCount() {
        assertThrows(IllegalArgumentException::class.java) { DebtMath.resplit(listOf(inst(1, 100, null), inst(2, 100, null)), 1) }
    }
}
