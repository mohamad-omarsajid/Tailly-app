package com.umar.tailly.data

import com.umar.tailly.data.backup.BackupCsv
import com.umar.tailly.data.backup.Ledger
import com.umar.tailly.data.backup.LedgerPeriod
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Export: a ledger for a period, with money in, money out and the balance after each entry. */
class LedgerTest {

    private val nov10 = LocalDate.of(2026, 11, 10)
    private val accounts = mapOf(1L to "Cash", 2L to "Bank")
    private val categories = mapOf(7L to "Food", 8L to "Salary")
    private val people = mapOf(3L to "Ali")

    private fun lines(csv: String) = csv.removePrefix("﻿").split("\r\n").filter { it.isNotEmpty() }

    private fun entry(id: Long, type: EntryType, rupees: Long, day: LocalDate, to: Long? = null, title: String = "") =
        Entry(id = id, type = type, amountPaisa = rupees * 100, date = day, accountId = 1, toAccountId = to, title = title)

    // ---------- Periods ----------

    @Test
    fun last7DaysIsTodayAndTheSixDaysBefore() {
        val p = LedgerPeriod.last7Days(nov10)
        assertEquals(LocalDate.of(2026, 11, 4), p.from)
        assertEquals(nov10, p.to)
    }

    @Test
    fun last30DaysIsTodayAndThe29DaysBefore() {
        assertEquals(LocalDate.of(2026, 10, 12), LedgerPeriod.last30Days(nov10).from)
    }

    @Test
    fun thisMonthStartsOnTheFirstAndEndsToday() {
        assertEquals(LedgerPeriod(LocalDate.of(2026, 11, 1), nov10), LedgerPeriod.thisMonth(nov10))
    }

