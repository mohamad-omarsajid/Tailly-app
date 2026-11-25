package com.umar.tailly.data.tasks

import androidx.room.withTransaction
import com.umar.tailly.data.local.AppDatabase
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.Task
import com.umar.tailly.data.local.TaskList
import com.umar.tailly.data.money.EntryRules
import com.umar.tailly.data.money.InvalidEntryException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.time.LocalDate

/** What happened when a bill was ticked and its money logged. */
sealed interface LogResult {
    /** Saved. [entryId] is the new entry and [taskBefore] the task as it was, both for Undo. */
    data class Logged(val entryId: Long, val taskBefore: Task) : LogResult
    /** Somebody already ticked this task (an old notification, a second tap): nothing was logged. */
    data object AlreadyDone : LogResult
}

/** Task lists and tasks. */
class TaskRepository(private val db: AppDatabase) {

    private val tasks = db.taskDao()

    val lists: Flow<List<TaskList>> = tasks.observeLists()

    /** Every list, archived ones too. */
    val allLists: Flow<List<TaskList>> = tasks.observeAllLists()

    suspend fun updateList(list: TaskList) = tasks.updateList(list)

    /** Deletes a list. Its tasks go with it (the database cascades). */
    suspend fun deleteList(list: TaskList) = tasks.deleteList(list)

    /** Every task in every list. */
    val allTasks: Flow<List<Task>> = tasks.observeAll()

    /** One task, or null if it's gone. */
    suspend fun get(id: Long): Task? = tasks.get(id)

    suspend fun addList(name: String): Long {
        require(name.isNotBlank()) { "List name is required" }
        return tasks.insertList(TaskList(name = name.trim()))
    }

    suspend fun addTask(task: Task): Long {
        require(task.title.isNotBlank()) { "Task title is required" }
        return tasks.insert(TaskRules.withRepeatDay(task.copy(title = task.title.trim())))
    }

    /**
     * A user edit. A new due date (or repeat) becomes the day a monthly task is really due.
     * Moved to another list? Its subtasks move with it. All in one transaction.
     */
    suspend fun updateTask(task: Task) = db.withTransaction {
        val before = tasks.get(task.id)
        val dateChanged = before == null || before.dueDate != task.dueDate || before.repeat != task.repeat
        tasks.update(if (dateChanged) TaskRules.withRepeatDay(task) else task)
        if (before != null && before.listId != task.listId) {
            val subs = tasks.observeAll().first().filter { it.parentId == task.id }
            if (subs.isNotEmpty()) tasks.updateAll(subs.map { it.copy(listId = task.listId) })
        }
    }

    /** Saves a new order after a drag. [changed] holds only the tasks whose position moved. */
    suspend fun saveOrder(changed: List<Task>) = tasks.updateAll(changed)

    /** A task's subtasks. */
    suspend fun subtasksOf(taskId: Long): List<Task> = tasks.observeAll().first().filter { it.parentId == taskId }

    /** Undo for a delete: the task and its subtasks go back with their old ids (parent first). */
    suspend fun restoreDeleted(task: Task, subtasks: List<Task>) = db.withTransaction {
        tasks.insert(task)
        subtasks.forEach { tasks.insert(it) }
    }

    /**
     * Ticking a bill: saves its expense (or income) and moves the bill on, as ONE step.
     * Both happen, or neither does.
     *
     * [task] is the task as the screen last saw it. It is read again inside the transaction, and if it
     * was already ticked since (finished, or moved to its next date), nothing is logged. That is what
     * stops an old notification or a second tap from logging the same bill twice.
     *
     * The account and category it was paid with are remembered on the task for next time.
     */
    suspend fun logMoneyTask(task: Task, entry: Entry): LogResult = db.withTransaction {
        val now = tasks.get(task.id) ?: return@withTransaction LogResult.AlreadyDone
        if (now.completedAt != null || now.dueDate != task.dueDate) return@withTransaction LogResult.AlreadyDone

        val problems = EntryRules.check(entry)
        if (problems.isNotEmpty()) throw InvalidEntryException(problems)
        val entryId = db.entryDao().insert(entry)

        tick(now)
        tasks.get(task.id)?.let { ticked ->
            if (ticked.accountId != entry.accountId || ticked.categoryId != entry.categoryId) {
                tasks.update(ticked.copy(accountId = entry.accountId, categoryId = entry.categoryId))
            }
        }
        LogResult.Logged(entryId, now)
    }

    /** Undo for [logMoneyTask]: removes the entry and puts the task back exactly as it was. */
    suspend fun undoLog(logged: LogResult.Logged) = db.withTransaction {
        db.entryDao().get(logged.entryId)?.let { db.entryDao().delete(it) }
        tasks.update(logged.taskBefore)
    }

    /** Tick or untick. Remembers WHEN it was done, so "Completed" can be sorted by date. */
    suspend fun setDone(task: Task, done: Boolean) =
        tasks.update(task.copy(completedAt = if (done) System.currentTimeMillis() else null))

    /**
     * Ticking a task. A repeating task isn't finished: it moves on to its next date and stays open
     * (Figma "Internet bill logged (moves to next month)"). Returns the task as it was, for Undo.
     * [paid] = false for "Skip this time": it moves on, but this month doesn't count it as paid.
     */
    suspend fun tick(task: Task, paid: Boolean = true): Task {
        val next = TaskRules.nextDue(task)
        if (next != null) {
            tasks.update(task.copy(dueDate = next, lastDoneAt = if (paid) System.currentTimeMillis() else task.lastDoneAt))
        } else {
            setDone(task, true)
        }
        return task
    }

    /** Undo puts the task back exactly as it was. */
    suspend fun restore(task: Task) = tasks.update(task)

    suspend fun deleteTask(task: Task) = tasks.delete(task)
}

/** Task date rules, kept apart so unit tests can check them. */
object TaskRules {
    /**
     * The next due date of a repeating task, or null if it doesn't repeat.
     * A repeating task with no date counts from [today], so ticking it never ends the repeat.
     * Monthly and yearly keep their real day: due on the 31st → 30 Nov → 31 Dec (never stuck on the 30th).
     */
    fun nextDue(task: Task, today: LocalDate = LocalDate.now()): LocalDate? {
        val from = task.dueDate ?: today
        return when (task.repeat) {
            Frequency.DAILY -> from.plusDays(1)
            Frequency.WEEKLY -> from.plusWeeks(1)
            Frequency.MONTHLY -> {
                val next = from.plusMonths(1)
                val day = task.repeatDay ?: from.dayOfMonth
                next.withDayOfMonth(minOf(day, next.lengthOfMonth()))
            }
            // A 29 Feb date becomes 28 Feb in normal years and returns to 29 Feb in leap years
            Frequency.YEARLY -> from.plusYears(1)
                .let { next -> if (task.repeatDay == 29 && from.monthValue == 2 && next.isLeapYear) next.withDayOfMonth(29) else next }
            null -> null
        }
    }

    /** Remembers the day of month a monthly or yearly task is due (set when the user picks the date). */
    fun withRepeatDay(task: Task): Task =
        task.copy(repeatDay = if (task.repeat == Frequency.MONTHLY || task.repeat == Frequency.YEARLY) task.dueDate?.dayOfMonth else null)
}
