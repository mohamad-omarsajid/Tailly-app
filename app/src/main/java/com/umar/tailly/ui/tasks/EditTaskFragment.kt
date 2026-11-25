package com.umar.tailly.ui.tasks

import android.os.Bundle
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.umar.tailly.R
import com.umar.tailly.notify.NotifyPermission
import com.umar.tailly.data.local.ReminderOption
import com.umar.tailly.app
import com.umar.tailly.data.local.CategoryKind
import com.umar.tailly.data.local.Task
import com.umar.tailly.databinding.TasksEditTaskBinding
import com.umar.tailly.databinding.TasksSettingsRowBinding
import com.umar.tailly.ui.common.DateText
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.common.TaskRows
import com.umar.tailly.ui.common.dp
import com.umar.tailly.ui.entry.EntryUi
import com.umar.tailly.ui.common.driveStatusScrim
import com.umar.tailly.ui.pickers.MoneyPickers
import com.umar.tailly.ui.pickers.TaskPickers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Figma "Tasks · Edit task (money task)" (213:7124). Arg taskId.
 * Everything is edited on a draft; nothing is saved until Save (subtasks are added and ticked straight away).
 * Turning off "This task has an amount" clears every money field; changing Type clears the category.
 */
class EditTaskFragment : Fragment(R.layout.tasks_edit_task) {

    private var _b: TasksEditTaskBinding? = null
    private val b get() = _b!!

    /** The task being edited (null until loaded) and the task as stored. */
    private var draft: Task? = null
    private var original: Task? = null
    private var hasAmount = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _b = TasksEditTaskBinding.bind(view)

        ViewCompat.setOnApplyWindowInsetsListener(b.editScroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            b.editContent.updatePadding(top = bars.top + dp(20), bottom = bars.bottom + dp(24))
            insets
        }
        b.editScroll.driveStatusScrim()

        val top = b.editTopBar
        top.topTitle.setText(R.string.tasks_edit_title)
        top.topSubtitle.isVisible = false
        top.topBack.isVisible = true
        top.topBack.setOnClickListener { findNavController().navigateUp() }
        top.topAction.setOnClickListener { draft = draft?.let { it.copy(isStarred = !it.isStarred) }; drawStar() }

        label(b.rowList, R.drawable.ic_list_checks, R.string.tasks_edit_list)
        label(b.rowDue, R.drawable.ic_calendar_blank, R.string.tasks_edit_due)
        label(b.rowTime, R.drawable.ic_clock, R.string.tasks_edit_time)
        label(b.rowRepeat, R.drawable.ic_repeat, R.string.tasks_edit_repeat)
        label(b.rowReminder, R.drawable.ic_bell, R.string.tasks_edit_reminder)
        label(b.rowAmount, R.drawable.ic_money, R.string.tasks_edit_amount)
        label(b.rowType, R.drawable.ic_arrows_left_right, R.string.tasks_edit_type)
        label(b.rowCategory, R.drawable.ic_tag, R.string.tasks_edit_category)
        label(b.rowAccount, R.drawable.ic_wallet, R.string.tasks_edit_account)
        label(b.rowPerson, R.drawable.ic_users, R.string.tasks_edit_person)

        b.editNotes.doAfterTextChanged { b.editNotesCount.text = getString(R.string.tasks_edit_notes_count, it?.length ?: 0) }
        wireRows()
        b.editHasAmount.setOnClickListener { setHasAmount(!hasAmount) }
        b.editAddSubtask.setOnClickListener { addSubtask() }
        b.editSave.setOnClickListener { save() }
        b.editDelete.setOnClickListener { delete() }

        val taskId = requireArguments().getLong("taskId", -1L)
        val app = requireContext().app
        viewLifecycleOwner.lifecycleScope.launch {
            val t = app.database.taskDao().get(taskId)
            if (t == null) { findNavController().navigateUp(); return@launch }
            original = t
            if (draft == null) {
                draft = t
                hasAmount = t.amountPaisa != null
                b.editTitle.setText(t.title)
                b.editNotes.setText(t.notes)
                b.editNotesCount.text = getString(R.string.tasks_edit_notes_count, t.notes.length)
            }
            draw()
        }
        // Subtasks come from the database (they're saved as they're added or ticked).
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.taskRepository.allTasks.collect { all -> drawSubtasks(all.filter { it.parentId == taskId }.sortedWith(compareBy({ it.sortOrder }, { it.id }))) }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    private fun label(row: TasksSettingsRowBinding, icon: Int, text: Int) {
        row.rowIcon.setImageResource(icon)
        row.rowLabel.setText(text)
    }

