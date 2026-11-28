package com.umar.tailly.data.money

import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.AppDatabase
import com.umar.tailly.data.local.Category
import com.umar.tailly.data.local.CategoryKind
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.people.DebtMath
import com.umar.tailly.data.people.OverpaymentException
import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.shareIn
import java.time.LocalDate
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
    private val debtDao = db.debtDao()

    /** Lives as long as the repository (one per app): runs the shared query below. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // ── Reading ──

    val activeAccounts: Flow<List<Account>> = accounts.observeActive()

    /** Every account, archived ones too (old entries still need their names). */
    val allAccounts: Flow<List<Account>> = accounts.observeAll()

    /** One account, or null if it's gone. */
    suspend fun account(id: Long): Account? = accounts.get(id)

    /** How many entries use this account, as source or destination (it can only be deleted at 0). */
    suspend fun entryCountOfAccount(id: Long): Int = accounts.entryCount(id)

    /** One category, or null if it's gone. */
    suspend fun category(id: Long): Category? = categories.get(id)

    /** The category with exactly this name and kind, archived or not. null when there is none. */
    suspend fun findCategory(name: String, kind: CategoryKind): Category? = categories.findByName(name.trim(), kind)

    /** How many entries use this category (it can only be deleted at 0). */
    suspend fun entryCountOfCategory(id: Long): Int = categories.entryCount(id)

    /** One entry, or null if it's gone. */
    suspend fun entry(id: Long): Entry? = entries.get(id)

    /** One entry, kept up to date (null once it's deleted). */
    fun observeEntry(id: Long): Flow<Entry?> = entries.observe(id)

    fun categories(kind: CategoryKind): Flow<List<Category>> = categories.observe(kind)

    /** All categories, for looking up names of old entries. */
    val allCategories: Flow<List<Category>> = categories.observeAll()

    /**
     * Every entry, newest first. One query shared by every screen watching it (Home, Cards...).
     * It stops 5 s after the last one leaves and forgets the list then, so nobody starts from an old copy.
     */
    val allEntries: Flow<List<Entry>> = entries.observeAll()
        .shareIn(scope, SharingStarted.WhileSubscribed(5_000, 0), replay = 1)

    /**
     * Only the entries Home reads, newest first: this month's, the 5 newest and the very oldest.
     * HomeMath.summarize gives the same result from this as from every entry, without loading years of
     * history on each change (see HomeEntriesTest).
     */
    fun homeEntries(month: YearMonth): Flow<List<Entry>> =
        kotlinx.coroutines.flow.combine(entriesIn(month), entries.observeNewest(5), entries.observeOldest()) { inMonth, newest, oldest ->
            homeEntriesOf(inMonth, newest, oldest)
        }

    fun entriesIn(month: YearMonth): Flow<List<Entry>> =
        entries.observeBetween(month.atDay(1), month.atEndOfMonth())

    /** The first day anything was logged, null when nothing is. */
    val firstEntryDate: Flow<LocalDate?> = entries.observeFirstDate()

    /**
     * Each account's balance, recalculated whenever an account or entry changes.
     * The database adds the amounts up, so this never loads every entry.
     */
    val balances: Flow<List<AccountBalance>> =
        combine(accounts.observeActive(), entries.observeSums()) { list, sums -> MoneyMath.balancesFromSums(list, sums) }

    /** Balances of every account, archived ones too (editing an old entry must keep its account). */
    val allBalances: Flow<List<AccountBalance>> =
        combine(accounts.observeAll(), entries.observeSums()) { list, sums -> MoneyMath.balancesFromSums(list, sums) }

    // ── Writing ──

    /**
     * Saves an income, expense or transfer.
     * (Lending, borrowing and repayments must go through PeopleRepository.)
     */
    suspend fun addEntry(entry: Entry): Long {
        require(entry.type in listOf(EntryType.INCOME, EntryType.EXPENSE, EntryType.TRANSFER, EntryType.ADJUSTMENT_IN, EntryType.ADJUSTMENT_OUT)) {
            "Use PeopleRepository for ${entry.type}"
        }
        val problems = EntryRules.check(entry)
        if (problems.isNotEmpty()) throw InvalidEntryException(problems)
        return entries.insert(entry)
    }

    /**
     * Saves an edited entry. Entries that belong to a debt keep the debt in step, in one transaction:
     * - lending / borrowing: the debt's amount, start date and installment plan follow the entry
     *   (refused if the new amount is less than what was already repaid);
     * - repayments: refused if the new amount is more than what's still owed (OverpaymentException).
     * A debt entry can't change type, person or debt.
     */
    suspend fun updateEntry(entry: Entry) {
        val problems = EntryRules.check(entry)
        if (problems.isNotEmpty()) throw InvalidEntryException(problems)
        db.withTransaction {
            val old = entries.get(entry.id)
            val debtId = old?.debtId
            if (old == null || debtId == null) {
                entries.update(entry)
                return@withTransaction
            }
            require(entry.type == old.type && entry.debtId == debtId && entry.personId == old.personId) {
                "A debt entry can't change its type, person or debt"
            }
            val details = debtDao.getWithDetails(debtId) ?: throw IllegalArgumentException("Debt $debtId not found")
            val repaid = DebtMath.repaidOf(details)
            when (entry.type) {
                EntryType.LENT, EntryType.BORROWED -> {
                    if (entry.amountPaisa < repaid) throw OverpaymentException(repaid)
                    if (entry.amountPaisa != details.debt.principalPaisa) {
                        val plan = DebtMath.resplit(details.installments, entry.amountPaisa)
                        debtDao.deleteInstallments(debtId)
                        debtDao.insertInstallments(plan)
                    }
                    debtDao.updateDebt(details.debt.copy(principalPaisa = entry.amountPaisa, startDate = entry.date, note = entry.note))
                }
                else -> {
                    // What's owed if this repayment didn't exist, then this repayment again
                    val outstanding = details.debt.principalPaisa - (repaid - old.amountPaisa)
                    if (entry.amountPaisa > outstanding) throw OverpaymentException(outstanding)
                }
            }
            entries.update(entry)
        }
    }

    suspend fun deleteEntry(entry: Entry) = entries.delete(entry)

    /** Undo for a delete: puts the same row back with its old id, so anything pointing at it still works. */
    suspend fun restoreEntry(entry: Entry) {
        entries.insert(entry)
    }

    // ── Accounts ──

    suspend fun addAccount(account: Account): Long = accounts.insert(account)

    suspend fun updateAccount(account: Account) = accounts.update(account)

    /**
     * Hides an account without losing its history. Bills that were paid from it lose the link,
     * so they don't log into an account the user can no longer see. Both happen, or neither.
     */
    suspend fun archiveAccount(account: Account) = db.withTransaction {
        accounts.update(account.copy(isArchived = true))
        db.taskDao().clearAccount(account.id)
    }

    /** Brings an archived account back. */
    suspend fun unarchiveAccount(account: Account) = accounts.update(account.copy(isArchived = false))

    /** Balance check: remembers the day this account was last matched against the real balance. */
    suspend fun markAccountChecked(accountId: Long, day: LocalDate) {
        accounts.get(accountId)?.let { accounts.update(it.copy(lastCheckedOn = day)) }
    }

    /**
     * First launch: saves the accounts the user set up. [wanted] is in the order they were added;
     * [savedIds] remembers which row each one became, so going back and forward in setup edits the
     * same rows instead of adding copies. Returns the updated ids.
     *
     * The database starts with two empty rows, "Cash" and "Bank". An untouched one of the right type is
     * reused; the ones nobody used are removed. With nothing added, one Cash account stays, since every
     * entry needs an account to come from. All in one transaction.
     */
    suspend fun saveSetupAccounts(wanted: List<Account>, savedIds: Map<Int, Long>): Map<Int, Long> = db.withTransaction {
        val ids = savedIds.toMutableMap()
        val starters = accounts.getActive()
            .filter { it.name in STARTER_ACCOUNT_NAMES && it.id !in ids.values && it.openingBalancePaisa == 0L && accounts.entryCount(it.id) == 0 }
            .toMutableList()
        wanted.forEachIndexed { index, account ->
            val already = ids[index]?.let { accounts.get(it) }
            val reuse = already ?: starters.firstOrNull { it.type == account.type }?.also { starters.remove(it) }
            if (reuse != null) {
                accounts.update(account.copy(id = reuse.id))
                ids[index] = reuse.id
            } else {
                ids[index] = accounts.insert(account.copy(id = 0))
            }
        }
        val unused = if (wanted.isNotEmpty()) starters else starters.filter { it.type != com.umar.tailly.data.local.AccountType.CASH }
        unused.forEach { db.taskDao().clearAccount(it.id); accounts.delete(it) }
        ids
    }

    // ── Categories ──

    suspend fun addCategory(category: Category): Long = categories.insert(category)

    suspend fun updateCategory(category: Category) = categories.update(category)

    /**
     * The category called [name], made if there isn't one yet (placed last). Capital letters don't matter,
     * so typing "food" picks the existing "Food" instead of adding a twin, and an archived match comes back.
     */
    suspend fun findOrAddCategory(name: String, kind: CategoryKind): Long = db.withTransaction {
        val clean = name.trim()
        val all = categories.observeAll().first().filter { it.kind == kind }
        val match = all.firstOrNull { it.name.equals(clean, ignoreCase = true) }
        if (match != null) {
            if (match.isArchived) categories.update(match.copy(isArchived = false))
            match.id
        } else {
            val last = all.maxOfOrNull { it.sortOrder } ?: 0
            categories.insert(Category(name = clean, kind = kind, sortOrder = last + 1))
        }
    }

    /** Saves the order the user dragged the categories into: the first one gets 0, the next 1... */
    suspend fun saveCategoryOrder(ordered: List<Category>) = db.withTransaction {
        ordered.forEachIndexed { index, c -> if (c.sortOrder != index) categories.update(c.copy(sortOrder = index)) }
    }

    /**
     * Removes an account nobody uses. Returns false (and changes nothing) when entries still point at it:
     * archive it instead. Money tasks that used it lose the link (they then pay from the first account).
     */
    suspend fun deleteAccountIfUnused(account: Account): Boolean = db.withTransaction {
        if (accounts.entryCount(account.id) > 0) return@withTransaction false
        db.taskDao().clearAccount(account.id)
        accounts.delete(account)
        true
    }

    /** Like deleteAccountIfUnused, for a category. */
    suspend fun deleteCategoryIfUnused(category: Category): Boolean = db.withTransaction {
        if (categories.entryCount(category.id) > 0) return@withTransaction false
        db.taskDao().clearCategory(category.id)
        categories.delete(category)
        true
    }

    private companion object {
        /** The two rows a new database starts with (AppDatabase's StarterData). */
        val STARTER_ACCOUNT_NAMES = setOf("Cash", "Bank")
    }
}

/**
 * Home's entries from three small queries: this month's, the newest few and the oldest one.
 * Merged without duplicates and sorted like EntryDao.observeAll (date DESC, id DESC), so the first
 * five are the newest and the last is the oldest, exactly as in the full list.
 */
internal fun homeEntriesOf(inMonth: List<Entry>, newest: List<Entry>, oldest: Entry?): List<Entry> {
    val byId = LinkedHashMap<Long, Entry>(inMonth.size + newest.size + 1)
    for (e in inMonth) byId[e.id] = e
    for (e in newest) byId[e.id] = e
    if (oldest != null) byId[oldest.id] = oldest
    return byId.values.sortedWith(compareByDescending<Entry> { it.date }.thenByDescending { it.id })
}
