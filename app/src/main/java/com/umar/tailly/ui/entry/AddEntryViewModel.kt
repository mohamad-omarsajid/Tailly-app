package com.umar.tailly.ui.entry

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.umar.tailly.TaillyApp
import com.umar.tailly.data.local.CategoryKind
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.EntryType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

/** What the sheet draws: the form, the data it needs, and "the entry to edit is gone". */
data class AddEntryState(
    val form: AddEntryForm,
    val data: AddEntryData = AddEntryData(),
    /** Asked to edit an entry that no longer exists: the sheet closes. */
    val entryMissing: Boolean = false,
)

/** How a save ended. The sheet turns each one into the right snackbar. */
sealed interface SaveResult {
    /** A new entry was saved. [name] is what the snackbar calls it. [undo] takes the whole save back. */
    data class Saved(val undo: suspend () -> Unit, val name: String) : SaveResult

    /** A new people entry saved from a person's own screen: that screen shows its own snackbar, so the sheet shows none. */
    data object SavedQuietly : SaveResult

    /** An existing entry was changed. [undo] puts the old version back. */
    data class Updated(val undo: suspend () -> Unit) : SaveResult

    /** The rules refused it, or something broke. Nothing was saved. Show it with EntryUi.errorText. */
    data class Failed(val error: Throwable) : SaveResult
}

/** After picking an account in a transfer, the other side moved to avoid "from A to A": which side, and to what. */
data class SwapNotice(val side: AddEntryRules.MovedSide, val accountName: String)

/**
 * The brain of the Add entry sheet. It owns the form (one immutable [AddEntryForm]) and the data it needs,
 * and every tap in the sheet becomes one small function here. The decisions themselves are plain functions in
 * [AddEntryRules], so they can be unit tested.
 *
 * Rotation: the ViewModel lives on, so nothing is lost.
 * Process death: the form is also written to [saved] on every change, and read back here.
 *
 * The amount is typed on the keypad, which stays a view in the sheet. The sheet tells us the amount on every
 * change ([setAmount]); we keep it in the form so the rules (can it be saved?) can see it.
 */
