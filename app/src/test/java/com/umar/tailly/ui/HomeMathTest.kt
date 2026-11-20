package com.umar.tailly.ui

import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.Task
import com.umar.tailly.ui.home.HomeMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

/** Home's sums, checked against the numbers in the Figma Home frame (Monday 9 November). */
class HomeMathTest {

    private val nov9 = LocalDate.of(2026, 11, 9)
    private val utc = ZoneOffset.UTC

    private fun rs(r: Long) = r * 100

    private fun millis(day: LocalDate) = day.atStartOfDay(utc).toInstant().toEpochMilli()

    private fun mustPay(title: String, rupees: Long, due: LocalDate) = Task(
        listId = 1, title = title, dueDate = due, amountPaisa = rs(rupees), repeat = Frequency.MONTHLY,
    )

    private val mustPays = listOf(
        mustPay("Brother's allowance", 500, LocalDate.of(2026, 11, 7)),
        mustPay("Internet bill", 3_200, nov9),
        // Paid: ticked in November, which moved them to December
        mustPay("Electricity bill", 4_300, LocalDate.of(2026, 12, 8)).copy(lastDoneAt = millis(LocalDate.of(2026, 11, 8))),
        mustPay("Mobile package", 1_500, LocalDate.of(2026, 12, 5)).copy(lastDoneAt = millis(LocalDate.of(2026, 11, 5))),
        // Not a must-pay: no amount
        Task(listId = 1, title = "Submit Android assignment", dueDate = nov9),
    )

    @Test
    fun `weeks left - 9 November has 21 days left, so 3 weeks`() {
        assertEquals(3, HomeMath.weeksLeftInMonth(nov9))
    }

    @Test
    fun `weeks left - never below one on the last day`() {
        assertEquals(1, HomeMath.weeksLeftInMonth(LocalDate.of(2026, 11, 30)))
    }

    @Test
    fun `must-pays - ticked this month counts as paid, biggest unpaid first`() {
        val result = HomeMath.mustPays(mustPays, YearMonth.of(2026, 11), utc)
        assertEquals(4, result.total)
        assertEquals(2, result.paidCount)
        assertEquals(rs(5_800), result.paidPaisa)
        assertEquals(listOf("Internet bill", "Brother's allowance"), result.left.map { it.title })
    }

    @Test
    fun `must-pays - a new bill first due next month is not this month's`() {
        val rent = mustPay("Rent", 30_000, LocalDate.of(2026, 12, 1)) // created in November, never ticked
        val result = HomeMath.mustPays(listOf(rent), YearMonth.of(2026, 11), utc)
        assertEquals(0, result.total)
        assertEquals(0, result.paidCount)
        assertEquals(0L, result.paidPaisa)
    }

    @Test
    fun `must-pays - ticked this month counts as paid`() {
        val ticked = mustPay("Rent", 10_000, LocalDate.of(2026, 11, 1))
            .copy(completedAt = LocalDate.of(2026, 11, 2).atStartOfDay(utc).toInstant().toEpochMilli())
        val result = HomeMath.mustPays(listOf(ticked), YearMonth.of(2026, 11), utc)
        assertEquals(1, result.paidCount)
    }

    @Test
    fun `spending room - limit minus spent minus unpaid must-pays, share for this week`() {
        val entries = listOf(
            Entry(type = EntryType.EXPENSE, amountPaisa = rs(18_000), date = LocalDate.of(2026, 11, 3), accountId = 1),
            Entry(type = EntryType.EXPENSE, amountPaisa = rs(450), date = nov9, accountId = 1),
            // Not spending: income, transfers, last month
            Entry(type = EntryType.INCOME, amountPaisa = rs(25_000), date = nov9, accountId = 1),
            Entry(type = EntryType.TRANSFER, amountPaisa = rs(10_000), date = nov9, accountId = 1, toAccountId = 2),
            Entry(type = EntryType.EXPENSE, amountPaisa = rs(999), date = LocalDate.of(2026, 10, 31), accountId = 1),
        )
        val mp = HomeMath.mustPays(mustPays, YearMonth.of(2026, 11), utc)
        val room = HomeMath.spendingRoom(rs(40_000), nov9, entries, mp)

        assertEquals(rs(3_700), room.unpaidMustPaysPaisa)
        assertEquals(rs(17_850), room.leftThisMonthPaisa)   // 40,000 − 18,450 − 3,700
        assertEquals(567_900L, room.leftThisWeekPaisa)       // 17,850 × 7 days this week ÷ 22 days left (9–30 Nov) = 5,679.54, whole rupees
        assertEquals(30, room.days.size)
        assertEquals(rs(18_000), room.days[2])              // 3 November
        assertEquals(0L, room.days[0])                      // a past day with no spending
        assertNull(room.days[9])                             // 10 November hasn't happened yet
    }
}
