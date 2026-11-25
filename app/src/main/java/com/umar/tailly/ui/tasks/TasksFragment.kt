package com.umar.tailly.ui.tasks

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.umar.tailly.R
import com.umar.tailly.ui.common.staggerIn
import com.umar.tailly.ui.common.beginRows
import com.umar.tailly.ui.common.arrive
import com.umar.tailly.app
import com.umar.tailly.data.local.Task
import com.umar.tailly.data.local.TaskList
import com.umar.tailly.databinding.FragmentTasksBinding
import com.umar.tailly.ui.common.DateText
import com.umar.tailly.ui.common.Chips
import com.umar.tailly.ui.common.Names
import com.umar.tailly.ui.common.Routes
import com.umar.tailly.ui.common.TaskRows
import com.umar.tailly.ui.common.TaskTick
import com.umar.tailly.ui.common.dp
import com.umar.tailly.ui.common.driveStatusScrim
import com.umar.tailly.ui.pickers.TaskPickers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * Tasks tab (Figma "Tasks · Personal list" 180:2741, "New list, empty" 248:9996, "Completed open" 263:11846,
 * "List options" 263:12207, "Reordering" 263:12279).
 * "+" opens Quick add in the open list, a row opens Edit task, long-press a row to drag it,
 * long-press a list chip for its options, "New list" asks for a name.
 */
class TasksFragment : Fragment(R.layout.fragment_tasks) {

    private val viewModel: TasksViewModel by viewModels {
        viewModelFactory { initializer { TasksViewModel(requireContext().app) } }
    }

    /** The sections already rose in (only the first time this screen opens). */
    private var entered = false
    /** Completed was open last time it was drawn (null = not drawn yet). */
    private var shownExpanded: Boolean? = null

    private var _binding: FragmentTasksBinding? = null
    private val binding get() = _binding!!

    private var current: TasksUi? = null
    /** A new state that arrived while a row was being dragged; drawn when the drag ends. */
    private var heldBack: TasksUi? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentTasksBinding.bind(view)

