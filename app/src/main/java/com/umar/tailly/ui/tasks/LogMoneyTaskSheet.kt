package com.umar.tailly.ui.tasks

import com.umar.tailly.data.tasks.LogResult
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.updateLayoutParams
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.local.CategoryKind
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.Task
import com.umar.tailly.data.tasks.TaskRules
import com.umar.tailly.databinding.TasksLogMoneyBinding
import com.umar.tailly.ui.common.DateText
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.common.TaillySheet
import com.umar.tailly.ui.pickers.MoneyPickers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Figma "Tasks · Log money task (Internet bill ticked)" (180:2963), "Internet bill logged (moves to next month)" (284:18801)
 * and "Internet bill skipped this month" (300:19799).
 * Opened by TaskTick when a money task is ticked (arg taskId). Nothing is logged until "Log expense" is tapped.
 * Log: adds an Entry (EXPENSE, or INCOME when moneyIn) with the amount/account shown here and the task's category/person,
 * then ticks the task. Skip: ticks it without logging. Both offer Undo.
 */
class LogMoneyTaskSheet : TaillySheet() {

    private var _b: TasksLogMoneyBinding? = null
    private val b get() = _b!!

    private var task: Task? = null
    private var accountId: Long? = null
    private var accountName: String? = null
    private var categoryName: String? = null
    private var busy = false

