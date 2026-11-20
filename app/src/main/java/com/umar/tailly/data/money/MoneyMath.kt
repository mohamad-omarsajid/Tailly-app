package com.umar.tailly.data.money

import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType

/** An account with its current balance. */
data class AccountBalance(val account: Account, val balancePaisa: Long)

/** Totals for a set of entries (usually one month). */
data class Totals(
    val incomePaisa: Long,
    val expensePaisa: Long,
    val lentPaisa: Long,
    val borrowedPaisa: Long,
    val gotBackPaisa: Long,
    val paidBackPaisa: Long,
) {
    /** Earned minus spent. Lending and borrowing aren't earning or spending, so they're not included. */
    val netPaisa: Long get() = incomePaisa - expensePaisa
}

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

    fun balances(accounts: List<Account>, entries: List<Entry>): List<AccountBalance> =
        accounts.map { AccountBalance(it, balanceOf(it, entries)) }

    fun totals(entries: List<Entry>): Totals {
        fun sum(type: EntryType) = entries.filter { it.type == type }.sumOf { it.amountPaisa }
        return Totals(
            incomePaisa = sum(EntryType.INCOME),
            expensePaisa = sum(EntryType.EXPENSE),
            lentPaisa = sum(EntryType.LENT),
            borrowedPaisa = sum(EntryType.BORROWED),
            gotBackPaisa = sum(EntryType.GOT_BACK),
            paidBackPaisa = sum(EntryType.PAID_BACK),
        )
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