        val extraBottom = resources.getDimensionPixelSize(R.dimen.tab_bottom_space)
        ViewCompat.setOnApplyWindowInsetsListener(binding.scroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.content.updatePadding(top = bars.top + dp(20))
            binding.scroll.updatePadding(bottom = bars.bottom + extraBottom)
            insets
        }
        binding.scroll.driveStatusScrim()
        binding.topBar.topTitle.setText(R.string.tab_tasks)
        // The app-wide eye, right here: no need to go back to Home to show or hide amounts
        com.umar.tailly.ui.common.EyeButton.attach(this, binding.topBar.topEye)
        binding.topBar.topAction.setOnClickListener { addTask() }
        binding.completedHeader.setOnClickListener { viewModel.toggleCompleted() }
        binding.emptyPage.emptyListAdd.setOnClickListener { addTask() }
        binding.rows.onDrop = { from, to -> reorder(from, to) }
        binding.rows.onDragEnd = { heldBack?.let { heldBack = null; show(it) } }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.ui.collect { ui ->
                    if (ui == null) return@collect
                    if (binding.rows.isDragging) heldBack = ui else show(ui)
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun addTask() {
        val selected = current?.selected ?: TasksUi.STARRED
        Routes.quickAddTask(this, listId = if (selected == TasksUi.STARRED) -1L else selected)
    }

    private fun show(ui: TasksUi) {
        current = ui
        val listName = ui.title
        // A list with nothing in it at all: the full-page empty state (Figma 248:9996).
        val emptyList = ui.selected != TasksUi.STARRED && ui.rows.isEmpty() && ui.completed.isEmpty()

        binding.topBar.topSubtitle.text = when {
            ui.selected != TasksUi.STARRED && ui.openCount == 0 -> getString(R.string.tasks_subtitle_nothing_open, listName)
            ui.allOverdue > 0 -> getString(R.string.tasks_subtitle, ui.allOpen, ui.allOverdue)
            else -> getString(R.string.tasks_subtitle_open, ui.allOpen)
        }

        drawChips(ui)

        binding.listCard.isVisible = !emptyList
        binding.emptyPage.root.isVisible = emptyList
        binding.emptyPage.emptyListTitle.text = getString(R.string.tasks_empty_list_title, listName)

        binding.listTitle.text = listName.ifBlank { getString(R.string.tasks_starred) }
        binding.listCount.text = ui.openCount.toString()
        binding.rows.beginRows()
        binding.rows.removeAllViews()
        // A task just added slides in
        ui.rows.forEach { task -> binding.rows.addView(row(task, ui).also { binding.rows.arrive(task.id, it) }) }
        binding.emptyList.isVisible = ui.rows.isEmpty()

        binding.completed.isVisible = ui.completed.isNotEmpty()
        binding.completedTitle.text = getString(R.string.tasks_completed, ui.completed.size)
        // The caret turns (180°) instead of swapping icons; the first draw just sets it
        binding.completedCaret.setImageResource(R.drawable.ic_caret_down)
        val caretTo = if (ui.completedExpanded) 180f else 0f
        if (binding.completedCaret.isLaidOut) {
            binding.completedCaret.animate().rotation(caretTo).setDuration(com.umar.tailly.ui.common.Motion.duration(binding.completedCaret, R.integer.motion_medium)).setInterpolator(com.umar.tailly.ui.common.Motion.move).start()
        } else binding.completedCaret.rotation = caretTo
        binding.completedRows.isVisible = ui.completedExpanded
        binding.completedRows.removeAllViews()
        if (ui.completedExpanded) ui.completed.forEach { binding.completedRows.addView(row(it, ui)) }
        // Opening Completed: its rows rise in
        if (ui.completedExpanded && shownExpanded == false) binding.completedRows.staggerIn(max = 8)
        shownExpanded = ui.completedExpanded
        // First data on this screen: its sections rise in one after another (once)
        if (!entered) { entered = true; binding.content.staggerIn() }
    }

    private fun row(task: Task, ui: TasksUi): View {
        val (meta, error) = metaFor(task, ui)
        val row = TaskRows.create(layoutInflater, binding.rows, task, meta, error, hidden = ui.hidden, showStar = true) {
            TaskTick.tick(this, binding.root, it)
        }
        row.setOnClickListener { Routes.editTask(this, task.id) }
        // Open top-level tasks can be dragged to a new place (long-press).
        if (task.parentId == null && task.completedAt == null) {
            row.tag = task.id
            row.setOnLongClickListener { binding.rows.startDrag(it); true }
        }
        return row
    }

    /** Moves [from] to where [to] is among the open top-level tasks and saves the new order in one go. */
    private fun reorder(from: Long, to: Long) {
        val ui = current ?: return
        val order = ui.rows.filter { it.parentId == null }.toMutableList()
        val i = order.indexOfFirst { it.id == from }
        val j = order.indexOfFirst { it.id == to }
        if (i < 0 || j < 0) return
        order.add(j, order.removeAt(i))
        val changed = order.mapIndexedNotNull { index, t -> if (t.sortOrder != index) t.copy(sortOrder = index) else null }
        if (changed.isEmpty()) return
        val dao = requireContext().app.database.taskDao()
        viewLifecycleOwner.lifecycleScope.launch { dao.updateAll(changed) }
    }

    /**
     * The grey line under a task, as Figma writes it:
     * "Today · Monthly · JazzCash", "Tomorrow · 10:00 AM", "Sat 14 Nov · 1 of 2 done",
     * "Overdue 2 days · Monthly" (red), "Done" for finished subtasks.
     */
    private fun metaFor(task: Task, ui: TasksUi): Pair<String, Boolean> {
        if (task.completedAt != null) return getString(R.string.tasks_done) to false
        val due = task.dueDate
        val overdue = due != null && due < ui.today
        val parts = mutableListOf<String>()
        if (due != null) {
            parts += when {
                overdue -> ChronoUnit.DAYS.between(due, ui.today).toInt().let {
                    if (it == 1) getString(R.string.tasks_overdue_one_day) else getString(R.string.tasks_overdue_days, it)
                }
                // "Today", "Tomorrow", "Sat 14 Nov" this month, else "14 Dec"
                else -> DateText.dayLabel(requireContext(), due, ui.today, withYesterday = false) {
                    if (YearMonth.from(it) == YearMonth.from(ui.today)) DateText.weekday(it) else DateText.short(it)
                }
            }
        }
        task.dueTimeMinutes?.let { if (!overdue) parts += DateText.time(it) }
        val subs = ui.subtasks[task.id].orEmpty()
        if (subs.isNotEmpty()) parts += getString(R.string.tasks_subtasks_done, subs.count { it.completedAt != null }, subs.size)
        task.repeat?.let { parts += getString(TaskFormat.repeatLabel(it)) }
        if (!overdue) task.accountId?.let { ui.accounts[it] }?.let { parts += Names.firstWord(it.name) }
        return parts.joinToString(getString(R.string.dot_separator)) to overdue
    }

    /** Chips: Starred, each list (long-press for options), New list. 36 min tall, 8 apart. */
    private fun drawChips(ui: TasksUi) {
        val chips = binding.chips
        chips.removeAllViews()
        val ctx = requireContext()
        fun add(chip: LinearLayout) {
            chips.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { if (chips.childCount > 0) marginStart = dp(8) })
        }
        add(Chips.make(ctx, getString(R.string.tasks_starred), R.drawable.ic_star, ui.selected == TasksUi.STARRED) { viewModel.select(TasksUi.STARRED) })
        ui.lists.forEach { list ->
            add(Chips.make(ctx, list.name, null, ui.selected == list.id) { viewModel.select(list.id) }.apply {
                setOnLongClickListener { listOptions(list); true }
            })
        }
        add(Chips.make(ctx, getString(R.string.tasks_new_list), R.drawable.ic_plus, false) { newList() })
    }

