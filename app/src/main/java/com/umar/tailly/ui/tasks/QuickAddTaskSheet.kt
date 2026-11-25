package com.umar.tailly.ui.tasks

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.umar.tailly.R
import com.umar.tailly.notify.NotifyPermission
import com.umar.tailly.app
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.ReminderOption
import com.umar.tailly.data.local.Task
import com.umar.tailly.databinding.TasksQuickAddBinding
import com.umar.tailly.ui.common.Chips
import com.umar.tailly.ui.common.DateText
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.common.TaillySheet
import com.umar.tailly.ui.common.dp
import com.umar.tailly.ui.pickers.TaskPickers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Figma "Tasks · Quick add task" (213:7021) and "Smart add opens a task" (363:23810).
 * Args (nav_quick_add_task.xml): listId (-1 = first list), title (pre-filled), dueEpochDay (-1 = none).
 * Chips: due date, repeat, amount, reminder; white when set. Save adds the task and offers Undo.
 */
class QuickAddTaskSheet : TaillySheet() {

    private var _b: TasksQuickAddBinding? = null
    private val b get() = _b!!

    /** -2 = lists still loading, -1 = there are no lists. */
    private var listId = -2L
    private var due: LocalDate? = null
    private var repeat: Frequency? = null
    private var amountPaisa: Long? = null
    /** Money tasks: which account pays. null = the first account. */
    private var accountId: Long? = null
    private var accountName: String? = null
    private var reminder = ReminderOption.NONE
    private var starred = false
    private var saving = false

    override fun onCreateContent(inflater: LayoutInflater, container: ViewGroup): View =
        TasksQuickAddBinding.inflate(inflater, container, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val args = requireArguments()
        if (savedInstanceState == null) {
            args.getString("title")?.let { b.qaTitle.setText(it); b.qaTitle.setSelection(it.length) }
            args.getLong("dueEpochDay", -1L).takeIf { it >= 0 }?.let { due = LocalDate.ofEpochDay(it) }
        } else {
            due = savedInstanceState.getLong(KEY_DUE, -1L).takeIf { it >= 0 }?.let { LocalDate.ofEpochDay(it) }
            repeat = savedInstanceState.getString(KEY_REPEAT)?.let { Frequency.valueOf(it) }
            amountPaisa = savedInstanceState.getLong(KEY_AMOUNT, -1L).takeIf { it > 0 }
            accountId = savedInstanceState.getLong(KEY_ACCOUNT, -1L).takeIf { it > 0 }
            accountName = savedInstanceState.getString(KEY_ACCOUNT_NAME)
            reminder = ReminderOption.valueOf(savedInstanceState.getString(KEY_REMINDER, ReminderOption.NONE.name))
            starred = savedInstanceState.getBoolean(KEY_STAR)
        }

        // Header inset 16 with no side padding (the divider stops 16 from the edges), as in Figma.
        title = getString(R.string.tasks_qa_title)
        chrome.sheetHeader.updateLayoutParams<ViewGroup.MarginLayoutParams> { marginStart = dp(16); marginEnd = dp(16) }
        chrome.sheetHeader.updatePadding(left = 0, right = 0)
        chrome.sheetContent.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = 0 }
        padForNavBar(chrome.root)
        dialog?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        viewLifecycleOwner.lifecycleScope.launch {
            val lists = requireContext().app.taskRepository.lists.first()
            val wanted = args.getLong("listId", -1L)
            val list = lists.firstOrNull { it.id == wanted } ?: lists.firstOrNull()
            listId = list?.id ?: -1L
            description = list?.let { getString(R.string.tasks_qa_in_list, it.name) }
        }

        b.qaTitle.requestFocus()
        b.qaTitle.setOnEditorActionListener { _, _, _ -> save(); true }
        b.qaTitle.doAfterTextChanged { b.qaTitle.error = null }
        b.qaStar.setOnClickListener { starred = !starred; drawStar() }
        b.qaSave.setOnClickListener { save() }
        b.qaDetailsButton.setOnClickListener { save(openDetails = true) }
        drawChips()
        drawStar()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(KEY_DUE, due?.toEpochDay() ?: -1L)
        outState.putString(KEY_REPEAT, repeat?.name)
        outState.putLong(KEY_AMOUNT, amountPaisa ?: -1L)
        outState.putLong(KEY_ACCOUNT, accountId ?: -1L)
        outState.putString(KEY_ACCOUNT_NAME, accountName)
        outState.putString(KEY_REMINDER, reminder.name)
        outState.putBoolean(KEY_STAR, starred)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    private fun drawStar() {
        b.qaStar.setImageResource(if (starred) R.drawable.ic_star_fill else R.drawable.ic_star)
        b.qaStar.setColorFilter(requireContext().getColor(if (starred) R.color.text_brand else R.color.text_primary))
    }

