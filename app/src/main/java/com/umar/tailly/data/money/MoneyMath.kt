package com.umar.tailly.data.money

import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntrySum
import com.umar.tailly.data.local.EntryType

/** An account with its current balance. */
data class AccountBalance(val account: Account, val balancePaisa: Long)

/** Income and spending for a set of entries (usually one month). Lending and borrowing aren't either. */
data class Totals(
    val incomePaisa: Long,
    val expensePaisa: Long,
)

/**
 * Money calculations, kept in ONE place so every screen agrees.
 * Plain Kotlin with no database, so unit tests can check every rule quickly.
 */
object MoneyMath {

    /** How much one entry changes one account's balance (positive = more money). */
    fun effectOn(accountId: Long, entry: Entry): Long = when {
        entry.type == EntryType.TRANSFER -> when (accountId) {
            entry.accountId -> -entry.amountPaisa    // money left this account
            entry.toAccountId -> entry.amountPaisa   // money arrived here
            else -> 0
        }
        entry.accountId == accountId -> entry.type.balanceSign * entry.amountPaisa
        else -> 0
    }

    /** Opening balance + the effect of every entry. */
    fun balanceOf(account: Account, entries: List<Entry>): Long =
        account.openingBalancePaisa + entries.sumOf { effectOn(account.id, it) }

    /** Every account's balance in one pass over the entries (not accounts × entries). */
    fun balances(accounts: List<Account>, entries: List<Entry>): List<AccountBalance> {
        val moved = HashMap<Long, Long>()
        for (e in entries) addEffect(moved, e.accountId, e.toAccountId, e.type, e.amountPaisa)
        return withMoved(accounts, moved)
    }

    /** Same as [balances], from amounts the database already added up (EntryDao.observeSums). */
    fun balancesFromSums(accounts: List<Account>, sums: List<EntrySum>): List<AccountBalance> {
        val moved = HashMap<Long, Long>()
        for (s in sums) addEffect(moved, s.accountId, s.toAccountId, s.type, s.amountPaisa)
        return withMoved(accounts, moved)
    }

    /** Adds what [amountPaisa] of [type] does to each account it touches; same rules as [effectOn]. */
    private fun addEffect(moved: HashMap<Long, Long>, accountId: Long, toAccountId: Long?, type: EntryType, amountPaisa: Long) {
        if (type == EntryType.TRANSFER) {
            moved[accountId] = (moved[accountId] ?: 0L) - amountPaisa
            // A transfer to the same account only counts as leaving it (effectOn checks the source first)
            if (toAccountId != null && toAccountId != accountId) moved[toAccountId] = (moved[toAccountId] ?: 0L) + amountPaisa
        } else {
            moved[accountId] = (moved[accountId] ?: 0L) + type.balanceSign * amountPaisa
        }
    }

    private fun withMoved(accounts: List<Account>, moved: Map<Long, Long>): List<AccountBalance> =
        accounts.map { AccountBalance(it, it.openingBalancePaisa + (moved[it.id] ?: 0L)) }

    fun totals(entries: List<Entry>): Totals {
        var income = 0L
        var expense = 0L
        for (e in entries) when (e.type) {
            EntryType.INCOME -> income += e.amountPaisa
            EntryType.EXPENSE -> expense += e.amountPaisa
            else -> Unit
        }
        return Totals(incomePaisa = income, expensePaisa = expense)
    }

    /**
     * Adds up entries of one type by a key, biggest first.
     * e.g. expenses by category: sumBy(entries, EXPENSE) { it.categoryId }
     */
    fun <K> sumBy(entries: List<Entry>, type: EntryType, key: (Entry) -> K): List<Pair<K, Long>> =
        entries.filter { it.type == type }
            .groupBy(key)
            .map { (k, list) -> k to list.sumOf { it.amountPaisa } }
            .sortedByDescending { it.second }
}