    /** Figma "Tasks · New list" (263:12135): name it, create it, open it. */
    private fun newList() {
        TaskPickers.textInput(this, getString(R.string.tasks_new_list_title), getString(R.string.tasks_list_name), "",
            getString(R.string.tasks_create_list)) { name ->
            val repo = requireContext().app.taskRepository
            viewLifecycleOwner.lifecycleScope.launch { viewModel.select(repo.addList(name)) }
        }
    }

    /** Figma "Tasks · List options" (263:12207): rename, archive, delete. */
    private fun listOptions(list: TaskList) {
        val options = listOf(getString(R.string.tasks_rename), getString(R.string.tasks_archive_list), getString(R.string.tasks_delete_list))
        TaskPickers.radio(this, list.name, options, -1) { i ->
            when (i) {
                0 -> TaskPickers.textInput(this, getString(R.string.tasks_rename_list), getString(R.string.tasks_list_name), list.name,
                    getString(R.string.tasks_qa_save)) { name -> updateList(list.copy(name = name)) }
                1 -> {
                    val dao = requireContext().app.database.taskDao()
                    updateList(list.copy(isArchived = true))
                    TaskSnack.show(requireActivity(), getString(R.string.tasks_list_archived, list.name)) { dao.updateList(list) }
                }
                2 -> confirmDelete(list)
            }
        }
    }

    private fun updateList(list: TaskList) {
        val dao = requireContext().app.database.taskDao()
        viewLifecycleOwner.lifecycleScope.launch { dao.updateList(list) }
    }

    private fun confirmDelete(list: TaskList) {
        val app = requireContext().app
        viewLifecycleOwner.lifecycleScope.launch {
            val count = app.taskRepository.allTasks.first().count { it.listId == list.id && it.parentId == null }
            val message = if (count == 0) getString(R.string.tasks_delete_list_empty_message)
            else resources.getQuantityString(R.plurals.tasks_delete_list_message, count, count)
            TaskPickers.confirm(this@TasksFragment, getString(R.string.tasks_delete_list_confirm, list.name), message,
                getString(R.string.tasks_delete_list)) {
                val activity = requireActivity()
                viewLifecycleOwner.lifecycleScope.launch {
                    if (current?.selected == list.id) viewModel.select(TasksUi.STARRED)
                    app.database.taskDao().deleteList(list)
                    TaskSnack.show(activity, getString(R.string.tasks_list_deleted, list.name))
                }
            }
        }
    }
}
