package com.umar.tailly.ui.entry

import androidx.room.withTransaction
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.umar.tailly.R
import com.umar.tailly.TaillyApp
import com.umar.tailly.app
import com.umar.tailly.data.local.Category
import com.umar.tailly.data.local.CategoryKind
import com.umar.tailly.data.local.DebtDirection
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.Person
import com.umar.tailly.data.local.isRepayment
import com.umar.tailly.data.money.AccountBalance
import com.umar.tailly.data.people.DebtMath
import com.umar.tailly.data.people.DebtSummary
import com.umar.tailly.data.people.PlannedInstallment
import com.umar.tailly.databinding.EntrySheetAddBinding
import com.umar.tailly.ui.common.AmountKeypad
import com.umar.tailly.ui.common.Chips
import com.umar.tailly.ui.common.DateText
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.common.Names
import com.umar.tailly.ui.common.TaillySheet
import com.umar.tailly.ui.common.dp
import com.umar.tailly.ui.pickers.MoneyPickers
import com.umar.tailly.ui.pickers.TaskPickers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.abs

/**
 * Figma AddEntrySheet (189:5022) and "7 · Add entry": Expense, Income, Transfer and the four people types,
 * quick sums, no amount yet, below zero warning, from voice, missing spend, installment plan.
 * With an entryId it's the Edit sheet (241:7913), pre-filled, "Save changes".
 */
class AddEntrySheet : TaillySheet() {

    private var _b: EntrySheetAddBinding? = null
    private val b get() = _b!!
    private var pad: AmountKeypad? = null

    private val today = LocalDate.now()

    // ── Form state ──
    private var type = EntryType.EXPENSE
    private var lastPeopleType = EntryType.LENT
    private var expenseCategoryId: Long? = null
    private var incomeCategoryId: Long? = null
    private var accountId: Long? = null
    private var toAccountId: Long? = null
    private var personId: Long? = null
    private var date: LocalDate = today
    private var noteText = ""
    private var installments = false
    private var dueDate: LocalDate? = null
    private var firstDue: LocalDate = today.plusMonths(1)
    private var plan = PlanSpec(3, Frequency.MONTHLY)
    private var chosenDebtId: Long? = null
    private var initialized = false

    // ── Data ──
    private var balances: List<AccountBalance> = emptyList()
    private var categories: Map<CategoryKind, List<Category>> = emptyMap()
    private var people: List<Person> = emptyList()
    private var debts: List<DebtSummary> = emptyList()
    private var editing: Entry? = null
    /** Set on the first Save tap so a quick double tap can't save the entry twice. */
    private var saving = false
    /** Segment the pill is on (render() runs on every key press; only a change moves it). */
    private var shownSegment = -1

    // ── Args ──
    private val argType get() = arguments?.getString("type")?.let { runCatching { EntryType.valueOf(it) }.getOrNull() } ?: EntryType.EXPENSE
    private fun argLong(key: String) = arguments?.getLong(key, -1L)?.takeIf { it > 0 }
    private val entryId get() = argLong("entryId")
    private val fromVoice get() = arguments?.getBoolean("fromVoice") == true
    private val fromBalanceCheck get() = arguments?.getBoolean("fromBalanceCheck") == true

