package com.umar.tailly.ui.entry

import com.umar.tailly.ui.common.TaillySnackbar
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.local.CategoryKind
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.isRepayment
import com.umar.tailly.databinding.EntrySheetAddBinding
import com.umar.tailly.ui.common.AmountKeypad
import com.umar.tailly.ui.common.Chips
import com.umar.tailly.ui.common.DateText
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.common.TaillySheet
import com.umar.tailly.ui.common.dp
import com.umar.tailly.ui.pickers.MoneyPickers
import com.umar.tailly.ui.pickers.TaskPickers
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Figma AddEntrySheet (189:5022) and "7 · Add entry": Expense, Income, Transfer and the four people types,
 * quick sums, no amount yet, below zero warning, from voice, missing spend, installment plan.
 * With an entryId it's the Edit sheet (241:7913), pre-filled, "Save changes".
 *
 * This class only draws. The form and the data live in [AddEntryViewModel], the decisions in [AddEntryRules].
 * The sheet inflates, shows the state, forwards taps to the ViewModel, opens pickers and shows snackbars.
 */
class AddEntrySheet : TaillySheet() {

    private var _b: EntrySheetAddBinding? = null
    private val b get() = _b!!
    private var pad: AmountKeypad? = null

    /** Segment the pill is on (render() runs on every key press; only a change moves it). */
    private var shownSegment = -1

    private val viewModel: AddEntryViewModel by viewModels {
        viewModelFactory { initializer { AddEntryViewModel(requireContext().app, createSavedStateHandle(), argsFromBundle()) } }
    }

    /** The navigation arguments as plain values for the ViewModel. */
    private fun argsFromBundle(): AddEntryArgs {
        val a = arguments
        fun id(key: String) = a?.getLong(key, -1L)?.takeIf { it > 0 }
        val fromBalanceCheck = a?.getBoolean("fromBalanceCheck") == true
        return AddEntryArgs(
            type = a?.getString("type")?.let { runCatching { EntryType.valueOf(it) }.getOrNull() } ?: EntryType.EXPENSE,
            entryId = id("entryId"),
            categoryId = id("categoryId"),
            accountId = id("accountId"),
            personId = id("personId"),
            amountPaisa = id("amountPaisa"),
            title = a?.getString("title"),
            taskId = id("taskId"),
            fromVoice = a?.getBoolean("fromVoice") == true,
            fromBalanceCheck = fromBalanceCheck,
            balanceCheckNote = if (fromBalanceCheck) getString(R.string.entry_note_balance_check) else "",
        )
    }