    override fun onCreateContent(inflater: LayoutInflater, container: ViewGroup): View =
        TasksLogMoneyBinding.inflate(inflater, container, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // LogMoneySheet: header flush under the handle, fields start right under its divider.
        chrome.sheetHeader.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = 0 }
        chrome.sheetContent.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = 0 }
        padForNavBar(chrome.root)

        val taskId = requireArguments().getLong("taskId", -1L)
        val app = requireContext().app
        viewLifecycleOwner.lifecycleScope.launch {
            val t = app.taskRepository.get(taskId)
            // An old notification can still open this sheet after the bill was paid. Paid means: finished,
            // or (a repeating bill) already moved on from the due date that notification was about.
            val askedFor = requireArguments().getLong("dueDay", -1L)
            val movedOn = askedFor >= 0 && t?.dueDate?.toEpochDay() != askedFor
            if (t == null || t.completedAt != null || movedOn) {
                if (t != null) TaskSnack.show(requireActivity(), getString(R.string.tasks_already_logged, t.title))
                dismiss()
                return@launch
            }
            task = t
            if (savedInstanceState == null) {
                b.logAmount.setText(t.amountPaisa?.let { MoneyFormat.amount(it) }.orEmpty())
                accountId = t.accountId ?: app.moneyRepository.activeAccounts.first().firstOrNull()?.id
            } else {
                accountId = savedInstanceState.getLong(KEY_ACCOUNT, -1L).takeIf { it >= 0 }
            }
            accountName = accountId?.let { app.moneyRepository.account(it)?.name }
            categoryName = t.categoryId?.let { app.moneyRepository.category(it)?.name }
            b.logConfirm.setText(if (t.moneyIn) R.string.tasks_log_income else R.string.tasks_log_expense)
            drawHeader()
            drawAccount()
        }

        b.logAmount.doAfterTextChanged { b.logAmount.error = null; drawHeader() }
        b.logAccount.setOnClickListener {
            MoneyPickers.account(this, accountId) { id ->
                accountId = id
                viewLifecycleOwner.lifecycleScope.launch {
                    accountName = app.moneyRepository.account(id)?.name
                    drawHeader(); drawAccount()
                }
            }
        }
        b.logConfirm.setOnClickListener { log() }
        b.logSkip.setOnClickListener { skip() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(KEY_ACCOUNT, accountId ?: -1L)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    /** "Log PKR 3,200 from JazzCash?" / "Internet bill · Bills · repeats monthly". */
    private fun drawHeader() {
        val t = task ?: return
        val amount = TaskFormat.parsePaisa(b.logAmount.text.toString()) ?: t.amountPaisa ?: 0L
        val pkr = MoneyFormat.money(amount)
        title = when {
            accountName == null -> getString(R.string.tasks_log_title_no_account, pkr)
            t.moneyIn -> getString(R.string.tasks_log_title_in, pkr, accountName)
            else -> getString(R.string.tasks_log_title_out, pkr, accountName)
        }
        val parts = listOfNotNull(
            t.title,
            categoryName,
            when (t.repeat) {
                Frequency.MONTHLY -> getString(R.string.tasks_log_repeats_monthly)
                Frequency.WEEKLY -> getString(R.string.tasks_log_repeats_weekly)
                Frequency.DAILY -> getString(R.string.tasks_log_repeats_daily)
                Frequency.YEARLY -> getString(R.string.tasks_log_repeats_yearly)
                null -> null
            },
        )
        description = parts.joinToString(getString(R.string.dot_separator))
    }

    private fun drawAccount() {
        b.logAccountName.text = accountName ?: getString(R.string.tasks_log_choose_account)
        b.logAccountName.setTextColor(requireContext().getColor(if (accountName == null) R.color.text_tertiary else R.color.text_primary))
    }

    private fun log() {
        val t = task ?: return
        val amount = TaskFormat.parsePaisa(b.logAmount.text.toString())
        if (amount == null) {
            b.logAmount.error = getString(R.string.tasks_log_amount_invalid)
            return
        }
        val account = accountId
        if (account == null) {
            MoneyPickers.account(this, null) { id ->
                accountId = id
                viewLifecycleOwner.lifecycleScope.launch { accountName = requireContext().app.moneyRepository.account(id)?.name; drawHeader(); drawAccount(); log() }
            }
            return
        }
        val kind = if (t.moneyIn) CategoryKind.INCOME else CategoryKind.EXPENSE
        val category = t.categoryId
        if (category == null) {
            // Income and expenses need a category: ask once (the choice is only used for this entry).
            MoneyPickers.category(this, kind, null) { id -> logWith(t, amount, account, id) }
            return
        }
        logWith(t, amount, account, category)
    }

    private fun logWith(t: Task, amount: Long, account: Long, category: Long) {
        if (busy) return
        busy = true
        val app = requireContext().app
        val activity = requireActivity()
        val entry = Entry(
            type = if (t.moneyIn) EntryType.INCOME else EntryType.EXPENSE,
            amountPaisa = amount,
            date = LocalDate.now(),
            accountId = account,
            categoryId = category,
            personId = t.personId,
            title = t.title,
        )
        val message = TaskRules.nextDue(t)?.let { getString(R.string.tasks_logged_next, t.title, DateText.shortOrLong(it)) }
            ?: getString(R.string.tasks_logged, t.title)
        val failed = getString(R.string.tasks_log_failed)
        val alreadyLogged = getString(R.string.tasks_already_logged, t.title)
        lifecycleScope.launch {
            // The expense and moving the bill on are one step in the repository: both happen, or neither
            val result = try {
                app.taskRepository.logMoneyTask(t, entry)
            } catch (e: Exception) {
                busy = false
                TaskSnack.show(activity, failed)
                return@launch
            }
            dismissAllowingStateLoss()
            when (result) {
                is LogResult.Logged -> TaskSnack.show(activity, message) { app.taskRepository.undoLog(result) }
                // It was ticked somewhere else while this sheet was open: don't log it a second time
                LogResult.AlreadyDone -> TaskSnack.show(activity, alreadyLogged)
            }
        }
    }

    private fun skip() {
        val t = task ?: return
        if (busy) return
        busy = true
        val app = requireContext().app
        val activity = requireActivity()
        val message = TaskRules.nextDue(t)?.let { getString(R.string.tasks_skipped_next, t.title, DateText.shortOrLong(it)) }
            ?: getString(R.string.tasks_skipped, t.title)
        lifecycleScope.launch {
            // Skipped: it moves to its next date, but this month doesn't count it as paid
            val before = app.taskRepository.tick(t, paid = false)
            dismissAllowingStateLoss()
            TaskSnack.show(activity, message) { app.taskRepository.restore(before) }
        }
    }

    companion object {
        private const val KEY_ACCOUNT = "account"
    }
}
