package com.umar.tailly.ui.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umar.tailly.TaillyApp
import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.Task
import com.umar.tailly.data.local.TaskList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.conflate
import java.time.LocalDate

/** What the Tasks tab shows. */
data class TasksUi(
    val today: LocalDate,
    val lists: List<TaskList>,
    /** The open chip: a list id, or [STARRED]. */
    val selected: Long,
    val title: String,
    /** Open top-level tasks, each followed by its subtasks. */
    val rows: List<Task>,
    val openCount: Int,
    /** Subtasks of each parent, to write "1 of 2 done". */
    val subtasks: Map<Long, List<Task>>,
    val completed: List<Task>,
    val allOpen: Int,
    val allOverdue: Int,
    val accounts: Map<Long, Account>,
    val completedExpanded: Boolean,
    /** "Hide amounts" (Home's eye button) applies to task amounts too. */
    val hidden: Boolean = false,
    /** Chosen currency code; part of the state so a change redraws the list. */
    val currency: String = com.umar.tailly.ui.common.MoneyFormat.currency,
) {
    companion object { const val STARRED = -1L }
}

class TasksViewModel(app: TaillyApp) : ViewModel() {

    private val selected = MutableStateFlow<Long?>(null)
    private val completedExpanded = MutableStateFlow(false)

    val ui: StateFlow<TasksUi?> = combine(
        app.taskRepository.lists,
        app.taskRepository.allTasks,
        app.moneyRepository.activeAccounts,
        selected,
        combine(completedExpanded, app.profileStore.amountsHidden, app.currency) { e, h, c -> Triple(e, h, c) },
    ) { lists, tasks, accounts, chosen, (expanded, hidden, currency) ->
        val today = LocalDate.now()
        // A deleted or archived list falls back to the first list
        val pick = chosen?.takeIf { it == TasksUi.STARRED || lists.any { l -> l.id == it } } ?: lists.firstOrNull()?.id ?: TasksUi.STARRED
        val topLevel = tasks.filter { it.parentId == null }
        val byParent = tasks.filter { it.parentId != null }.groupBy { it.parentId!! }
        val inView = if (pick == TasksUi.STARRED) topLevel.filter { it.isStarred } else topLevel.filter { it.listId == pick }
        val open = inView.filter { it.completedAt == null }.sortedWith(compareBy({ it.sortOrder }, { it.id }))
        val openTop = topLevel.filter { it.completedAt == null }
        TasksUi(
            today = today,
            lists = lists,
            selected = pick,
            title = if (pick == TasksUi.STARRED) "" else lists.firstOrNull { it.id == pick }?.name.orEmpty(),
            rows = open.flatMap { listOf(it) + byParent[it.id].orEmpty().sortedBy { s -> s.sortOrder } },
            openCount = open.size,
            subtasks = byParent,
            completed = inView.filter { it.completedAt != null }.sortedByDescending { it.completedAt },
            allOpen = openTop.size,
            allOverdue = openTop.count { it.dueDate != null && it.dueDate < today },
            accounts = accounts.associateBy { it.id },
            completedExpanded = expanded,
            hidden = hidden,
            currency = currency,
        )
    }
        // Worked out off the drawing thread; if several changes land at once only the newest is drawn
        .flowOn(kotlinx.coroutines.Dispatchers.Default).conflate()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun select(listId: Long) { selected.value = listId }
    fun toggleCompleted() { completedExpanded.value = !completedExpanded.value }
}