    private fun wireRows() {
        b.rowList.root.setOnClickListener {
            TaskPickers.list(this, draft?.listId) { id -> update { it.copy(listId = id) } }
        }
        b.rowDue.root.setOnClickListener {
            TaskPickers.date(this, draft?.dueDate) { d -> update { it.copy(dueDate = d) } }
        }
        b.rowTime.root.setOnClickListener {
            TaskPickers.time(this, draft?.dueTimeMinutes) { m -> update { it.copy(dueTimeMinutes = m) } }
        }
        b.rowRepeat.root.setOnClickListener {
            TaskPickers.repeat(this, draft?.repeat) { f -> update { it.copy(repeat = f) } }
        }
        b.rowReminder.root.setOnClickListener {
            val current = draft?.reminder ?: return@setOnClickListener
            TaskPickers.reminder(this, current) { r ->
                update { it.copy(reminder = r) }
                // A reminder can only reach you if Android lets Tailly show notifications
                if (r != ReminderOption.NONE) NotifyPermission.request(this)
            }
        }
        b.rowAmount.root.setOnClickListener { askAmount() }
        b.rowType.root.setOnClickListener {
            val t = draft ?: return@setOnClickListener
            TaskPickers.radio(this, getString(R.string.picker_task_type_title),
                listOf(getString(R.string.tasks_expense), getString(R.string.tasks_income)), if (t.moneyIn) 1 else 0) { i ->
                val moneyIn = i == 1
                // The category belongs to a kind (expense / income): a new type needs a new category.
                update { if (it.moneyIn == moneyIn) it else it.copy(moneyIn = moneyIn, categoryId = null) }
            }
        }
        b.rowCategory.root.setOnClickListener {
            val t = draft ?: return@setOnClickListener
            MoneyPickers.category(this, if (t.moneyIn) CategoryKind.INCOME else CategoryKind.EXPENSE, t.categoryId) { id -> update { it.copy(categoryId = id) } }
        }
        b.rowAccount.root.setOnClickListener {
            MoneyPickers.account(this, draft?.accountId) { id -> update { it.copy(accountId = id) } }
        }
        b.rowPerson.root.setOnClickListener {
            MoneyPickers.person(this, draft?.personId, allowNone = true) { id -> update { it.copy(personId = id) } }
        }
    }

    private fun update(change: (Task) -> Task) {
        draft = draft?.let(change)
        draw()
    }

    private fun askAmount() {
        TaskPickers.textInput(this, getString(R.string.tasks_edit_amount), getString(R.string.tasks_edit_amount),
            draft?.amountPaisa?.let { TaskFormat.plainAmount(it) }.orEmpty(), getString(R.string.picker_task_confirm), numeric = true) { text ->
            TaskFormat.parsePaisa(text)?.let { paisa ->
                update { it.copy(amountPaisa = paisa) }
                // A bill is reminded on the day it's due, with no reminder picked: that needs the permission too
                NotifyPermission.request(this)
            }
        }
    }

    private fun setHasAmount(on: Boolean) {
        hasAmount = on
        if (!on) update { it.copy(amountPaisa = null, accountId = null, categoryId = null, personId = null, moneyIn = false) }
        else {
            draw()
            if (draft?.amountPaisa == null) askAmount()
        }
    }

    private fun drawStar() {
        val starred = draft?.isStarred == true
        b.editTopBar.topAction.setImageResource(if (starred) R.drawable.ic_star_fill else R.drawable.ic_star)
        b.editTopBar.topAction.contentDescription = getString(if (starred) R.string.tasks_edit_unstar else R.string.tasks_edit_star)
    }