class AddEntryViewModel(
    private val app: TaillyApp,
    private val saved: SavedStateHandle,
    val args: AddEntryArgs,
) : ViewModel() {

    /** Today when the sheet opened: "Today" labels and the overdue check use it. */
    val today: LocalDate = LocalDate.now()

    private val _state = MutableStateFlow(AddEntryState(restoredForm()))
    val state: StateFlow<AddEntryState> = _state.asStateFlow()

    /** Set on the first Save tap so a quick double tap can't save the entry twice. */
    private var saving = false

    init {
        viewModelScope.launch {
            val id = args.entryId
            val editing = id?.let { app.moneyRepository.entry(it) }
            // Asked to edit an entry that no longer exists: close, rather than quietly turn into "New entry"
            if (id != null && editing == null) {
                _state.update { it.copy(entryMissing = true) }
                return@launch
            }
            _state.update { it.copy(data = it.data.copy(editing = editing)) }
            combine(
                app.moneyRepository.allBalances,
                app.moneyRepository.categories(CategoryKind.EXPENSE),
                app.moneyRepository.categories(CategoryKind.INCOME),
                app.peopleRepository.activePeople,
                app.peopleRepository.allDebts(today),
            ) { all, exp, inc, ppl, dbt ->
                // Active accounts, plus an archived one the edited entry already uses: never move an old entry
                val bal = all.filter { !it.account.isArchived || (editing != null && (it.account.id == editing.accountId || it.account.id == editing.toAccountId)) }
                AddEntryData(bal, mapOf(CategoryKind.EXPENSE to exp, CategoryKind.INCOME to inc), ppl, dbt, editing)
            }.collect { data ->
                _state.update { s ->
                    // First data: fill the defaults (once). After that only the data changes, never what was typed.
                    val form = if (s.form.initialized) s.form else AddEntryRules.startingForm(s.form, data, args)
                    s.copy(form = form, data = data)
                }
                saveForm(_state.value.form)
            }
        }
    }

    // ── What the person does ──

    /** The keypad changed. [paisa] is null when nothing valid is typed; [tooLarge] says it was over the limit. */
    fun setAmount(paisa: Long?, tooLarge: Boolean) = change { it.copy(amountPaisa = paisa, amountTooLarge = tooLarge) }

    fun switchType(type: EntryType) = change { AddEntryRules.switchType(it, _state.value.data.editing, type) }

    /** An account chip (expense and income). */
    fun selectAccount(id: Long) = change { if (it.accountId != id) it.copy(accountId = id) else it }

    /** The Account / From key. Returns a notice when a transfer's other side had to move. */
    fun pickAccount(id: Long): SwapNotice? {
        val s = _state.value
        val pick = AddEntryRules.pickAccount(s.form, s.data, id)
        setForm(pick.form)
        return notice(pick)
    }

    /** The To key of a transfer. Returns a notice when "From" had to move. */
    fun pickToAccount(id: Long): SwapNotice? {
        val pick = AddEntryRules.pickToAccount(_state.value.form, id)
        setForm(pick.form)
        return notice(pick)
    }

    private fun notice(pick: AddEntryRules.AccountPick): SwapNotice? {
        val side = pick.movedSide ?: return null
        val movedId = if (side == AddEntryRules.MovedSide.TO) pick.form.toAccountId else pick.form.accountId
        val name = AddEntryRules.accountName(_state.value.data, movedId) ?: return null
        return SwapNotice(side, name)
    }

    fun pickCategory(income: Boolean, id: Long) = change { if (income) it.copy(incomeCategoryId = id) else it.copy(expenseCategoryId = id) }

    /** [id] null = "None". A loan picked for the old person no longer applies. */
    fun pickPerson(id: Long?) = change { it.copy(personId = id, chosenDebtId = null) }

    fun pickDebt(id: Long) = change { it.copy(chosenDebtId = id) }

    fun setDate(date: LocalDate) = change { it.copy(date = date) }

    fun setNote(text: String) = change { it.copy(note = text) }

    fun setDueDate(date: LocalDate?) = change { it.copy(dueDate = date) }

    fun setFirstDue(date: LocalDate) = change { it.copy(firstDue = date) }

    /** One time (false) or installments (true). A saved loan can't be turned into installments. */
    fun setInstallments(on: Boolean) = change { if (on && _state.value.data.editing != null) it else it.copy(installments = on) }

    /** The plan picked in the installments sheet. [firstDue] is the first installment's date, if it has one. */
    fun setPlan(plan: PlanSpec, firstDue: LocalDate?) = change { it.copy(plan = plan, firstDue = firstDue ?: it.firstDue) }

    /** Closing would lose typed input (and not while the save is running). */
    fun hasUnsavedInput(): Boolean =
        !saving && AddEntryRules.hasUnsavedInput(_state.value.form.amountPaisa, _state.value.data.editing)

    // ── Save ──

    /**
     * Step 1 of saving, instant: is there anything to save, and is nobody saving already? If yes it marks the
     * save as started (a quick double tap gets false) and the sheet may go on to [save].
     */
    fun beginSave(): Boolean {
        if (saving) return false
        val s = _state.value
        if (s.form.amountPaisa == null || !AddEntryRules.canSave(s.form, s.data)) return false
        saving = true
        return true
    }

    /**
     * Step 2 of saving: new entry or edit, depending on what the sheet opened with.
     *
     * Why this is a plain suspend function and not launched here: the sheet runs it in activity.lifecycleScope
     * and then closes. A job in viewModelScope would be cancelled with the sheet, and the "Saved / Undo"
     * snackbar must live on the screen underneath. So the sheet launches it, and we only return a [SaveResult].
     * Everything is read from the state first, before the first suspension, so closing the sheet changes nothing.
     */
    suspend fun save(typeLabel: String): SaveResult {
        val s = _state.value
        val form = s.form
        val data = s.data
        val editing = data.editing
        val name = form.note.ifBlank { AddEntryRules.titleFallback(form, data, typeLabel) }
        return try {
            val amount = checkNotNull(form.amountPaisa) { "No amount" }
            val accountId = checkNotNull(form.accountId) { "No account" }
            if (editing != null) {
                app.moneyRepository.updateEntry(AddEntryRules.editedEntry(editing, form, amount))
                return SaveResult.Updated { app.moneyRepository.updateEntry(editing) }
            }
            // The sheet only collects the fields. EntrySaver knows what saving means for each type,
            // and ticks the bill this came from (if any) in the same step: both happen, or neither.
            val undo = app.entrySaver.save(AddEntryRules.newEntry(form, data, amount, accountId, args.taskId))
            // Opened from a person's screen: PersonFragment shows its own "Loan to X saved." snackbar.
            if (args.personId != null && EntryLogic.isPeople(form.type)) SaveResult.SavedQuietly else SaveResult.Saved(undo, name)
        } catch (ex: CancellationException) {
            throw ex // the screen is closing: nothing to tell the user
        } catch (ex: Exception) {
            SaveResult.Failed(ex)
        }
    }

    // ── Keeping the form ──

    private fun change(transform: (AddEntryForm) -> AddEntryForm) = setForm(transform(_state.value.form))

    private fun setForm(form: AddEntryForm) {
        _state.update { it.copy(form = form) }
        saveForm(form)
    }

    /** Written on every change so process death loses nothing. Before the defaults are in there is nothing worth keeping. */
    private fun saveForm(f: AddEntryForm) {
        if (!f.initialized) return
        saved[S_INIT] = true
        saved[S_TYPE] = f.type.name
        saved[S_AMOUNT] = f.amountPaisa ?: 0L
        saved[S_EXP_CAT] = f.expenseCategoryId ?: -1L
        saved[S_INC_CAT] = f.incomeCategoryId ?: -1L
        saved[S_ACCOUNT] = f.accountId ?: -1L
        saved[S_TO] = f.toAccountId ?: -1L
        saved[S_PERSON] = f.personId ?: -1L
        saved[S_DATE] = f.date.toEpochDay()
        saved[S_NOTE] = f.note
        saved[S_INSTALLMENTS] = f.installments
        saved[S_DUE] = f.dueDate?.toEpochDay() ?: Long.MIN_VALUE
        saved[S_FIRST_DUE] = f.firstDue.toEpochDay()
        saved[S_PLAN_COUNT] = f.plan.count
        saved[S_PLAN_FREQ] = f.plan.frequency.name
        saved[S_DEBT] = f.chosenDebtId ?: -1L
    }

    /** The form after process death, or a fresh one (starting from the amount in the arguments, if any). */
    private fun restoredForm(): AddEntryForm {
        val blank = AddEntryForm.blank(today)
        if (saved.get<Boolean>(S_INIT) != true) return blank.copy(amountPaisa = args.amountPaisa)
        fun id(key: String) = saved.get<Long>(key)?.takeIf { it > 0 }
        val type = EntryType.valueOf(saved.get<String>(S_TYPE) ?: EntryType.EXPENSE.name)
        return blank.copy(
            type = type,
            lastPeopleType = if (EntryLogic.isPeople(type)) type else blank.lastPeopleType,
            expenseCategoryId = id(S_EXP_CAT),
            incomeCategoryId = id(S_INC_CAT),
            accountId = id(S_ACCOUNT),
            toAccountId = id(S_TO),
            personId = id(S_PERSON),
            date = LocalDate.ofEpochDay(saved.get<Long>(S_DATE) ?: 0L),
            note = saved.get<String>(S_NOTE).orEmpty(),
            installments = saved.get<Boolean>(S_INSTALLMENTS) == true,
            dueDate = saved.get<Long>(S_DUE)?.takeIf { it != Long.MIN_VALUE }?.let { LocalDate.ofEpochDay(it) },
            firstDue = LocalDate.ofEpochDay(saved.get<Long>(S_FIRST_DUE) ?: 0L),
            plan = PlanSpec(saved.get<Int>(S_PLAN_COUNT) ?: 0, Frequency.valueOf(saved.get<String>(S_PLAN_FREQ) ?: Frequency.MONTHLY.name)),
            chosenDebtId = id(S_DEBT),
            // Same as before: a typed amount comes back; no amount typed means the one from the arguments
            amountPaisa = saved.get<Long>(S_AMOUNT)?.takeIf { it > 0 } ?: args.amountPaisa,
            initialized = true,
        )
    }

    private companion object {
        // Prefixed: createSavedStateHandle() also puts the navigation arguments in the handle ("type", "personId"...),
        // and our keys must not mix with them.
        const val S_INIT = "form_init"; const val S_TYPE = "form_type"; const val S_AMOUNT = "form_amount"
        const val S_EXP_CAT = "form_expCat"; const val S_INC_CAT = "form_incCat"; const val S_ACCOUNT = "form_account"; const val S_TO = "form_to"
        const val S_PERSON = "form_person"; const val S_DATE = "form_date"; const val S_NOTE = "form_note"; const val S_INSTALLMENTS = "form_inst"
        const val S_DUE = "form_due"; const val S_FIRST_DUE = "form_firstDue"; const val S_PLAN_COUNT = "form_planCount"; const val S_PLAN_FREQ = "form_planFreq"
        const val S_DEBT = "form_debt"
    }
}
