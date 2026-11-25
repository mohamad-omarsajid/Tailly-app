package com.umar.tailly.ui

import com.umar.tailly.data.local.Debt
import com.umar.tailly.data.local.DebtDirection
import com.umar.tailly.data.local.DebtWithDetails
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.Installment
import com.umar.tailly.data.people.DebtMath
import com.umar.tailly.ui.common.Names
import com.umar.tailly.ui.entry.EntryLogic
import com.umar.tailly.ui.entry.EntryLogic.PersonMeta
import com.umar.tailly.ui.entry.FieldKey
import com.umar.tailly.ui.entry.Helper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class EntryLogicTest {

    private val today = LocalDate.of(2026, 11, 9)

    private fun debt(
        id: Long,
        direction: DebtDirection,
        start: LocalDate,
        installments: List<Pair<LocalDate?, Long>>,
        repaid: Long = 0,
    ) = DebtMath.summarize(
        DebtWithDetails(
            Debt(id = id, personId = 1, direction = direction, principalPaisa = installments.sumOf { it.second }, startDate = start),
            installments.mapIndexed { i, (due, amt) -> Installment(id = id * 10 + i, debtId = id, number = i + 1, dueDate = due, amountPaisa = amt) },
            if (repaid > 0) listOf(
                Entry(type = if (direction == DebtDirection.LENT) EntryType.GOT_BACK else EntryType.PAID_BACK,
                    amountPaisa = repaid, date = start, accountId = 1, personId = 1, debtId = id),
            ) else emptyList(),
        ),
        today,
    )

    @Test
    fun fieldKeysFollowTheFigmaVariants() {
        assertEquals(listOf(FieldKey.CATEGORY, FieldKey.DATE, FieldKey.PERSON, FieldKey.NOTE), EntryLogic.fields(EntryType.EXPENSE, false))
        assertEquals(listOf(FieldKey.CATEGORY, FieldKey.DATE, FieldKey.PAYER, FieldKey.NOTE), EntryLogic.fields(EntryType.INCOME, false))
        assertEquals(listOf(FieldKey.FROM, FieldKey.TO, FieldKey.DATE, FieldKey.NOTE), EntryLogic.fields(EntryType.TRANSFER, false))
        assertEquals(listOf(FieldKey.ACCOUNT, FieldKey.DATE, FieldKey.DUE, FieldKey.NOTE), EntryLogic.fields(EntryType.LENT, false))
        // Installments: Plan replaces Note
        assertEquals(listOf(FieldKey.ACCOUNT, FieldKey.DATE, FieldKey.FIRST_DUE, FieldKey.PLAN), EntryLogic.fields(EntryType.BORROWED, true))
        assertEquals(listOf(FieldKey.ACCOUNT, FieldKey.DATE, FieldKey.APPLIES_TO, FieldKey.NOTE), EntryLogic.fields(EntryType.GOT_BACK, false))
    }

    @Test
    fun expenseHelperShowsWhatIsLeft() {
        // Figma: 450 from Cash 4,100 → "PKR 3,650 left after this"
        assertEquals(Helper.LeftAfter("Cash", 3_650_00), EntryLogic.helper(EntryType.EXPENSE, 450_00, "Cash", 4_100_00, false, null))
    }

    @Test
    fun expenseBelowZeroWarns() {
        // Figma "Takes Cash below zero": 5,000 from 4,100 → −900
        assertEquals(Helper.BelowZero("Cash", -900_00), EntryLogic.helper(EntryType.EXPENSE, 5_000_00, "Cash", 4_100_00, false, null))
    }

    @Test
    fun noAmountAndEditAndBalanceCheck() {
        assertEquals(Helper.NoAmount, EntryLogic.helper(EntryType.EXPENSE, null, "Cash", 4_100_00, false, null))
        assertEquals(Helper.Editing("Lunch with friends", "Cash"), EntryLogic.helper(EntryType.EXPENSE, 450_00, "Cash", 4_100_00, false, "Lunch with friends"))
        assertEquals(Helper.MatchesBank("Meezan Bank", 98_300_00), EntryLogic.helper(EntryType.EXPENSE, 1_784_00, "Meezan Bank", 100_084_00, true, null))
        assertEquals(Helper.IncomeAfter("Meezan Bank", 125_084_00), EntryLogic.helper(EntryType.INCOME, 25_000_00, "Meezan Bank", 100_084_00, false, null))
        assertEquals(Helper.TransferHas("JazzCash", 12_250_00), EntryLogic.helper(EntryType.TRANSFER, 2_000_00, "JazzCash", 12_250_00, false, null))
    }

    @Test
    fun personNetAfterMatchesFigma() {
        // Lent 1,500 to Ali who owes 5,000 → 6,500
        val lent = EntryLogic.personHelper(EntryType.LENT, "Cash", 4_100_00, 1_500_00, "Ali", 5_000_00) as Helper.PersonNet
        assertEquals(6_500_00L, lent.netAfter)
        // Borrowed 3,000 from Sara, I owe 2,000 → I'll owe 5,000
        val borrowed = EntryLogic.personHelper(EntryType.BORROWED, "JazzCash", 12_250_00, 3_000_00, "Sara", -2_000_00) as Helper.PersonNet
        assertEquals(-5_000_00L, borrowed.netAfter)
        assertTrue(borrowed.moneyIn)
        // Paid back 2,000 of 2,000 → clears
        val paid = EntryLogic.personHelper(EntryType.PAID_BACK, "JazzCash", 12_250_00, 2_000_00, "Sara", -2_000_00) as Helper.PersonNet
        assertEquals(0L, paid.netAfter)
        // Got back 1,000 of 2,000 → 1,000
        val got = EntryLogic.personHelper(EntryType.GOT_BACK, "Cash", 4_100_00, 1_000_00, "Hamza", 2_000_00) as Helper.PersonNet
        assertEquals(1_000_00L, got.netAfter)
    }

    @Test
    fun repaymentGoesToOldestOpenDebtOfTheRightDirection() {
        val settled = debt(1, DebtDirection.LENT, today.minusMonths(3), listOf(null to 1_000_00), repaid = 1_000_00)
        val borrowed = debt(2, DebtDirection.BORROWED, today.minusMonths(2), listOf(null to 500_00))
        val older = debt(3, DebtDirection.LENT, today.minusMonths(2), listOf(today.plusDays(5) to 1_000_00))
        val newer = debt(4, DebtDirection.LENT, today.minusMonths(1), listOf(today.plusDays(2) to 2_000_00))
        assertEquals(3L, EntryLogic.repaymentTarget(EntryType.GOT_BACK, listOf(newer, settled, borrowed, older))!!.details.debt.id)
        assertEquals(2L, EntryLogic.repaymentTarget(EntryType.PAID_BACK, listOf(newer, settled, borrowed, older))!!.details.debt.id)
        assertNull(EntryLogic.repaymentTarget(EntryType.PAID_BACK, listOf(settled)))
    }

    @Test
    fun appliesToNamesTheNextInstallment() {
        val d = debt(5, DebtDirection.LENT, today.minusMonths(3),
            listOf(today.minusMonths(2) to 1_000_00, today.minusDays(2) to 1_000_00, today.plusMonths(1) to 1_000_00), repaid = 1_000_00)
        assertEquals(2, EntryLogic.appliesToInstallment(d))
        assertNull(EntryLogic.appliesToInstallment(debt(6, DebtDirection.LENT, today, listOf(null to 500_00))))
    }

    @Test
    fun personMetaLines() {
        // Hamza: 1 of 3 paid, #2 overdue 2 days
        val hamza = debt(5, DebtDirection.LENT, today.minusMonths(3),
            listOf(today.minusMonths(2) to 1_000_00, today.minusDays(2) to 1_000_00, today.plusMonths(1) to 1_000_00), repaid = 1_000_00)
        assertEquals(PersonMeta.Overdue(2, 1, 3), EntryLogic.personMeta(hamza, today))
        val sara = debt(7, DebtDirection.BORROWED, today.minusDays(5), listOf(LocalDate.of(2026, 11, 30) to 2_000_00))
        assertEquals(PersonMeta.OneTimeDue(LocalDate.of(2026, 11, 30)), EntryLogic.personMeta(sara, today))
        assertEquals(PersonMeta.NothingOpen, EntryLogic.personMeta(null, today))
    }

    @Test
    fun planEachAndNames() {
        assertEquals(1_000_00L, EntryLogic.eachInstallment(3_000_00, 3))
        assertEquals("AR", Names.initials("Ali Raza"))
        assertEquals("SA", Names.initials("sara"))
        assertEquals("Ali", Names.firstWord("Ali Raza"))
        assertEquals(Frequency.MONTHLY, Frequency.valueOf("MONTHLY"))
    }
}