    /** Figma "Details": Chip per field, 8 apart. Selected (white) once it has a value. */
    private fun drawChips() {
        val row = b.qaDetails
        row.removeAllViews()
        val ctx = requireContext()
        fun add(label: String, icon: Int, set: Boolean, onClick: () -> Unit) {
            row.addView(Chips.make(ctx, label, icon, set, onClick = onClick),
                android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { if (row.childCount > 0) marginStart = dp(8) })
        }
        add(due?.let { DateText.shortOrLong(it) } ?: getString(R.string.tasks_qa_due), R.drawable.ic_calendar_blank, due != null) {
            TaskPickers.date(this, due) { due = it; drawChips() }
        }
        add(repeat?.let { getString(TaskFormat.repeatLabel(it)) } ?: getString(R.string.tasks_qa_repeat), R.drawable.ic_repeat, repeat != null) {
            TaskPickers.repeat(this, repeat) { repeat = it; drawChips() }
        }
        add(amountPaisa?.let { MoneyFormat.money(it) } ?: getString(R.string.tasks_qa_amount), R.drawable.ic_money, amountPaisa != null) {
            TaskPickers.textInput(this, getString(R.string.tasks_qa_amount), getString(R.string.tasks_qa_amount),
                amountPaisa?.let { TaskFormat.plainAmount(it) }.orEmpty(), getString(R.string.picker_task_confirm), numeric = true) {
                amountPaisa = TaskFormat.parsePaisa(it)
                drawChips()
                // A bill is reminded on the day it's due, with no reminder picked: that needs the permission too
                if (amountPaisa != null) NotifyPermission.request(this)
            }
        }
        // A bill: which account it's paid from (Edit task could already change it; now Quick add can too)
        if (amountPaisa != null) {
            add(accountName ?: getString(R.string.tasks_qa_account), R.drawable.ic_wallet, accountId != null) { pickAccount() }
        }
        val reminderSet = reminder != ReminderOption.NONE
        add(if (reminderSet) getString(TaskPickers.reminderLabel(reminder)) else getString(R.string.tasks_qa_reminder), R.drawable.ic_bell, reminderSet) {
            TaskPickers.reminder(this, reminder) {
                reminder = it
                drawChips()
                // A reminder can only reach you if Android lets Tailly show notifications
                if (it != ReminderOption.NONE) NotifyPermission.request(this)
            }
        }
        b.qaHint.isVisible = amountPaisa != null
    }

    private fun pickAccount() {
        viewLifecycleOwner.lifecycleScope.launch {
            val accounts = requireContext().app.moneyRepository.activeAccounts.first()
            if (accounts.isEmpty()) return@launch
            TaskPickers.radio(this@QuickAddTaskSheet, getString(R.string.tasks_qa_account), accounts.map { it.name },
                accounts.indexOfFirst { it.id == accountId }) { i ->
                accountId = accounts[i].id
                accountName = accounts[i].name
                drawChips()
            }
        }
    }

    private fun save(openDetails: Boolean = false) {
        val text = b.qaTitle.text.toString().trim()
        if (text.isEmpty()) {
            b.qaTitle.error = getString(R.string.tasks_qa_title_missing)
            return
        }
        if (saving || listId == -2L) return
        if (listId < 0) {
            // No lists yet (all deleted or archived): make one first, then save into it.
            TaskPickers.textInput(this, getString(R.string.tasks_new_list_title), getString(R.string.tasks_list_name), "",
                getString(R.string.tasks_create_list)) { name ->
                val repo = requireContext().app.taskRepository
                viewLifecycleOwner.lifecycleScope.launch {
                    listId = repo.addList(name)
                    description = getString(R.string.tasks_qa_in_list, name)
                    save(openDetails)
                }
            }
            return
        }
        saving = true
        val app = requireContext().app
        val activity = requireActivity()
        val added = getString(R.string.tasks_added, text)
        lifecycleScope.launch {
            val all = app.taskRepository.allTasks.first()
            val accountId = if (amountPaisa != null) this@QuickAddTaskSheet.accountId ?: app.moneyRepository.activeAccounts.first().firstOrNull()?.id else null
            val task = Task(
                listId = listId,
                title = text,
                notes = b.qaNotes.text.toString().trim(),
                dueDate = due,
                reminder = reminder,
                isStarred = starred,
                sortOrder = (all.filter { it.listId == listId && it.parentId == null }.maxOfOrNull { it.sortOrder } ?: -1) + 1,
                amountPaisa = amountPaisa,
                accountId = accountId,
                repeat = repeat,
            )
            val id = app.taskRepository.addTask(task)
            if (openDetails) {
                // Opening a full screen from a dialog destination closes the sheet.
                com.umar.tailly.ui.common.Routes.editTask(this@QuickAddTaskSheet, id)
            } else {
                dismiss()
                TaskSnack.show(activity, added) { app.taskRepository.deleteTask(task.copy(id = id, title = text)) }
            }
        }
    }

    companion object {
        private const val KEY_DUE = "due"
        private const val KEY_REPEAT = "repeat"
        private const val KEY_AMOUNT = "amount"
        private const val KEY_ACCOUNT = "account"
        private const val KEY_ACCOUNT_NAME = "accountName"
        private const val KEY_REMINDER = "reminder"
        private const val KEY_STAR = "star"

    }
}

/** Bottom padding for the gesture bar inside a sheet (Figma "Home indicator"). */
internal fun padForNavBar(root: View) {
    val start = root.paddingBottom
    androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
        v.updatePadding(bottom = start + insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars()).bottom)
        insets
    }
}
