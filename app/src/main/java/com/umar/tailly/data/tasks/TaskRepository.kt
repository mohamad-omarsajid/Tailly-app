package com.umar.tailly.data.tasks

import com.umar.tailly.data.local.AppDatabase
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.Task
import com.umar.tailly.data.local.TaskList
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** Task lists and tasks. */
class TaskRepository(db: AppDatabase) {

    private val tasks = db.taskDao()

    val lists: Flow<List<TaskList>> = tasks.observeLists()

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

    /** A user edit. A new due date (or repeat) becomes the day a monthly task is really due. */
    suspend fun updateTask(task: Task) {
        val before = tasks.get(task.id)
        val dateChanged = before == null || before.dueDate != task.dueDate || before.repeat != task.repeat
        tasks.update(if (dateChanged) TaskRules.withRepeatDay(task) else task)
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
