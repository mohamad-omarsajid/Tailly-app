package com.umar.tailly.ui.common

import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.snackbar.Snackbar
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.local.Task
import kotlinx.coroutines.launch

/**
 * Ticking a task anywhere (Home › Today, a Tasks list).
 * Done tasks are unticked. Open ones are ticked, then a snackbar offers Undo
 * (Figma: "Every save, change and delete... Undo").
 */
object TaskTick {
    fun tick(fragment: Fragment, anchor: View, task: Task) {
        val repo = fragment.requireContext().app.taskRepository
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            if (task.completedAt != null) {
                repo.setDone(task, false)
                return@launch
            }
            // A money task (bill, allowance, invoice): Figma "Log money task" asks how it was paid first.
            if (task.amountPaisa != null) {
                Routes.logMoneyTask(fragment, task.id, task.dueDate?.toEpochDay() ?: -1L)
                return@launch
            }
            val before = repo.tick(task)
            val message = if (task.repeat != null) R.string.task_moved_on else R.string.task_done
            // Same white pill as every other "saved / Undo" message
            val activity = fragment.requireActivity()
            com.umar.tailly.ui.entry.EntryUi.snackbar(activity, fragment.getString(message, task.title)) {
                activity.lifecycleScope.launch { repo.restore(before) }
            }
        }
    }
}
