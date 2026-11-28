package com.umar.tailly.data

import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.AccountType
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.money.AccountBalance
import com.umar.tailly.data.money.homeEntriesOf
import com.umar.tailly.ui.home.HomeMath
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import kotlin.random.Random

/**
 * Home loads only this month's entries, the 5 newest and the oldest (MoneyRepository.homeEntries).
 * Its summary must be exactly what it would be from every entry ever logged.
 */
class HomeEntriesTest {

    private val types = listOf(EntryType.EXPENSE, EntryType.INCOME, EntryType.EXPENSE, EntryType.TRANSFER)

    /** Every entry, newest first, like EntryDao.observeAll (date DESC, id DESC). */
    private fun history(rnd: Random, count: Int, today: LocalDate): List<Entry> =
        (1..count).map { id ->
            Entry(
                id = id.toLong(), type = types[rnd.nextInt(types.size)], amountPaisa = rnd.nextLong(100, 900_000),
                date = today.minusDays(rnd.nextLong(0, 500)), accountId = 1, toAccountId = null,
            )
        }.sortedWith(compareByDescending<Entry> { it.date }.thenByDescending { it.id })

    private fun subsetFor(all: List<Entry>, today: LocalDate): List<Entry> {
        val month = YearMonth.from(today)
        val inMonth = all.filter { YearMonth.from(it.date) == month }
        val oldest = all.sortedWith(compareBy<Entry> { it.date }.thenBy { it.id }).firstOrNull()
        return homeEntriesOf(inMonth, all.take(5), oldest)
    }

    @Test
    fun `home summary from the small queries equals the summary from every entry`() {
        val account = Account(id = 1, name = "Cash", type = AccountType.CASH)
        val balances = listOf(AccountBalance(account, 50_000))
        for (seed in 1..60) {
            val rnd = Random(seed)
            val today = LocalDate.of(2026, 11, 1).plusDays(rnd.nextLong(0, 60))
            val all = history(rnd, rnd.nextInt(0, 400), today)
            val limit = if (seed % 2 == 0) 4_000_000L else null
            val full = HomeMath.summarize(today, balances, all, emptyList(), emptyList(), limit, null, ZoneOffset.UTC)
            val small = HomeMath.summarize(today, balances, subsetFor(all, today), emptyList(), emptyList(), limit, null, ZoneOffset.UTC)
            assertEquals("seed $seed", full, small)
        }
    }

    @Test
    fun `no entries gives an empty list`() {
        assertEquals(emptyList<Entry>(), homeEntriesOf(emptyList(), emptyList(), null))
    }
}
