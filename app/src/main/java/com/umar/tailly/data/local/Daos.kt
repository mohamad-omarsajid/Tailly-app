package com.umar.tailly.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/*
 * DAOs (Data Access Objects): the list of database questions and changes the app is allowed to make.
 * We write the SQL; Room writes the code that runs it (that's what KSP generates).
 *
 * Two kinds of functions:
 * - suspend fun ...      runs once, in the background, returns a result.
 * - fun ...: Flow<...>   "observe": sends a new result EVERY time the table changes.
 *                        That's how screens update by themselves after you save something.
 */

@Dao
interface AccountDao {
    @Insert
    suspend fun insert(account: Account): Long

    @Update
    suspend fun update(account: Account)

    @Query("SELECT * FROM accounts WHERE isArchived = 0 ORDER BY id")
    fun observeActive(): Flow<List<Account>>

    @Query("SELECT * FROM accounts WHERE isArchived = 0 ORDER BY id")
    suspend fun getActive(): List<Account>

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun get(id: Long): Account?

    /** Archived ones too (Settings · Archived; old entries still need their names). */
    @Query("SELECT * FROM accounts ORDER BY id")
    fun observeAll(): Flow<List<Account>>

    @Query("SELECT COUNT(*) FROM entries WHERE accountId = :id OR toAccountId = :id")
    suspend fun entryCount(id: Long): Int

    @Delete
    suspend fun delete(account: Account)
}

@Dao
interface CategoryDao {
    @Insert
    suspend fun insert(category: Category): Long

    @Update
    suspend fun update(category: Category)

    @Query("SELECT * FROM categories WHERE kind = :kind AND isArchived = 0 ORDER BY sortOrder, name")
    fun observe(kind: CategoryKind): Flow<List<Category>>

    /** Every category, archived ones too: old entries still need their names. */
    @Query("SELECT * FROM categories")
    fun observeAll(): Flow<List<Category>>

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun get(id: Long): Category?

    @Query("SELECT COUNT(*) FROM entries WHERE categoryId = :id")
    suspend fun entryCount(id: Long): Int

    @Delete
    suspend fun delete(category: Category)

    @Query("SELECT * FROM categories WHERE name = :name AND kind = :kind LIMIT 1")
    suspend fun findByName(name: String, kind: CategoryKind): Category?
}

@Dao
interface PersonDao {
    @Insert
    suspend fun insert(person: Person): Long

    @Update
    suspend fun update(person: Person)

    @Delete
    suspend fun delete(person: Person)

    @Query("SELECT * FROM people WHERE isArchived = 0 ORDER BY name COLLATE NOCASE")
    fun observeActive(): Flow<List<Person>>

    @Query("SELECT * FROM people WHERE id = :id")
    suspend fun get(id: Long): Person?

    /** Archived ones too. */
    @Query("SELECT * FROM people ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<Person>>

    /** Entries and debts that point at this person (a person can only be deleted when both are 0). */
    @Query("SELECT (SELECT COUNT(*) FROM entries WHERE personId = :id) + (SELECT COUNT(*) FROM debts WHERE personId = :id)")
    suspend fun usageCount(id: Long): Int
}

@Dao
interface EntryDao {
    @Insert
    suspend fun insert(entry: Entry): Long

    @Update
    suspend fun update(entry: Entry)

    @Delete
    suspend fun delete(entry: Entry)

    @Query("SELECT * FROM entries WHERE id = :id")
    suspend fun get(id: Long): Entry?

    /** One entry, kept up to date (null once it's deleted). */
    @Query("SELECT * FROM entries WHERE id = :id")
    fun observe(id: Long): Flow<Entry?>

    /** The first day anything was logged; null when nothing is. */
    @Query("SELECT MIN(date) FROM entries")
    fun observeFirstDate(): Flow<LocalDate?>

    /** Amounts added up per account, destination and type: all balances need, without loading every entry. */
    @Query("SELECT accountId, toAccountId, type, SUM(amountPaisa) AS amountPaisa FROM entries GROUP BY accountId, toAccountId, type")
    fun observeSums(): Flow<List<EntrySum>>

    /** Newest first. Same date? The one added later comes first. */
    @Query("SELECT * FROM entries ORDER BY date DESC, id DESC")
    fun observeAll(): Flow<List<Entry>>

    /** The newest [limit] entries, same order as [observeAll]. Home's "Recent" needs only these. */
    @Query("SELECT * FROM entries ORDER BY date DESC, id DESC LIMIT :limit")
    fun observeNewest(limit: Int): Flow<List<Entry>>

