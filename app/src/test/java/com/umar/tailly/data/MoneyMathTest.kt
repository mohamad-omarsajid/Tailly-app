package com.umar.tailly.data

import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.AccountType
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntrySum
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.money.AccountBalance
import com.umar.tailly.data.money.EntryProblem
import com.umar.tailly.data.money.EntryRules
import com.umar.tailly.data.money.MoneyMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MoneyMathTest {

    private val day = LocalDate.of(2026, 11, 7)
    private val cash = Account(id = 1, name = "Cash", type = AccountType.CASH, openingBalancePaisa = 5_000_00)
    private val bank = Account(id = 2, name = "Bank", type = AccountType.BANK, openingBalancePaisa = 20_000_00)

    private fun entry(type: EntryType, rupees: Long, account: Long = 1, to: Long? = null) =
        Entry(type = type, amountPaisa = rupees * 100, date = day, accountId = account, toAccountId = to)

    // ---------- Balance: every entry type moves money the right way ----------

    @Test
    fun incomeAddsExpenseSubtracts() {
        val entries = listOf(entry(EntryType.INCOME, 1_000), entry(EntryType.EXPENSE, 300))
        assertEquals((5_000 + 1_000 - 300) * 100L, MoneyMath.balanceOf(cash, entries))
    }

    @Test
    fun lendingAndRepaymentsMoveCash() {
        val entries = listOf(
            entry(EntryType.LENT, 3_000),      // cash leaves
            entry(EntryType.GOT_BACK, 1_000),  // part comes back
            entry(EntryType.BORROWED, 2_000),  // cash arrives
            entry(EntryType.PAID_BACK, 500),   // part goes back
        )
        assertEquals((5_000 - 3_000 + 1_000 + 2_000 - 500) * 100L, MoneyMath.balanceOf(cash, entries))
    }

    @Test
    fun entriesInOtherAccountsDontAffectThisOne() {
        val entries = listOf(entry(EntryType.EXPENSE, 999, account = 2))
        assertEquals(5_000_00L, MoneyMath.balanceOf(cash, entries))
    }

    @Test
    fun transferMovesMoneyButTotalStaysTheSame() {
        val atm = entry(EntryType.TRANSFER, 4_000, account = 2, to = 1) // Bank -> Cash
        val balances = MoneyMath.balances(listOf(cash, bank), listOf(atm))
        assertEquals(9_000_00L, balances[0].balancePaisa)  // cash went up
        assertEquals(16_000_00L, balances[1].balancePaisa) // bank went down
        assertEquals(25_000_00L, balances.sumOf { it.balancePaisa }) // total unchanged
    }

    @Test
    fun balanceCanGoNegative() {
        // Real life: you can overspend. The app must show it honestly, not hide it.
        assertEquals(-1_000_00L, MoneyMath.balanceOf(cash, listOf(entry(EntryType.EXPENSE, 6_000))))
    }

    // ---------- Totals ----------

    @Test
    fun monthTotalsSeparateEachType() {
        val entries = listOf(
            entry(EntryType.INCOME, 50_000), entry(EntryType.INCOME, 10_000),
            entry(EntryType.EXPENSE, 12_000), entry(EntryType.LENT, 3_000),
        )
        val totals = MoneyMath.totals(entries)
        assertEquals(60_000_00L, totals.incomePaisa)
        assertEquals(12_000_00L, totals.expensePaisa) // lending is not spending
    }

    @Test
    fun balancesFromSumsMatchBalancesFromEntries() {
        val entries = listOf(
            entry(EntryType.INCOME, 1_000), entry(EntryType.EXPENSE, 300), entry(EntryType.LENT, 200, account = 2),
            entry(EntryType.TRANSFER, 4_000, account = 2, to = 1), entry(EntryType.TRANSFER, 50, account = 1, to = 1),
        )
        val sums = entries.groupBy { Triple(it.accountId, it.toAccountId, it.type) }
            .map { (k, list) -> EntrySum(k.first, k.second, k.third, list.sumOf { it.amountPaisa }) }
        val expected = listOf(cash, bank).map { AccountBalance(it, MoneyMath.balanceOf(it, entries)) }
        assertEquals(expected, MoneyMath.balances(listOf(cash, bank), entries))
        assertEquals(expected, MoneyMath.balancesFromSums(listOf(cash, bank), sums))
    }

    @Test
    fun sumByGroupsAndSortsBiggestFirst() {
        val food = 10L
        val transport = 11L
        val entries = listOf(
            entry(EntryType.EXPENSE, 200).copy(categoryId = transport),
            entry(EntryType.EXPENSE, 500).copy(categoryId = food),
            entry(EntryType.EXPENSE, 400).copy(categoryId = food),
            entry(EntryType.INCOME, 9_999).copy(categoryId = food), // different type: ignored
        )
        val byCategory = MoneyMath.sumBy(entries, EntryType.EXPENSE) { it.categoryId }
        assertEquals(listOf(food to 900_00L, transport to 200_00L), byCategory)
    }

    // ---------- EntryRules ----------

    @Test
    fun validExpensePasses() {
        assertTrue(EntryRules.check(entry(EntryType.EXPENSE, 100).copy(categoryId = 1)).isEmpty())
    }

    @Test
    fun zeroAndHugeAmountsAreRejected() {
        val zero = entry(EntryType.EXPENSE, 0).copy(categoryId = 1)
        val huge = zero.copy(amountPaisa = EntryRules.MAX_AMOUNT_PAISA + 1)
        assertEquals(listOf(EntryProblem.AMOUNT_NOT_POSITIVE), EntryRules.check(zero))
        assertEquals(listOf(EntryProblem.AMOUNT_TOO_LARGE), EntryRules.check(huge))
    }

    @Test
    fun eachTypeNeedsItsLinks() {
        assertEquals(listOf(EntryProblem.CATEGORY_MISSING), EntryRules.check(entry(EntryType.INCOME, 1)))
        assertEquals(listOf(EntryProblem.PERSON_MISSING), EntryRules.check(entry(EntryType.LENT, 1)))
        assertEquals(
            listOf(EntryProblem.PERSON_MISSING, EntryProblem.DEBT_MISSING),
            EntryRules.check(entry(EntryType.GOT_BACK, 1)),
        )
        assertEquals(listOf(EntryProblem.TRANSFER_TARGET_INVALID), EntryRules.check(entry(EntryType.TRANSFER, 1, to = 1)))
    }
}
