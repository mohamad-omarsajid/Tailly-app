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

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun get(id: Long): Account?
}

@Dao
interface CategoryDao {
    @Insert
    suspend fun insert(category: Category): Long

    @Update
    suspend fun update(category: Category)

    @Query("SELECT * FROM categories WHERE kind = :kind AND isArchived = 0 ORDER BY sortOrder, name")
    fun observe(kind: CategoryKind): Flow<List<Category>>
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

    /** Newest first. Same date? The one added later comes first. */
    @Query("SELECT * FROM entries ORDER BY date DESC, id DESC")
    fun observeAll(): Flow<List<Entry>>

    /** Entries between two days, both included (e.g. one month). */
    @Query("SELECT * FROM entries WHERE date BETWEEN :from AND :to ORDER BY date DESC, id DESC")
    fun observeBetween(from: LocalDate, to: LocalDate): Flow<List<Entry>>

    @Query("SELECT * FROM entries WHERE personId = :personId ORDER BY date DESC, id DESC")
    fun observeForPerson(personId: Long): Flow<List<Entry>>

    @Query("SELECT * FROM entries WHERE debtId = :debtId ORDER BY date, id")
    suspend fun getForDebt(debtId: Long): List<Entry>
}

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
}

@Dao
interface TaskDao {
    @Insert
    suspend fun insertList(list: TaskList): Long

    @Query("SELECT * FROM task_lists ORDER BY sortOrder, id")
    fun observeLists(): Flow<List<TaskList>>

    @Insert
    suspend fun insert(task: Task): Long

    @Update
    suspend fun update(task: Task)

    @Delete
    suspend fun delete(task: Task)

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun get(id: Long): Task?

    /** All tasks in a list, including subtasks. Not done first, then by order. */
    @Query("SELECT * FROM tasks WHERE listId = :listId ORDER BY completedAt IS NOT NULL, sortOrder, id")
    fun observeInList(listId: Long): Flow<List<Task>>
}