    private fun draw() {
        val t = draft ?: return
        val ctx = requireContext()
        val none = getString(R.string.tasks_edit_none)
        drawStar()
        b.rowDue.rowValue.text = t.dueDate?.let { TaskFormat.rowDate(ctx, it) } ?: none
        b.rowTime.rowValue.text = t.dueTimeMinutes?.let { DateText.time(it) } ?: none
        b.rowRepeat.rowValue.text = t.repeat?.let { getString(TaskFormat.repeatLabel(it)) } ?: getString(R.string.picker_task_never)
        b.rowReminder.rowValue.setText(TaskPickers.reminderLabel(t.reminder))
        b.editSwitch.setImageResource(if (hasAmount) R.drawable.tasks_switch_on else R.drawable.tasks_switch_off)
        b.editHasAmount.contentDescription = getString(R.string.tasks_edit_has_amount)
        b.editHasAmount.isSelected = hasAmount
        b.editMoney.isVisible = hasAmount
        b.rowAmount.rowValue.text = t.amountPaisa?.let { MoneyFormat.money(it) } ?: none
        b.rowType.rowValue.setText(if (t.moneyIn) R.string.tasks_income else R.string.tasks_expense)
        // Names need the database
        val app = ctx.app
        viewLifecycleOwner.lifecycleScope.launch {
            val list = app.database.taskDao().observeAllLists().first().firstOrNull { it.id == t.listId }
            val category = t.categoryId?.let { app.database.categoryDao().get(it) }
            val account = t.accountId?.let { app.database.accountDao().get(it) }
            val person = t.personId?.let { app.database.personDao().get(it) }
            val binding = _b ?: return@launch
            binding.rowList.rowValue.text = list?.name ?: none
            binding.rowCategory.rowValue.text = category?.name ?: none
            binding.rowAccount.rowValue.text = account?.name ?: none
            binding.rowPerson.rowValue.text = person?.name ?: none
        }
    }

    /** Subtasks card: TaskRows drawn as plain rows (the card already says they're subtasks). */
    private fun drawSubtasks(subtasks: List<Task>) {
        val binding = _b ?: return
        binding.editSubtasks.removeAllViews()
        binding.editSubtasks.isVisible = subtasks.isNotEmpty()
        val today = LocalDate.now()
        subtasks.forEach { sub ->
            val meta = when {
                sub.completedAt != null -> getString(R.string.tasks_done)
                sub.dueDate == null -> ""
                sub.dueDate == today -> getString(R.string.tasks_today)
                sub.dueDate == today.plusDays(1) -> getString(R.string.day_tomorrow)
                else -> DateText.shortOrLong(sub.dueDate)
            }
            val row = TaskRows.create(layoutInflater, binding.editSubtasks, sub.copy(parentId = null), meta,
                metaIsError = sub.completedAt == null && sub.dueDate != null && sub.dueDate < today, hidden = false, showStar = false) {
                viewLifecycleOwner.lifecycleScope.launch { requireContext().app.taskRepository.setDone(sub, sub.completedAt == null) }
            }
            binding.editSubtasks.addView(row)
        }
    }

    private fun addSubtask() {
        val parent = original ?: return
        TaskPickers.textInput(this, getString(R.string.tasks_edit_new_subtask), getString(R.string.tasks_qa_field_title), "",
            getString(R.string.tasks_qa_save)) { title ->
            val repo = requireContext().app.taskRepository
            viewLifecycleOwner.lifecycleScope.launch {
                val count = repo.allTasks.first().count { it.parentId == parent.id }
                repo.addTask(Task(listId = draft?.listId ?: parent.listId, parentId = parent.id, title = title, sortOrder = count))
            }
        }
    }

    private fun save() {
        val t = draft ?: return
        val title = b.editTitle.text.toString().trim()
        if (title.isEmpty()) {
            b.editTitle.error = getString(R.string.tasks_qa_title_missing)
            return
        }
        if (hasAmount && t.amountPaisa == null) {
            EntryUi.snackbar(requireActivity(), getString(R.string.tasks_edit_amount_missing), onUndo = null)
            return
        }
        val saved = t.copy(title = title, notes = b.editNotes.text.toString().trim().take(200))
        val app = requireContext().app
        val moved = original?.listId != saved.listId
        viewLifecycleOwner.lifecycleScope.launch {
            app.taskRepository.updateTask(saved)
            if (moved) {
                val subs = app.taskRepository.allTasks.first().filter { it.parentId == saved.id }
                if (subs.isNotEmpty()) app.database.taskDao().updateAll(subs.map { it.copy(listId = saved.listId) })
            }
            findNavController().navigateUp()
        }
    }

    /** Deletes the task (its subtasks go with it). Undo puts both back with their old ids. */
    private fun delete() {
        val t = original ?: return
        val app = requireContext().app
        val activity = requireActivity()
        val message = getString(R.string.tasks_deleted, t.title)
        viewLifecycleOwner.lifecycleScope.launch {
            val subs = app.taskRepository.allTasks.first().filter { it.parentId == t.id }
            app.taskRepository.deleteTask(t)
            findNavController().navigateUp()
            TaskSnack.show(activity, message) {
                val dao = app.database.taskDao()
                dao.insert(t)
                subs.forEach { dao.insert(it) }
            }
        }
    }
}
