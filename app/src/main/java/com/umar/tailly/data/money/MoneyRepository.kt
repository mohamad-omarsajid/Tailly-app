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

    fun categories(kind: CategoryKind): Flow<List<Category>> = categories.observe(kind)

    /** All categories, for looking up names of old entries. */
    val allCategories: Flow<List<Category>> = categories.observeAll()

    /**
     * Every entry, newest first. One query shared by every screen watching it (Home, Cards...).
     * It stops 5 s after the last one leaves and forgets the list then, so nobody starts from an old copy.
     */
    val allEntries: Flow<List<Entry>> = entries.observeAll()
        .shareIn(scope, SharingStarted.WhileSubscribed(5_000, 0), replay = 1)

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
}
