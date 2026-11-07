package com.umar.tailly.data.money

import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.AppDatabase
import com.umar.tailly.data.local.Category
import com.umar.tailly.data.local.CategoryKind
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.YearMonth

/** Thrown when someone tries to save an entry that breaks the rules in EntryRules. */
class InvalidEntryException(val problems: List<EntryProblem>) :
    IllegalArgumentException("Entry not saved: $problems")

/**
 * REPOSITORY: the one place screens go to for money data.
 * Screens never talk to the DAOs directly. If we change how data is stored,
 * only this file changes, not every screen.
 *
 * Income, expenses and transfers live here. Lending, borrowing and repayments
 * go through PeopleRepository, because they also create or update debts.
 */
class MoneyRepository(private val db: AppDatabase) {

    private val accounts = db.accountDao()
    private val categories = db.categoryDao()
    private val entries = db.entryDao()

    // ── Reading ──

    val activeAccounts: Flow<List<Account>> = accounts.observeActive()

    fun categories(kind: CategoryKind): Flow<List<Category>> = categories.observe(kind)

    fun entriesIn(month: YearMonth): Flow<List<Entry>> =
        entries.observeBetween(month.atDay(1), month.atEndOfMonth())

    /** Each account's balance, recalculated whenever an account or entry changes. */
    val balances: Flow<List<AccountBalance>> =
        combine(accounts.observeActive(), entries.observeAll()) { accountList, allEntries ->
            MoneyMath.balances(accountList, allEntries)
        }

    /** Cash + Bank together. */
    val totalBalance: Flow<Long> = balances.map { list -> list.sumOf { it.balancePaisa } }

    fun totalsIn(month: YearMonth): Flow<Totals> = entriesIn(month).map { MoneyMath.totals(it) }

    // ── Writing ──

    /**
     * Saves an income, expense or transfer.
     * (Lending, borrowing and repayments must go through PeopleRepository.)
     */
    suspend fun addEntry(entry: Entry): Long {
        require(entry.type in listOf(EntryType.INCOME, EntryType.EXPENSE, EntryType.TRANSFER)) {
            "Use PeopleRepository for ${entry.type}"
        }
        val problems = EntryRules.check(entry)
        if (problems.isNotEmpty()) throw InvalidEntryException(problems)
        return entries.insert(entry)
    }

    suspend fun updateEntry(entry: Entry) {
        val problems = EntryRules.check(entry)
        if (problems.isNotEmpty()) throw InvalidEntryException(problems)
        entries.update(entry)
    }

    suspend fun deleteEntry(entry: Entry) = entries.delete(entry)

    suspend fun setOpeningBalance(account: Account, openingBalancePaisa: Long) =
        accounts.update(account.copy(openingBalancePaisa = openingBalancePaisa))
}