    override fun onCreateContent(inflater: LayoutInflater, container: ViewGroup): View {
        // Views built ahead of time while the app was idle (EntrySheetPrewarm), or built now if none are ready
        val ready = EntrySheetPrewarm.take(activity)
        val v = (if (ready != null) EntrySheetAddBinding.bind(ready) else EntrySheetAddBinding.inflate(inflater, container, false)).also { _b = it }.root
        // Shorter phones (e.g. 720×1600 at 360dp wide, with a 3-button bar): the keys and side keys are 48
        // tall instead of 56, so the sheet fits and Save stays on screen
        if (resources.configuration.screenHeightDp < COMPACT_HEIGHT_DP) compactKeys(v)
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
        title = getString(
            when {
                fromVoice -> R.string.entry_new_from_voice
                fromBalanceCheck -> R.string.entry_missing_spend
                entryId != null -> R.string.entry_edit_title
                else -> R.string.entry_new
            },
        )
        // Kit workaround: view_amount_keypad.xml has mis-encoded − × ÷ labels.
        b.keypad.opMinus.text = "−"
        b.keypad.opTimes.text = "×"
        b.keypad.opDivide.text = "÷"

        restore(savedInstanceState)
        val startAmount = savedInstanceState?.getLong(S_AMOUNT, 0L)?.takeIf { it > 0 } ?: argLong("amountPaisa")
        pad = AmountKeypad(b.keypad, b.amount, startAmount) { if (pad != null) render() }

        ViewCompat.setOnApplyWindowInsetsListener(b.bottomSpace) { v, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            v.updateLayoutParams { height = maxOf(v.dp(32), bottom + v.dp(8)) }
            insets
        }

        b.segExpense.setOnClickListener { switchType(EntryType.EXPENSE) }
        b.segIncome.setOnClickListener { switchType(EntryType.INCOME) }
        b.segTransfer.setOnClickListener { switchType(EntryType.TRANSFER) }
        b.segPeople.setOnClickListener { if (!EntryLogic.isPeople(type)) switchType(lastPeopleType) }
        b.person.root.setOnClickListener { if (editing == null) pickPerson(allowNone = false) }

        val app = requireContext().app
        viewLifecycleOwner.lifecycleScope.launch {
            entryId?.let { id -> editing = app.database.entryDao().get(id) }
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    app.moneyRepository.allBalances,
                    app.moneyRepository.categories(CategoryKind.EXPENSE),
                    app.moneyRepository.categories(CategoryKind.INCOME),
                    app.peopleRepository.activePeople,
                    app.peopleRepository.allDebts(today),
                ) { all, exp, inc, ppl, dbt ->
                    // Active accounts, plus an archived one the edited entry already uses: never move an old entry
                    val e = editing
                    val bal = all.filter { !it.account.isArchived || (e != null && (it.account.id == e.accountId || it.account.id == e.toAccountId)) }
                    Data(bal, mapOf(CategoryKind.EXPENSE to exp, CategoryKind.INCOME to inc), ppl, dbt) }
                    .collect { d ->
                        balances = d.balances; categories = d.categories; people = d.people; debts = d.debts
                        if (!initialized) initDefaults()
                        render()
                    }
            }
        }
        render()
    }

    private data class Data(
        val balances: List<AccountBalance>,
        val categories: Map<CategoryKind, List<Category>>,
        val people: List<Person>,
        val debts: List<DebtSummary>,
    )

    /** First data: fill from the entry being edited, or from the arguments. */
    private fun initDefaults() {
        initialized = true
        val e = editing
        if (e != null) {
            type = e.type
            if (EntryLogic.isPeople(type)) lastPeopleType = type
            pad?.setAmount(e.amountPaisa)
            date = e.date
            accountId = e.accountId
            toAccountId = e.toAccountId
            personId = e.personId
            chosenDebtId = e.debtId
            // New income / expense / transfer entries keep the typed text as their name (title); debt entries as note
            noteText = if (EntryLogic.isPeople(e.type)) e.note else e.title.ifBlank { e.note }
            if (type == EntryType.INCOME) incomeCategoryId = e.categoryId else expenseCategoryId = e.categoryId
        } else {
            type = argType
            if (EntryLogic.isPeople(type)) lastPeopleType = type
            argLong("categoryId")?.let { id ->
                val inIncome = categories[CategoryKind.INCOME].orEmpty().any { it.id == id }
                if (inIncome) incomeCategoryId = id else expenseCategoryId = id
            }
            accountId = argLong("accountId")
            personId = argLong("personId")
            noteText = arguments?.getString("title")
                ?: if (fromBalanceCheck) getString(R.string.entry_note_balance_check) else ""
        }
        if (accountId == null || balances.none { it.account.id == accountId }) accountId = balances.firstOrNull()?.account?.id
        // No category chosen (opened from +, not from a Quick add tile): file it under "Other" ("Other income"),
        // since the sheet no longer asks for a category; the Quick add tiles on Home are where you pick one
        fun fallback(kind: CategoryKind) = categories[kind].orEmpty().let { all ->
            all.firstOrNull { it.name.startsWith("Other", ignoreCase = true) } ?: all.lastOrNull()
        }?.id
        if (expenseCategoryId == null) expenseCategoryId = fallback(CategoryKind.EXPENSE)
        if (incomeCategoryId == null) incomeCategoryId = fallback(CategoryKind.INCOME)
        ensureToAccount()
    }

    private fun ensureToAccount() {
        if (toAccountId == null || toAccountId == accountId || balances.none { it.account.id == toAccountId }) {
            toAccountId = balances.firstOrNull { it.account.id != accountId }?.account?.id
        }
    }

    private fun switchType(t: EntryType) {
        val e = editing
        if (e != null) {
            // An existing entry keeps its family: income / expense / transfer can swap, people types can't.
            val moneyFamily = listOf(EntryType.INCOME, EntryType.EXPENSE, EntryType.TRANSFER)
            if (e.type !in moneyFamily || t !in moneyFamily) return
        }
        type = t
        if (EntryLogic.isPeople(t)) lastPeopleType = t
        chosenDebtId = null
        render()
    }

    // ─────────────────────────────── Drawing ───────────────────────────────

    private fun render() {
        val binding = _b ?: return
        val pad = pad ?: return
        val ctx = requireContext()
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
                binding.peopleTypes.addView(EntryUi.smallChip(ctx, getString(label), t == type, i == 0) { if (editing == null) switchType(t) })
            }
        }

        renderDetails()
        renderFields()

        // Helper line
        val (helper, warn) = helperText()
        pad.helper = helper
        binding.amount.amountHelper.setTextColor(ContextCompat.getColor(ctx, if (warn) R.color.entry_status_warning_text else R.color.text_secondary))

        // Save
        pad.setSave(getString(saveLabel())) { save() }
        pad.setSaveEnabled(canSave())
    }

    private fun renderDetails() {
        val ctx = requireContext()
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
                drawAccountChips()
            }
            EntryType.TRANSFER -> {
                b.detailsLabel.setText(R.string.entry_transfer_label)
                b.detailsNote.setText(R.string.entry_transfer_note)
            }
            else -> {
                val person = people().firstOrNull { it.id == personId }
                val theirs = personDebts()
                // Editing a repayment that settled its loan: talk about what they still owe overall, not "Nothing owed"
                val focus = if (type.isRepayment) {
                    repayTarget()?.takeIf { !it.isSettled } ?: EntryLogic.debtInFocus(theirs)
                } else {
                    EntryLogic.debtInFocus(theirs)
                }
                EntryUi.bindPerson(b.person, person, theirs, focus, today)
                if (b.planChips.isVisible) {
                    b.planChips.removeAllViews()
                    b.planChips.addView(EntryUi.smallChip(ctx, getString(R.string.entry_one_time), !installments, true) { installments = false; render() })
                    b.planChips.addView(EntryUi.smallChip(ctx, getString(R.string.entry_installments), installments, false) {
                        if (editing == null) { installments = true; render() }
                    })
                }
                b.repayNote.setText(if (type == EntryType.GOT_BACK) R.string.entry_got_back_note else R.string.entry_paid_back_note)
            }
        }
    }

    private fun people() = people

    /**
     * The cards and banks, as chips, in the same order as Home's card stack: tap the one the money comes
     * out of (expense) or goes into (income). Replaces the category chips: categories are picked with the
     * Quick add tiles on Home.
     */
    private fun drawAccountChips() {
        val ctx = requireContext()
        b.categoryChips.removeAllViews()
        com.umar.tailly.ui.common.AccountCards.order(balances, null).forEachIndexed { i, ab ->
            val a = ab.account
            b.categoryChips.addView(
                Chips.make(ctx, a.name, null, a.id == accountId, com.umar.tailly.ui.cards.CardsText.iconDrawable(ctx, a)) {
                    if (accountId != a.id) { accountId = a.id; render() }
                },
                Chips.rowParams(ctx, i == 0),
            )
        }
        // Keep the chosen card in view (e.g. the 5th account, chosen from the Account key)
        val chosen = (0 until b.categoryChips.childCount).map { b.categoryChips.getChildAt(it) }.firstOrNull { it.isSelected }
        if (chosen != null) b.categoryScroll.post { b.categoryScroll.smoothScrollTo((chosen.left - ctx.dp(16)).coerceAtLeast(0), 0) }
    }

    private fun accountName(id: Long?) = balances.firstOrNull { it.account.id == id }?.account?.name
    private fun balanceOf(id: Long?) = balances.firstOrNull { it.account.id == id }?.balancePaisa

    private fun personDebts() = debts.filter { it.details.debt.personId == personId }

    /** The debt a repayment goes to: the one picked in "Applies to", else the oldest open one. */
    /** Everything this person still owes (or I owe them) in the repayment's direction. */
    private fun openTotal(): Long = EntryLogic.openDebts(type, personDebts()).sumOf { it.outstandingPaisa }

    /** The most an edited repayment can be: what its loan still needs plus the repayment itself. */
    private fun editLimit(e: Entry): Long =
        debts.firstOrNull { it.details.debt.id == e.debtId }?.let { it.outstandingPaisa + e.amountPaisa } ?: Long.MAX_VALUE

    private fun repayTarget(): DebtSummary? {
        val theirs = personDebts()
        chosenDebtId?.let { id -> theirs.firstOrNull { it.details.debt.id == id }?.let { return it } }
        return EntryLogic.repaymentTarget(type, theirs)
    }

    private fun renderFields() {
        val pad = pad ?: return
        EntryLogic.fields(type, installments).forEachIndexed { i, key ->
            val (label, value) = fieldText(key)
            pad.field(i, getString(label), value) { onField(key) }
        }
    }

    private fun fieldText(key: FieldKey): Pair<Int, String> {
        val none = getString(R.string.entry_value_none)
        return when (key) {
            FieldKey.ACCOUNT -> R.string.entry_field_account to (accountName(accountId) ?: getString(R.string.entry_value_choose))
            // Expense and income pick the account with the chips above, so this key holds the category
            FieldKey.CATEGORY -> R.string.entry_field_category to (categoryName() ?: getString(R.string.entry_value_choose))
            FieldKey.FROM -> R.string.entry_field_from to (accountName(accountId) ?: getString(R.string.entry_value_choose))
            FieldKey.TO -> R.string.entry_field_to to (accountName(toAccountId) ?: getString(R.string.entry_value_choose))
            FieldKey.DATE -> R.string.entry_field_date to DateText.dayLabel(requireContext(), date, today)
            FieldKey.PERSON -> R.string.entry_field_person to (people.firstOrNull { it.id == personId }?.name ?: none)
            FieldKey.PAYER -> R.string.entry_field_payer to (people.firstOrNull { it.id == personId }?.name ?: none)
            FieldKey.NOTE -> R.string.entry_field_note to noteText.ifBlank { getString(R.string.entry_value_add) }
            FieldKey.DUE -> R.string.entry_field_due to (dueDate?.let { DateText.dayLabel(requireContext(), it, today) } ?: none)
            FieldKey.FIRST_DUE -> R.string.entry_field_first_due to DateText.dayLabel(requireContext(), firstDue, today)
            FieldKey.PLAN -> R.string.entry_field_plan to getString(
                if (plan.frequency == Frequency.WEEKLY) R.string.entry_value_plan_weekly else R.string.entry_value_plan_monthly, plan.count,
            )
            FieldKey.APPLIES_TO -> R.string.entry_field_applies_to to (
                repayTarget()?.let { d -> EntryLogic.appliesToInstallment(d)?.let { getString(R.string.entry_value_installment, it) } ?: getString(R.string.entry_value_one_time_debt) }
                    ?: none
                )
        }
    }

    /** A short note that the other side of a transfer was switched ("From is now JazzCash"). */
    private fun swapped(message: Int, accountId: Long) {
        val name = balances.firstOrNull { it.account.id == accountId }?.account?.name ?: return
        android.widget.Toast.makeText(requireContext(), getString(message, name), android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun onField(key: FieldKey) {
        when (key) {
            FieldKey.CATEGORY -> {
                val income = type == EntryType.INCOME
                MoneyPickers.category(this, if (income) CategoryKind.INCOME else CategoryKind.EXPENSE,
                    if (income) incomeCategoryId else expenseCategoryId) { id ->
                    if (income) incomeCategoryId = id else expenseCategoryId = id
                    render()
                }
            }
            FieldKey.ACCOUNT, FieldKey.FROM -> MoneyPickers.account(this, accountId, getString(if (key == FieldKey.FROM) R.string.entry_field_from else R.string.picker_account)) { id ->
                accountId = id
                val clash = type == EntryType.TRANSFER && toAccountId == id
                if (clash) toAccountId = null
                ensureToAccount(); render()
                // Money can't move to the account it leaves: say which one "To" became
                if (clash) toAccountId?.let { swapped(R.string.entry_to_changed, it) }
            }
            FieldKey.TO -> MoneyPickers.account(this, toAccountId, getString(R.string.entry_field_to)) { id ->
                val clash = id == accountId
                if (clash) { accountId = toAccountId }
                toAccountId = id; render()
                if (clash) accountId?.let { swapped(R.string.entry_from_changed, it) }
            }
            FieldKey.DATE -> TaskPickers.date(this, date, allowNone = false, latest = today, title = getString(R.string.entry_field_date)) { d -> if (d != null) { date = d; render() } }
            FieldKey.PERSON, FieldKey.PAYER -> pickPerson(allowNone = true)
            FieldKey.NOTE -> TextPickerSheet().apply {
                sheetTitle = this@AddEntrySheet.getString(R.string.entry_field_note)
                hint = this@AddEntrySheet.getString(R.string.picker_note_hint)
                initial = noteText
                onDone = { text -> noteText = text; render() }
            }.showOn(this, "note")
            FieldKey.DUE -> TaskPickers.date(this, dueDate, allowNone = true) { d -> dueDate = d; render() }
            FieldKey.FIRST_DUE -> TaskPickers.date(this, firstDue, allowNone = false) { d -> if (d != null) { firstDue = d; render() } }
            FieldKey.PLAN -> {
                val current = MoneyPickers.plan(pad?.paisa ?: 0L, plan.count, firstDue, plan.frequency)
                MoneyPickers.installmentPlan(this, pad?.paisa ?: 0L, current) { picked ->
                    if (picked.isNotEmpty()) {
                        plan = PlanSpec(picked.size, MoneyPickers.frequencyOf(picked))
                        picked.first().dueDate?.let { firstDue = it }
                    }
                    render()
                }
            }
            FieldKey.APPLIES_TO -> pickDebt()
        }
    }

    private fun pickPerson(allowNone: Boolean) {
        MoneyPickers.person(this, personId, allowNone) { id ->
            personId = id
            chosenDebtId = null
            render()
        }
    }

    private fun pickDebt() {
        if (editing != null) return
        val open = EntryLogic.openDebts(type, personDebts())
        if (open.isEmpty()) return
        RadioPickerSheet().apply {
            sheetTitle = this@AddEntrySheet.getString(R.string.picker_applies_to)
            labels = open.map { d ->
                this@AddEntrySheet.getString(R.string.picker_debt_option, MoneyFormat.money(d.outstandingPaisa), DateText.short(d.details.debt.startDate))
            }
            selected = open.indexOfFirst { it.details.debt.id == repayTarget()?.details?.debt?.id }
            onPick = { i -> chosenDebtId = open[i].details.debt.id; render() }
        }.showOn(this, "pickDebt")
    }

    // ─────────────────────────────── Helper, Save rules ───────────────────────────────

    private fun helperText(): Pair<String?, Boolean> {
        val amount = pad?.paisa
        val account = accountName(accountId) ?: ""
        val balance = balanceOf(accountId)
        val e = editing
        if (amount != null && e != null && (e.type == EntryType.LENT || e.type == EntryType.BORROWED) && amount != e.amountPaisa) {
            return getString(R.string.entry_helper_amount_locked) to true
        }
        val helper: Helper? = when {
            amount == null -> Helper.NoAmount
            e != null && e.type.isRepayment && amount > editLimit(e) -> Helper.TooMuch(editLimit(e))
            e != null -> Helper.Editing(e.title.ifBlank { titleFallback() }, account)
            EntryLogic.isPeople(type) -> {
                val person = people.firstOrNull { it.id == personId }
                when {
                    (type == EntryType.LENT || type == EntryType.BORROWED) && installments ->
                        EntryLogic.eachInstallment(amount, plan.count).let { each -> Helper.Installments(plan.count, plan.frequency, each, firstDue, amount - each * (plan.count - 1)) }
                    type.isRepayment && repayTarget() != null && amount > openTotal() ->
                        if (openTotal() == repayTarget()!!.outstandingPaisa) Helper.TooMuch(openTotal()) else Helper.TooMuchTotal(openTotal())
                    person == null -> null
                    else -> EntryLogic.personHelper(type, account, balance, amount, Names.firstWord(person.name), DebtMath.netWithPerson(personDebts()))
                }
            }
            type == EntryType.TRANSFER -> EntryLogic.helper(type, amount, account, balance, false, null)
            else -> EntryLogic.helper(type, amount, account, balance, fromBalanceCheck, null)
        }
        return format(helper)
    }

    private fun format(h: Helper?): Pair<String?, Boolean> = when (h) {
        null -> null to false
        Helper.NoAmount -> getString(R.string.entry_helper_no_amount) to false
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

    private fun saveLabel(): Int = when {
        editing != null -> R.string.entry_save_changes
        type == EntryType.EXPENSE -> R.string.entry_save_expense
        type == EntryType.INCOME -> R.string.entry_save_income
        type == EntryType.TRANSFER -> R.string.entry_save_transfer
        type == EntryType.LENT -> R.string.entry_save_loan
        type == EntryType.BORROWED -> R.string.entry_save_debt
        else -> R.string.entry_save_repayment
    }

    private fun canSave(): Boolean {
        val amount = pad?.paisa ?: return false
        if (accountId == null) return false
        val e = editing
        return when (type) {
            EntryType.EXPENSE -> expenseCategoryId != null
            EntryType.INCOME -> incomeCategoryId != null
            EntryType.TRANSFER -> toAccountId != null && toAccountId != accountId
            EntryType.LENT, EntryType.BORROWED ->
                personId != null && (e == null || amount == e.amountPaisa) && (!installments || amount >= plan.count)
            EntryType.GOT_BACK, EntryType.PAID_BACK -> {
                if (personId == null) return false
                if (e != null) {
                    amount <= editLimit(e)
                } else {
                    repayTarget() ?: return false
                    amount <= openTotal() // more than this loan spreads over their other loans
                }
            }
            else -> true
        }
    }

    private fun categoryName(): String? = when (type) {
        EntryType.EXPENSE -> categories[CategoryKind.EXPENSE]?.firstOrNull { it.id == expenseCategoryId }?.name
        EntryType.INCOME -> categories[CategoryKind.INCOME]?.firstOrNull { it.id == incomeCategoryId }?.name
        else -> null
    }

    private fun titleFallback(): String {
        val cat = when (type) {
            EntryType.EXPENSE -> categories[CategoryKind.EXPENSE]?.firstOrNull { it.id == expenseCategoryId }?.name
            EntryType.INCOME -> categories[CategoryKind.INCOME]?.firstOrNull { it.id == incomeCategoryId }?.name
            else -> null
        }
        return cat ?: people.firstOrNull { it.id == personId }?.name ?: getString(EntryActions.typeLabel(type))
    }

    // ─────────────────────────────── Save ───────────────────────────────

    private fun save() {
        if (saving) return
        val amount = pad?.paisa ?: return
        if (!canSave()) return
        saving = true
        val activity = requireActivity()
        val app = requireContext().app
        val accountId = accountId ?: return
        val e = editing
        val savedName = noteText.ifBlank { titleFallback() }
        val taskId = argLong("taskId")
        val categoryId = when (type) {
            EntryType.EXPENSE -> expenseCategoryId
            EntryType.INCOME -> incomeCategoryId
            else -> null
        }
        val type = type
        val date = date
        val note = noteText
        val personId = personId
        val toAccountId = toAccountId
        val installments = installments
        val plan = plan
        val firstDue = firstDue
        val dueDate = dueDate
        val debtId = repayTarget()?.details?.debt?.id
        val openedFromPerson = argLong("personId") != null

        activity.lifecycleScope.launch {
            try {
                if (e != null) {
                    val updated = e.copy(
                        type = type, amountPaisa = amount, date = date, accountId = accountId,
                        toAccountId = if (type == EntryType.TRANSFER) toAccountId else null,
                        categoryId = categoryId ?: if (EntryLogic.isPeople(type)) e.categoryId else null,
                        personId = if (type == EntryType.TRANSFER) null else personId,
                        title = if (EntryLogic.isPeople(type)) e.title else note,
                        note = if (EntryLogic.isPeople(type)) note else e.note,
                    )
                    app.moneyRepository.updateEntry(updated)
                    val anchor = activity.findViewById<View>(R.id.entryDetailActions)?.takeIf { it.isShown }
                    EntryUi.snackbar(activity, activity.getString(R.string.entry_changes_saved), anchor) {
                        activity.lifecycleScope.launch { runCatching { app.moneyRepository.updateEntry(e) } }
                    }
                    return@launch
                }
                // Saving the entry and ticking the bill it came from (if any) are one step: both or neither
                val (undo, untick) = app.database.withTransaction {
                val u: suspend () -> Unit = when (type) {
                    EntryType.EXPENSE, EntryType.INCOME, EntryType.TRANSFER -> {
                        val entry = Entry(
                            type = type, amountPaisa = amount, date = date, accountId = accountId,
                            toAccountId = if (type == EntryType.TRANSFER) toAccountId else null,
                            categoryId = categoryId, personId = if (type == EntryType.TRANSFER) null else personId,
                            title = note,
                        )
                        val id = app.moneyRepository.addEntry(entry)
                        suspend { app.moneyRepository.deleteEntry(entry.copy(id = id)) }
                    }
                    EntryType.LENT, EntryType.BORROWED -> {
                        val planned: List<PlannedInstallment> =
                            if (installments) DebtMath.planInstallments(amount, plan.count, firstDue, plan.frequency)
                            else DebtMath.planOneTime(amount, dueDate)
                        val id = app.peopleRepository.createDebt(
                            personId = personId!!,
                            direction = if (type == EntryType.LENT) DebtDirection.LENT else DebtDirection.BORROWED,
                            accountId = accountId, date = date, plan = planned,
                            frequency = if (installments) plan.frequency else null, note = note,
                        )
                        suspend { app.peopleRepository.deleteDebt(id) }
                    }
                    else -> {
                        // More than this loan? The rest pays their next loans, oldest first (one entry each)
                        val ids = app.peopleRepository.recordRepaymentAcrossDebts(debtId!!, amount, accountId, date, note)
                        suspend { ids.forEach { id -> app.database.entryDao().get(id)?.let { app.database.entryDao().delete(it) } } }
                    }
                }
                u to tickTask(app, taskId)
                }
                // Opened from a person's screen: PersonFragment shows its own "Loan to X saved." snackbar.
                if (openedFromPerson && EntryLogic.isPeople(type)) return@launch
                EntryUi.snackbar(activity, activity.getString(R.string.entry_saved, savedName)) {
                    activity.lifecycleScope.launch {
                        runCatching { undo() }
                        runCatching { untick?.invoke() }
                    }
                }
            } catch (ex: Exception) {
                EntryUi.snackbar(activity, activity.getString(R.string.entry_not_saved, ex.message ?: ""), onUndo = null)
            }
        }
        dismissAllowingStateLoss()
    }

    /** Logging a money task ticks it (a repeating one moves to its next date). Returns its undo. */
    private suspend fun tickTask(app: TaillyApp, taskId: Long?): (suspend () -> Unit)? {
        val id = taskId ?: return null
        val task = app.database.taskDao().get(id) ?: return null
        val before = app.taskRepository.tick(task)
        return { app.taskRepository.restore(before) }
    }

    // ─────────────────────────────── State ───────────────────────────────

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!initialized) return
        outState.putBoolean(S_INIT, true)
        outState.putString(S_TYPE, type.name)
        outState.putLong(S_AMOUNT, pad?.paisa ?: 0L)
        outState.putLong(S_EXP_CAT, expenseCategoryId ?: -1L)
        outState.putLong(S_INC_CAT, incomeCategoryId ?: -1L)
        outState.putLong(S_ACCOUNT, accountId ?: -1L)
        outState.putLong(S_TO, toAccountId ?: -1L)
        outState.putLong(S_PERSON, personId ?: -1L)
        outState.putLong(S_DATE, date.toEpochDay())
        outState.putString(S_NOTE, noteText)
        outState.putBoolean(S_INSTALLMENTS, installments)
        outState.putLong(S_DUE, dueDate?.toEpochDay() ?: Long.MIN_VALUE)
        outState.putLong(S_FIRST_DUE, firstDue.toEpochDay())
        outState.putInt(S_PLAN_COUNT, plan.count)
        outState.putString(S_PLAN_FREQ, plan.frequency.name)
        outState.putLong(S_DEBT, chosenDebtId ?: -1L)
    }

    private fun restore(s: Bundle?) {
        if (s == null || !s.getBoolean(S_INIT)) return
        fun id(key: String) = s.getLong(key, -1L).takeIf { it > 0 }
        type = EntryType.valueOf(s.getString(S_TYPE) ?: EntryType.EXPENSE.name)
        if (EntryLogic.isPeople(type)) lastPeopleType = type
        expenseCategoryId = id(S_EXP_CAT)
        incomeCategoryId = id(S_INC_CAT)
        accountId = id(S_ACCOUNT)
        toAccountId = id(S_TO)
        personId = id(S_PERSON)
        date = LocalDate.ofEpochDay(s.getLong(S_DATE))
        noteText = s.getString(S_NOTE).orEmpty()
        installments = s.getBoolean(S_INSTALLMENTS)
        dueDate = s.getLong(S_DUE).takeIf { it != Long.MIN_VALUE }?.let { LocalDate.ofEpochDay(it) }
        firstDue = LocalDate.ofEpochDay(s.getLong(S_FIRST_DUE))
        plan = PlanSpec(s.getInt(S_PLAN_COUNT), Frequency.valueOf(s.getString(S_PLAN_FREQ) ?: Frequency.MONTHLY.name))
        chosenDebtId = id(S_DEBT)
        initialized = true
    }

    /** A typed amount, or an edit that changed it, would be lost by closing. */
    override fun hasUnsavedInput(): Boolean {
        if (saving) return false
        val amount = pad?.paisa ?: 0L
        val e = editing
        return if (e == null) amount > 0L else amount != e.amountPaisa
    }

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
        const val S_INIT = "init"; const val S_TYPE = "type"; const val S_AMOUNT = "amount"
        const val S_EXP_CAT = "expCat"; const val S_INC_CAT = "incCat"; const val S_ACCOUNT = "account"; const val S_TO = "to"
        const val S_PERSON = "person"; const val S_DATE = "date"; const val S_NOTE = "note"; const val S_INSTALLMENTS = "inst"
        const val S_DUE = "due"; const val S_FIRST_DUE = "firstDue"; const val S_PLAN_COUNT = "planCount"; const val S_PLAN_FREQ = "planFreq"
        const val S_DEBT = "debt"
    }
}