    override fun onCreateContent(inflater: LayoutInflater, container: ViewGroup): View {
        // Views built ahead of time while the app was idle (EntrySheetPrewarm), or built now if none are ready
        val ready = EntrySheetPrewarm.take(activity)
        val v = (if (ready != null) EntrySheetAddBinding.bind(ready) else EntrySheetAddBinding.inflate(inflater, container, false)).also { _b = it }.root
        // Shorter phones (e.g. 720×1600 at 360dp wide, with a 3-button bar): the keys and side keys are 48
        // tall instead of 56, so the sheet fits and Save stays on screen
        // (Not with large system text: two lines of big text need the full 56dp, or the side keys clip it)
        if (resources.configuration.screenHeightDp < COMPACT_HEIGHT_DP && resources.configuration.fontScale <= 1.1f) compactKeys(v)
        // ...and if it still doesn't fit (People with installments, large text), it scrolls instead of
        // cutting off the keypad and Save
        return androidx.core.widget.NestedScrollView(v.context).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            addView(v, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    /** Every 56dp-tall key, key row, side key and the Save button becomes 48dp. */
    private fun compactKeys(root: View) {
        val tall = root.dp(56)
        val short = root.dp(48)
        fun walk(view: View) {
            view.layoutParams?.let { if (it.height == tall) it.height = short }
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(b.keypad.root)
        // Side keys: two lines (label, value) need the height, so less padding above and below (8 clipped the "y")
        listOf(b.keypad.field1, b.keypad.field2, b.keypad.field3, b.keypad.field4).forEach { f ->
            f.root.setPadding(f.root.paddingLeft, root.dp(3), f.root.paddingRight, root.dp(3))
            f.fieldValue.maxLines = 1
        }
        // A little less space around the operators row and above the keys
        b.keypad.operators.layoutParams.height = root.dp(32)
        (b.keypad.root.layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin = root.dp(8)
    }

    override fun onStart() {
        super.onStart()
        // Compact header too (24 → 14 above and below the title) so Save fits on short phones
        if (resources.configuration.screenHeightDp < COMPACT_HEIGHT_DP) {
            chrome.sheetHeader.setPadding(chrome.sheetHeader.paddingLeft, dp(14), chrome.sheetHeader.paddingRight, dp(14))
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val args = viewModel.args
        title = getString(
            when {
                args.fromVoice -> R.string.entry_new_from_voice
                args.fromBalanceCheck -> R.string.entry_missing_spend
                args.entryId != null -> R.string.entry_edit_title
                else -> R.string.entry_new
            },
        )
        // The keypad is a view: it starts from the amount the ViewModel knows (typed before a rotation), else the one
        // from the arguments, and tells the ViewModel on every change. Save and the helper line depend on it, so they
        // are redrawn too. (Same as before: no amount typed means the one from the arguments.)
        pad = AmountKeypad(b.keypad, b.amount, viewModel.state.value.form.amountPaisa ?: args.amountPaisa) { paisa ->
            val pad = pad
            if (pad != null) {
                viewModel.setAmount(paisa, pad.isTooLarge)
                renderAmountParts(viewModel.state.value)
            }
        }

        // The keypad's first refresh ran before `pad` was set, so tell the ViewModel what the keypad really holds now
        // (a new keypad starts empty: an old "too large" must not survive a rotation)
        pad?.let { viewModel.setAmount(it.paisa, it.isTooLarge) }

        ViewCompat.setOnApplyWindowInsetsListener(b.bottomSpace) { v, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            v.updateLayoutParams { height = maxOf(v.dp(32), bottom + v.dp(8)) }
            insets
        }

        b.segExpense.setOnClickListener { viewModel.switchType(EntryType.EXPENSE) }
        b.segIncome.setOnClickListener { viewModel.switchType(EntryType.INCOME) }
        b.segTransfer.setOnClickListener { viewModel.switchType(EntryType.TRANSFER) }
        b.segPeople.setOnClickListener {
            val form = viewModel.state.value.form
            if (!EntryLogic.isPeople(form.type)) viewModel.switchType(form.lastPeopleType)
        }
        b.person.root.setOnClickListener { if (viewModel.state.value.data.editing == null) pickPerson(allowNone = false) }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect { s ->
                    if (s.entryMissing) { dismissAllowingStateLoss(); return@collect }
                    // An edit's amount arrives with the loaded entry: put it on the keypad (only when it differs)
                    pad?.let { if (it.paisa != s.form.amountPaisa) it.setAmount(s.form.amountPaisa) }
                    render(s)
                }
            }
        }
        render(viewModel.state.value)
    }

    // ─────────────────────────────── Drawing ───────────────────────────────

    private fun render(s: AddEntryState) {
        val binding = _b ?: return
        val pad = pad ?: return
        val ctx = requireContext()
        val type = s.form.type
        val people = EntryLogic.isPeople(type)

        // Segments
        val segIndex = when {
            people -> 3
            type == EntryType.INCOME -> 1
            type == EntryType.TRANSFER -> 2
            else -> 0
        }
        if (segIndex != shownSegment) {
            shownSegment = segIndex
            com.umar.tailly.ui.common.Segments.select(listOf(binding.segExpense, binding.segIncome, binding.segTransfer, binding.segPeople), segIndex)
        }

        // I lent · I borrowed · I got back · I paid back
        binding.peopleTypesScroll.isVisible = people
        binding.peopleTypes.removeAllViews()
        if (people) {
            listOf(
                EntryType.LENT to R.string.entry_i_lent, EntryType.BORROWED to R.string.entry_i_borrowed,
                EntryType.GOT_BACK to R.string.entry_i_got_back, EntryType.PAID_BACK to R.string.entry_i_paid_back,
            ).forEachIndexed { i, (t, label) ->
                binding.peopleTypes.addView(EntryUi.smallChip(ctx, getString(label), t == type, i == 0) { viewModel.switchType(t) })
            }
        }

        renderDetails(s)
        renderFields(s)

        // Save
        pad.setSave(getString(saveLabel(s))) { save() }
        renderAmountParts(s)
    }

    /** The two things that depend on the typed amount: the helper line and whether Save is enabled. */
    private fun renderAmountParts(s: AddEntryState) {
        val binding = _b ?: return
        val pad = pad ?: return
        val ctx = requireContext()
        val helper = AddEntryRules.helper(s.form, s.data, viewModel.args.fromBalanceCheck, getString(EntryActions.typeLabel(s.form.type)))
        val (text, warn) = format(helper)
        pad.helper = text
        binding.amount.amountHelper.setTextColor(ContextCompat.getColor(ctx, if (warn) R.color.entry_status_warning_text else R.color.text_secondary))
        pad.setSaveEnabled(AddEntryRules.canSave(s.form, s.data))
    }

    private fun renderDetails(s: AddEntryState) {
        val ctx = requireContext()
        val form = s.form
        val type = form.type
        val people = EntryLogic.isPeople(type)
        b.detailsLabel.isVisible = !people
        b.categoryScroll.isVisible = type == EntryType.EXPENSE || type == EntryType.INCOME
        b.detailsNote.isVisible = type == EntryType.TRANSFER
        b.person.root.isVisible = people
        b.planChips.isVisible = type == EntryType.LENT || type == EntryType.BORROWED
        b.repayNote.isVisible = type.isRepayment
        b.detailsNote.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = ctx.dp(8) }

        when (type) {
            EntryType.EXPENSE, EntryType.INCOME -> {
                // Which card or bank the money leaves (expense) or goes into (income)
                b.detailsLabel.setText(if (type == EntryType.INCOME) R.string.entry_into_account else R.string.entry_from_account)
                drawAccountChips(s)
            }
            EntryType.TRANSFER -> {
                b.detailsLabel.setText(R.string.entry_transfer_label)
                b.detailsNote.setText(R.string.entry_transfer_note)
            }
            else -> {
                val person = s.data.people.firstOrNull { it.id == form.personId }
                val theirs = AddEntryRules.personDebts(form, s.data)
                EntryUi.bindPerson(b.person, person, theirs, AddEntryRules.debtInFocus(form, s.data), viewModel.today)
                if (b.planChips.isVisible) {
                    b.planChips.removeAllViews()
                    b.planChips.addView(EntryUi.smallChip(ctx, getString(R.string.entry_one_time), !form.installments, true) { viewModel.setInstallments(false) })
                    // A saved loan can't become installments: the ViewModel ignores this tap when editing
                    b.planChips.addView(EntryUi.smallChip(ctx, getString(R.string.entry_installments), form.installments, false) { viewModel.setInstallments(true) })
                }
                b.repayNote.setText(if (type == EntryType.GOT_BACK) R.string.entry_got_back_note else R.string.entry_paid_back_note)
            }
        }
    }

    /**
     * The cards and banks, as chips, in the same order as Home's card stack: tap the one the money comes
     * out of (expense) or goes into (income). Replaces the category chips: categories are picked with the
     * Quick add tiles on Home.
     */
    private fun drawAccountChips(s: AddEntryState) {
        val ctx = requireContext()
        b.categoryChips.removeAllViews()
        com.umar.tailly.ui.common.AccountCards.order(s.data.balances, null).forEachIndexed { i, ab ->
            val a = ab.account
            b.categoryChips.addView(
                Chips.make(ctx, a.name, null, a.id == s.form.accountId, com.umar.tailly.ui.cards.CardsText.iconDrawable(ctx, a)) {
                    viewModel.selectAccount(a.id)
                },
                Chips.rowParams(ctx, i == 0),
            )
        }
        // Keep the chosen card in view (e.g. the 5th account, chosen from the Account key)
        val chosen = (0 until b.categoryChips.childCount).map { b.categoryChips.getChildAt(it) }.firstOrNull { it.isSelected }
        if (chosen != null) b.categoryScroll.post { b.categoryScroll.smoothScrollTo((chosen.left - ctx.dp(16)).coerceAtLeast(0), 0) }
    }

    private fun renderFields(s: AddEntryState) {
        val pad = pad ?: return
        EntryLogic.fields(s.form.type, s.form.installments).forEachIndexed { i, key ->
            val (label, value) = fieldText(key, s)
            pad.field(i, getString(label), value) { onField(key) }
        }
    }

    private fun fieldText(key: FieldKey, s: AddEntryState): Pair<Int, String> {
        val none = getString(R.string.entry_value_none)
        val form = s.form
        val data = s.data
        val today = viewModel.today
        return when (key) {
            FieldKey.ACCOUNT -> R.string.entry_field_account to (AddEntryRules.accountName(data, form.accountId) ?: getString(R.string.entry_value_choose))
            // Expense and income pick the account with the chips above, so this key holds the category
            FieldKey.CATEGORY -> R.string.entry_field_category to (AddEntryRules.categoryName(form, data) ?: getString(R.string.entry_value_choose))
            FieldKey.FROM -> R.string.entry_field_from to (AddEntryRules.accountName(data, form.accountId) ?: getString(R.string.entry_value_choose))
            FieldKey.TO -> R.string.entry_field_to to (AddEntryRules.accountName(data, form.toAccountId) ?: getString(R.string.entry_value_choose))
            FieldKey.DATE -> R.string.entry_field_date to DateText.dayLabel(requireContext(), form.date, today)
            FieldKey.PERSON -> R.string.entry_field_person to (data.people.firstOrNull { it.id == form.personId }?.name ?: none)
            FieldKey.PAYER -> R.string.entry_field_payer to (data.people.firstOrNull { it.id == form.personId }?.name ?: none)
            FieldKey.NOTE -> R.string.entry_field_note to form.note.ifBlank { getString(R.string.entry_value_add) }
            FieldKey.DUE -> R.string.entry_field_due to (form.dueDate?.let { DateText.dayLabel(requireContext(), it, today) } ?: none)
            FieldKey.FIRST_DUE -> R.string.entry_field_first_due to DateText.dayLabel(requireContext(), form.firstDue, today)
            FieldKey.PLAN -> R.string.entry_field_plan to getString(
                if (form.plan.frequency == Frequency.WEEKLY) R.string.entry_value_plan_weekly else R.string.entry_value_plan_monthly, form.plan.count,
            )
            FieldKey.APPLIES_TO -> R.string.entry_field_applies_to to (
                AddEntryRules.repayTarget(form, data)?.let { d -> EntryLogic.appliesToInstallment(d)?.let { getString(R.string.entry_value_installment, it) } ?: getString(R.string.entry_value_one_time_debt) }
                    ?: none
                )
        }
    }

    /** A short note that the other side of a transfer was switched ("From is now JazzCash"). */
    private fun showSwapNotice(notice: SwapNotice?) {
        notice ?: return
        val message = if (notice.side == AddEntryRules.MovedSide.TO) R.string.entry_to_changed else R.string.entry_from_changed
        android.widget.Toast.makeText(requireContext(), getString(message, notice.accountName), android.widget.Toast.LENGTH_SHORT).show()
    }

    // ─────────────────────────────── Taps that open a picker ───────────────────────────────

    private fun onField(key: FieldKey) {
        val s = viewModel.state.value
        val form = s.form
        when (key) {
            FieldKey.CATEGORY -> {
                val income = form.type == EntryType.INCOME
                MoneyPickers.category(this, if (income) CategoryKind.INCOME else CategoryKind.EXPENSE,
                    if (income) form.incomeCategoryId else form.expenseCategoryId) { id -> viewModel.pickCategory(income, id) }
            }
            FieldKey.ACCOUNT, FieldKey.FROM -> MoneyPickers.account(this, form.accountId, getString(if (key == FieldKey.FROM) R.string.entry_field_from else R.string.picker_account)) { id ->
                // Money can't move to the account it leaves: the ViewModel says which side moved
                showSwapNotice(viewModel.pickAccount(id))
            }
            FieldKey.TO -> MoneyPickers.account(this, form.toAccountId, getString(R.string.entry_field_to)) { id ->
                showSwapNotice(viewModel.pickToAccount(id))
            }
            FieldKey.DATE -> TaskPickers.date(this, form.date, allowNone = false, latest = viewModel.today, title = getString(R.string.entry_field_date)) { d -> if (d != null) viewModel.setDate(d) }
            FieldKey.PERSON, FieldKey.PAYER -> pickPerson(allowNone = true)
            FieldKey.NOTE -> TextPickerSheet().apply {
                sheetTitle = this@AddEntrySheet.getString(R.string.entry_field_note)
                hint = this@AddEntrySheet.getString(R.string.picker_note_hint)
                initial = form.note
                onDone = { text -> viewModel.setNote(text) }
            }.showOn(this, "note")
            FieldKey.DUE -> TaskPickers.date(this, form.dueDate, allowNone = true) { d -> viewModel.setDueDate(d) }
            FieldKey.FIRST_DUE -> TaskPickers.date(this, form.firstDue, allowNone = false) { d -> if (d != null) viewModel.setFirstDue(d) }
            FieldKey.PLAN -> {
                val amount = form.amountPaisa ?: 0L
                val current = MoneyPickers.plan(amount, form.plan.count, form.firstDue, form.plan.frequency)
                MoneyPickers.installmentPlan(this, amount, current) { picked ->
                    if (picked.isNotEmpty()) viewModel.setPlan(PlanSpec(picked.size, MoneyPickers.frequencyOf(picked)), picked.first().dueDate)
                }
            }
            FieldKey.APPLIES_TO -> pickDebt()
        }
    }

    private fun pickPerson(allowNone: Boolean) {
        MoneyPickers.person(this, viewModel.state.value.form.personId, allowNone) { id -> viewModel.pickPerson(id) }
    }

    private fun pickDebt() {
        val s = viewModel.state.value
        if (s.data.editing != null) return
        val open = EntryLogic.openDebts(s.form.type, AddEntryRules.personDebts(s.form, s.data))
        if (open.isEmpty()) return
        RadioPickerSheet().apply {
            sheetTitle = this@AddEntrySheet.getString(R.string.picker_applies_to)
            labels = open.map { d ->
                this@AddEntrySheet.getString(R.string.picker_debt_option, MoneyFormat.money(d.outstandingPaisa), DateText.short(d.details.debt.startDate))
            }
            selected = open.indexOfFirst { it.details.debt.id == AddEntryRules.repayTarget(s.form, s.data)?.details?.debt?.id }
            onPick = { i -> viewModel.pickDebt(open[i].details.debt.id) }
        }.showOn(this, "pickDebt")
    }

    // ─────────────────────────────── Helper text ───────────────────────────────

    /** The helper as text, and whether it is a warning (warning colour). */
    private fun format(h: Helper?): Pair<String?, Boolean> = when (h) {
        null -> null to false
        Helper.NoAmount -> getString(R.string.entry_helper_no_amount) to false
        Helper.TooLarge -> getString(R.string.entry_helper_too_large) to true
        Helper.AmountLocked -> getString(R.string.entry_helper_amount_locked) to true
        is Helper.Editing -> getString(R.string.entry_helper_editing, h.title, h.account) to false
        is Helper.BelowZero -> getString(R.string.entry_helper_below_zero, h.account, MoneyFormat.signedMoney(h.balanceAfter)) to true
        is Helper.MatchesBank -> getString(R.string.entry_helper_matches_bank, h.account, MoneyFormat.money(h.balanceAfter)) to false
        is Helper.LeftAfter -> getString(R.string.entry_helper_left, h.account, MoneyFormat.money(h.balanceAfter)) to false
        is Helper.IncomeAfter -> getString(R.string.entry_helper_income, h.account, MoneyFormat.money(h.balanceAfter)) to false
        is Helper.TransferHas -> getString(R.string.entry_helper_transfer, h.account, MoneyFormat.money(h.balance)) to false
        is Helper.TooMuch -> getString(R.string.entry_helper_too_much, MoneyFormat.money(h.outstandingPaisa)) to true
        is Helper.TooMuchTotal -> getString(R.string.entry_helper_too_much_total, MoneyFormat.money(h.outstandingPaisa)) to true
        is Helper.Installments -> getString(
            if (h.frequency == Frequency.WEEKLY) R.string.entry_helper_installments_weekly else R.string.entry_helper_installments_monthly,
            h.count, MoneyFormat.money(h.eachPaisa), DateText.short(h.firstDue),
        ).let { if (h.lastPaisa != h.eachPaisa) it + getString(R.string.entry_helper_installments_last, MoneyFormat.money(h.lastPaisa)) else it } to false
        is Helper.PersonNet -> {
            val where = getString(if (h.moneyIn) R.string.entry_helper_into else R.string.entry_helper_from, h.account)
            val owe = when {
                h.netAfter > 0 -> getString(R.string.entry_helper_will_owe_you, h.firstName, MoneyFormat.money(h.netAfter))
                h.netAfter < 0 -> getString(R.string.entry_helper_you_will_owe, h.firstName, MoneyFormat.money(abs(h.netAfter)))
                h.repayment && h.iWasOwed -> getString(R.string.entry_helper_clears_owes_you, h.firstName)
                h.repayment -> getString(R.string.entry_helper_clears_you_owe, h.firstName)
                else -> getString(R.string.entry_helper_even, h.firstName)
            }
            (where + getString(R.string.dot_separator) + owe) to false
        }
    }

    private fun saveLabel(s: AddEntryState): Int = when {
        s.data.editing != null -> R.string.entry_save_changes
        s.form.type == EntryType.EXPENSE -> R.string.entry_save_expense
        s.form.type == EntryType.INCOME -> R.string.entry_save_income
        s.form.type == EntryType.TRANSFER -> R.string.entry_save_transfer
        s.form.type == EntryType.LENT -> R.string.entry_save_loan
        s.form.type == EntryType.BORROWED -> R.string.entry_save_debt
        else -> R.string.entry_save_repayment
    }

    // ─────────────────────────────── Save ───────────────────────────────

    private fun save() {
        if (!viewModel.beginSave()) return
        val activity = requireActivity()
        val typeLabel = getString(EntryActions.typeLabel(viewModel.state.value.form.type))
        // Deliberately the ACTIVITY's scope, not the sheet's: the sheet closes right below, and the
        // "Saved / Undo" snackbar (and the Undo itself) must live on the screen underneath it.
        activity.lifecycleScope.launch { showSaveResult(activity, viewModel.save(typeLabel)) }
        dismissAllowingStateLoss()
    }

    /** Runs after the sheet is gone: use only [activity] here, never the sheet. */
    private fun showSaveResult(activity: FragmentActivity, result: SaveResult) {
        when (result) {
            is SaveResult.Updated -> {
                val anchor = activity.findViewById<View>(R.id.entryDetailActions)?.takeIf { it.isShown }
                TaillySnackbar.show(activity, activity.getString(R.string.entry_changes_saved), anchor) {
                    TaillySnackbar.runUndo(activity, result.undo)
                }
            }
            is SaveResult.Saved -> TaillySnackbar.show(activity, activity.getString(R.string.entry_saved, result.name)) {
                TaillySnackbar.runUndo(activity, result.undo)
            }
            SaveResult.SavedQuietly -> Unit
            is SaveResult.Failed -> TaillySnackbar.show(activity, EntryUi.errorText(activity, result.error), onUndo = null)
        }
    }

    /** A typed amount, or an edit that changed it, would be lost by closing. */
    override fun hasUnsavedInput(): Boolean = viewModel.hasUnsavedInput()

    override fun onDestroyView() {
        super.onDestroyView()
        // Get the next sheet ready while the app is idle again
        activity?.let { EntrySheetPrewarm.schedule(it) }
        pad = null
        _b = null
    }

    private companion object {
        /** Screens shorter than this (in dp, whole screen) get the 48dp keys. */
        const val COMPACT_HEIGHT_DP = 820
    }
}