    @Test
    fun lastMonthIsTheWholeMonthBefore_evenAcrossANewYear() {
        assertEquals(LedgerPeriod(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)), LedgerPeriod.lastMonth(nov10))
        val january = LocalDate.of(2027, 1, 5)
        assertEquals(LedgerPeriod(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)), LedgerPeriod.lastMonth(january))
        // February in a leap year ends on the 29th
        assertEquals(LocalDate.of(2028, 2, 29), LedgerPeriod.lastMonth(LocalDate.of(2028, 3, 10)).to)
    }

    @Test
    fun customDatesWorkInEitherOrder() {
        val a = LocalDate.of(2026, 11, 1)
        assertEquals(LedgerPeriod(a, nov10), LedgerPeriod.between(nov10, a))
    }

    @Test
    fun bothEndsOfAPeriodAreIncluded() {
        val p = LedgerPeriod(LocalDate.of(2026, 11, 1), nov10)
        assertTrue(LocalDate.of(2026, 11, 1) in p)
        assertTrue(nov10 in p)
        assertFalse(LocalDate.of(2026, 10, 31) in p)
        assertFalse(nov10.plusDays(1) in p)
    }

    // ---------- The ledger itself ----------

    @Test
    fun theBalanceRunsFromOpeningToClosing() {
        val period = LedgerPeriod(LocalDate.of(2026, 11, 1), nov10)
        val entries = listOf(
            entry(1, EntryType.INCOME, 50_000, LocalDate.of(2026, 11, 2), title = "Salary"),
            entry(2, EntryType.EXPENSE, 1_500, LocalDate.of(2026, 11, 3), title = "Lunch"),
        )
        val out = lines(Ledger.build(entries, openingTotalPaisa = 10_000_00, accounts, categories, people, period))

        assertEquals(Ledger.HEADER, out[0])
        assertEquals("2026-11-01,Opening balance,,,,,,,,10000.00", out[1])
        assertEquals("2026-11-02,Income,Salary,,Cash,,,50000.00,,60000.00", out[2])
        assertEquals("2026-11-03,Expense,Lunch,,Cash,,,,1500.00,58500.00", out[3])
        // The last line adds up the period: 50,000 in, 1,500 out, 58,500 left
        assertEquals("2026-11-10,Closing balance,,,,,,50000.00,1500.00,58500.00", out[4])
        assertEquals(5, out.size)
    }

    @Test
    fun entriesBeforeThePeriodOnlyMoveTheOpeningBalance() {
        val period = LedgerPeriod(LocalDate.of(2026, 11, 1), nov10)
        val entries = listOf(
            entry(1, EntryType.EXPENSE, 2_000, LocalDate.of(2026, 10, 20), title = "Old"),
            entry(2, EntryType.EXPENSE, 500, LocalDate.of(2026, 11, 5), title = "New"),
            entry(3, EntryType.EXPENSE, 900, LocalDate.of(2026, 11, 20), title = "Later"),
        )
        val out = lines(Ledger.build(entries, openingTotalPaisa = 10_000_00, accounts, categories, people, period))

        assertEquals("2026-11-01,Opening balance,,,,,,,,8000.00", out[1]) // 10,000 less the October spend
        assertEquals(1, out.count { it.contains(",New,") })
        assertFalse(out.any { it.contains(",Old,") || it.contains(",Later,") })
        assertEquals(1, Ledger.count(entries, period))
    }

    @Test
    fun aTransferShowsOnBothSidesAndLeavesTheBalanceAlone() {
        val period = LedgerPeriod(nov10, nov10)
        val entries = listOf(entry(1, EntryType.TRANSFER, 5_000, nov10, to = 2, title = "ATM"))
        val out = lines(Ledger.build(entries, openingTotalPaisa = 20_000_00, accounts, categories, people, period))

        assertEquals("2026-11-10,Transfer,ATM,,Cash → Bank,,,5000.00,5000.00,20000.00", out[2])
    }

    @Test
    fun lendingAndRepaymentsMoveTheBalanceTheRightWay() {
        val period = LedgerPeriod(nov10, nov10)
        val entries = listOf(
            entry(1, EntryType.LENT, 1_000, nov10),      // out
            entry(2, EntryType.GOT_BACK, 400, nov10),    // in
            entry(3, EntryType.BORROWED, 300, nov10),    // in
            entry(4, EntryType.PAID_BACK, 100, nov10),   // out
        )
        val out = lines(Ledger.build(entries, openingTotalPaisa = 5_000_00, accounts, categories, people, period))

        assertEquals("4000.00", out[2].substringAfterLast(','))
        assertEquals("4400.00", out[3].substringAfterLast(','))
        assertEquals("4700.00", out[4].substringAfterLast(','))
        assertEquals("4600.00", out[5].substringAfterLast(','))
    }

    @Test
    fun entriesOnTheSameDayStayInTheOrderTheyWereAdded() {
        val period = LedgerPeriod(nov10, nov10)
        val entries = listOf(entry(9, EntryType.EXPENSE, 1, nov10, title = "second"), entry(4, EntryType.EXPENSE, 1, nov10, title = "first"))
        val out = lines(Ledger.build(entries, 0, accounts, categories, people, period))
        assertTrue(out[2].contains(",first,"))
        assertTrue(out[3].contains(",second,"))
    }

    @Test
    fun anEmptyPeriodStillGivesOpeningAndClosing() {
        val out = lines(Ledger.build(emptyList(), openingTotalPaisa = 1_234_56, accounts, categories, people, LedgerPeriod(nov10, nov10)))
        assertEquals(3, out.size)
        assertEquals("2026-11-10,Closing balance,,,,,,0.00,0.00,1234.56", out[2])
    }

    @Test
    fun theFileIsNamedByItsDates() {
        assertEquals("Tailly ledger 2026-11-01 to 2026-11-10.csv", Ledger.fileName(LedgerPeriod(LocalDate.of(2026, 11, 1), nov10)))
    }

    // ---------- Text that a spreadsheet would run as a formula ----------

    @Test
    fun textThatLooksLikeAFormulaIsMadeHarmless() {
        assertEquals("'=SUM(A1:A9)", BackupCsv.field("=SUM(A1:A9)"))
        assertEquals("'+92 300 1234567", BackupCsv.field("+92 300 1234567"))
        assertEquals("'@home", BackupCsv.field("@home"))
        assertEquals("'-discount", BackupCsv.field("-discount"))
    }

    @Test
    fun realNumbersAreLeftAlone() {
        // A negative amount starts with "-" but it IS a number: the spreadsheet must still add it up
        assertEquals("-0.05", BackupCsv.field("-0.05"))
        assertEquals("1500.00", BackupCsv.field("1500.00"))
    }
}