    /** The oldest entry (the last one in [observeAll]'s order), or null when there are none. */
    @Query("SELECT * FROM entries ORDER BY date ASC, id ASC LIMIT 1")
    fun observeOldest(): Flow<Entry?>

    /** Entries between two days, both included (e.g. one month). */
    @Query("SELECT * FROM entries WHERE date BETWEEN :from AND :to ORDER BY date DESC, id DESC")
    fun observeBetween(from: LocalDate, to: LocalDate): Flow<List<Entry>>

    @Query("SELECT * FROM entries WHERE personId = :personId ORDER BY date DESC, id DESC")
    fun observeForPerson(personId: Long): Flow<List<Entry>>

    @Query("SELECT * FROM entries WHERE debtId = :debtId ORDER BY date, id")
    suspend fun getForDebt(debtId: Long): List<Entry>
}

/** A query result, not a table: the total of every entry sharing one account, destination and type. */
data class EntrySum(
    val accountId: Long,
    val toAccountId: Long?,
    val type: EntryType,
    val amountPaisa: Long,
)

/** A debt together with its installments and every entry linked to it. */
data class DebtWithDetails(
    @Embedded val debt: Debt,
    @Relation(parentColumn = "id", entityColumn = "debtId")
    val installments: List<Installment>,
    /** The original LENT/BORROWED entry AND all repayments. DebtMath picks out the repayments. */
    @Relation(parentColumn = "id", entityColumn = "debtId")
    val entries: List<Entry>,
)

@Dao
interface DebtDao {
    @Insert
    suspend fun insertDebt(debt: Debt): Long

    @Insert
    suspend fun insertInstallments(installments: List<Installment>)

    @Delete
    suspend fun deleteDebt(debt: Debt)

    @Update
    suspend fun updateDebt(debt: Debt)

    /** Replaces a debt's plan (used when its amount is edited). */
    @Query("DELETE FROM installments WHERE debtId = :debtId")
    suspend fun deleteInstallments(debtId: Long)

    @Query("SELECT * FROM installments WHERE debtId = :debtId ORDER BY number")
    suspend fun installmentsOf(debtId: Long): List<Installment>

    @Query("SELECT * FROM debts WHERE id = :id")
    suspend fun get(id: Long): Debt?

    // @Transaction: Room runs the extra queries for installments and entries
    // together with this one, so the three always match.
    @Transaction
    @Query("SELECT * FROM debts WHERE id = :id")
    suspend fun getWithDetails(id: Long): DebtWithDetails?

    @Transaction
    @Query("SELECT * FROM debts WHERE personId = :personId ORDER BY startDate, id")
    fun observeForPerson(personId: Long): Flow<List<DebtWithDetails>>

    @Transaction
    @Query("SELECT * FROM debts ORDER BY startDate, id")
    fun observeAll(): Flow<List<DebtWithDetails>>

    @Transaction
    @Query("SELECT * FROM debts WHERE personId = :personId ORDER BY startDate, id")
    suspend fun getForPerson(personId: Long): List<DebtWithDetails>
}

@Dao
interface TaskDao {
    @Insert
    suspend fun insertList(list: TaskList): Long

    /** Lists that aren't archived. */
    @Query("SELECT * FROM task_lists WHERE isArchived = 0 ORDER BY sortOrder, id")
    fun observeLists(): Flow<List<TaskList>>

    @Query("SELECT * FROM task_lists ORDER BY sortOrder, id")
    fun observeAllLists(): Flow<List<TaskList>>

    @Update
    suspend fun updateList(list: TaskList)

    @Delete
    suspend fun deleteList(list: TaskList)

    // Money tasks point at an account, category and person WITHOUT a foreign key (v2/v3 added them as
    // plain columns). Before one of those rows is deleted, these clear the link so no task points at nothing.
    @Query("UPDATE tasks SET accountId = NULL WHERE accountId = :accountId")
    suspend fun clearAccount(accountId: Long)

    @Query("UPDATE tasks SET categoryId = NULL WHERE categoryId = :categoryId")
    suspend fun clearCategory(categoryId: Long)

    @Query("UPDATE tasks SET personId = NULL WHERE personId = :personId")
    suspend fun clearPerson(personId: Long)

    /** Saves a new order after a drag, in one go. */
    @Update
    suspend fun updateAll(tasks: List<Task>)

    @Insert
    suspend fun insert(task: Task): Long

    @Update
    suspend fun update(task: Task)

    @Delete
    suspend fun delete(task: Task)

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun get(id: Long): Task?

    /** Every task in every list (Home's Today card and Must-pays look across lists). */
    @Query("SELECT * FROM tasks ORDER BY sortOrder, id")
    fun observeAll(): Flow<List<Task>>
}
