package com.umar.tailly.data.tasks

import com.umar.tailly.data.local.AppDatabase
import com.umar.tailly.data.local.Task
import com.umar.tailly.data.local.TaskList
import kotlinx.coroutines.flow.Flow

/** Task lists and tasks. Grows in Phase 7 (reminders, subtasks UI, reordering). */
class TaskRepository(db: AppDatabase) {

    private val tasks = db.taskDao()

    val lists: Flow<List<TaskList>> = tasks.observeLists()

    fun tasksIn(listId: Long): Flow<List<Task>> = tasks.observeInList(listId)

    suspend fun addList(name: String): Long {
        require(name.isNotBlank()) { "List name is required" }
        return tasks.insertList(TaskList(name = name.trim()))
    }

    suspend fun addTask(task: Task): Long {
        require(task.title.isNotBlank()) { "Task title is required" }
        return tasks.insert(task.copy(title = task.title.trim()))
    }

    suspend fun updateTask(task: Task) = tasks.update(task)

    /** Tick or untick. Remembers WHEN it was done, so "Completed" can be sorted by date. */
    suspend fun setDone(task: Task, done: Boolean) =
        tasks.update(task.copy(completedAt = if (done) System.currentTimeMillis() else null))

    suspend fun deleteTask(task: Task) = tasks.delete(task)
}
