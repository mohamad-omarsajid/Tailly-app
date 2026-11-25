package com.umar.tailly.ui.entry

import com.umar.tailly.data.NewEntry
import com.umar.tailly.data.local.Category
import com.umar.tailly.data.local.CategoryKind
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.Person
import com.umar.tailly.data.local.isRepayment
import com.umar.tailly.data.money.AccountBalance
import com.umar.tailly.data.people.DebtMath
import com.umar.tailly.data.people.DebtSummary
import com.umar.tailly.ui.common.Names
import java.time.LocalDate

/**
 * Everything the person typed or picked in the Add entry sheet, as ONE immutable value.
 * The ViewModel keeps it in a StateFlow and in SavedStateHandle, so it survives rotation and process death.
 * To change something you make a copy (`form.copy(note = "Lunch")`), you never edit it in place.
 */
data class AddEntryForm(
    val type: EntryType = EntryType.EXPENSE,
    /** Which of the four people types the "People" tab goes back to. */
    val lastPeopleType: EntryType = EntryType.LENT,
    val expenseCategoryId: Long? = null,
    val incomeCategoryId: Long? = null,
    val accountId: Long? = null,
    val toAccountId: Long? = null,
    val personId: Long? = null,
    val date: LocalDate,
    val note: String = "",
    val installments: Boolean = false,
    val dueDate: LocalDate? = null,
    val firstDue: LocalDate,
    val plan: PlanSpec = PlanSpec(3, Frequency.MONTHLY),
    /** The loan picked in "Applies to" (null = the oldest open one). */
    val chosenDebtId: Long? = null,
    /** What the keypad shows right now. null = nothing typed (or too large, see [amountTooLarge]). */
    val amountPaisa: Long? = null,
    val amountTooLarge: Boolean = false,
    /** True once the defaults were filled in (from the entry being edited, or from the arguments). */
    val initialized: Boolean = false,
) {
    companion object {
        /** A new, empty form: today's date, first installment a month from now. */
        fun blank(today: LocalDate) = AddEntryForm(date = today, firstDue = today.plusMonths(1))
    }
}

/** The data the sheet reads from the database (through repositories). The ViewModel keeps it up to date. */
data class AddEntryData(
    val balances: List<AccountBalance> = emptyList(),
    val categories: Map<CategoryKind, List<Category>> = emptyMap(),
    val people: List<Person> = emptyList(),
    val debts: List<DebtSummary> = emptyList(),
    /** The entry being edited, null when adding a new one. */
    val editing: Entry? = null,
)

/** How the sheet was opened (the navigation arguments), as plain values. */
data class AddEntryArgs(
    val type: EntryType = EntryType.EXPENSE,
    /** Set = the Edit sheet. */
    val entryId: Long? = null,
    val categoryId: Long? = null,
    val accountId: Long? = null,
    val personId: Long? = null,
    val amountPaisa: Long? = null,
    /** A name to start the note with (e.g. from a bill). */
    val title: String? = null,
    /** Logged from a bill: the task to tick along with the entry. */
    val taskId: Long? = null,
    val fromVoice: Boolean = false,
    val fromBalanceCheck: Boolean = false,
    /** The note a "missing spend" entry starts with (a string resource, read by the sheet). */
    val balanceCheckNote: String = "",
)

/**
 * The decisions of the Add entry sheet, as plain functions: plain data in, plain data out, no Android classes.
 * That is why unit tests can check them (AddEntryRulesTest). The sheet only draws what these return.
 */
object AddEntryRules {

    private val MONEY_FAMILY = listOf(EntryType.INCOME, EntryType.EXPENSE, EntryType.TRANSFER)

    // ── Looking things up ──

    fun accountName(data: AddEntryData, id: Long?): String? = data.balances.firstOrNull { it.account.id == id }?.account?.name

    fun balanceOf(data: AddEntryData, id: Long?): Long? = data.balances.firstOrNull { it.account.id == id }?.balancePaisa

    /** The chosen person's debts and loans. */
    fun personDebts(form: AddEntryForm, data: AddEntryData): List<DebtSummary> =
        data.debts.filter { it.details.debt.personId == form.personId }

    /** The debt a repayment goes to: the one picked in "Applies to", else the oldest open one. */
    fun repayTarget(form: AddEntryForm, data: AddEntryData): DebtSummary? {
        val theirs = personDebts(form, data)
        form.chosenDebtId?.let { id -> theirs.firstOrNull { it.details.debt.id == id }?.let { return it } }
        return EntryLogic.repaymentTarget(form.type, theirs)
    }

    /** Everything this person still owes (or I owe them) in the repayment's direction. */
    fun openTotal(form: AddEntryForm, data: AddEntryData): Long =
        EntryLogic.openDebts(form.type, personDebts(form, data)).sumOf { it.outstandingPaisa }

    /** The most an edited repayment can be: what its loan still needs plus the repayment itself. */
    fun editLimit(editing: Entry, data: AddEntryData): Long =
        data.debts.firstOrNull { it.details.debt.id == editing.debtId }?.let { it.outstandingPaisa + editing.amountPaisa } ?: Long.MAX_VALUE

    /** The debt the person row talks about. When editing a repayment that settled its loan: what they still owe overall. */
    fun debtInFocus(form: AddEntryForm, data: AddEntryData): DebtSummary? {
        val theirs = personDebts(form, data)
        return if (form.type.isRepayment) {
            repayTarget(form, data)?.takeIf { !it.isSettled } ?: EntryLogic.debtInFocus(theirs)
        } else {
            EntryLogic.debtInFocus(theirs)
        }
    }

    /** The category of the current type (only Expense and Income have one), by name. */
    fun categoryName(form: AddEntryForm, data: AddEntryData): String? = when (form.type) {
        EntryType.EXPENSE -> data.categories[CategoryKind.EXPENSE]?.firstOrNull { it.id == form.expenseCategoryId }?.name
        EntryType.INCOME -> data.categories[CategoryKind.INCOME]?.firstOrNull { it.id == form.incomeCategoryId }?.name
        else -> null
    }

    /** The name to show when the person typed none: the category, else the person, else the type ("Expense"). */
    fun titleFallback(form: AddEntryForm, data: AddEntryData, typeLabel: String): String =
        categoryName(form, data) ?: data.people.firstOrNull { it.id == form.personId }?.name ?: typeLabel

    /** The category id that goes on the entry: only Expense and Income have one. */
    fun categoryIdFor(form: AddEntryForm): Long? = when (form.type) {
        EntryType.EXPENSE -> form.expenseCategoryId
        EntryType.INCOME -> form.incomeCategoryId
        else -> null
    }

    // ── Can it be saved? ──

    /** Is everything the chosen type needs filled in? (The Save button is enabled only when this is true.) */
    fun canSave(form: AddEntryForm, data: AddEntryData): Boolean {
        val amount = form.amountPaisa ?: return false
        if (form.accountId == null) return false
        val e = data.editing
        return when (form.type) {
            EntryType.EXPENSE -> form.expenseCategoryId != null
            EntryType.INCOME -> form.incomeCategoryId != null
            EntryType.TRANSFER -> form.toAccountId != null && form.toAccountId != form.accountId
            EntryType.LENT, EntryType.BORROWED ->
                // A loan's amount is locked when editing; installments need at least 1 paisa each
                form.personId != null && (e == null || amount == e.amountPaisa) && (!form.installments || amount >= form.plan.count)
            EntryType.GOT_BACK, EntryType.PAID_BACK -> {
                if (form.personId == null) return false
                if (e != null) {
                    amount <= editLimit(e, data)
                } else {
                    repayTarget(form, data) ?: return false
                    amount <= openTotal(form, data) // more than this loan spreads over their other loans
                }
            }
            else -> true
        }
    }

    /** Closing would lose something: a typed amount, or an edit that changed it. */
    fun hasUnsavedInput(amountPaisa: Long?, editing: Entry?): Boolean {
        val amount = amountPaisa ?: 0L
        return if (editing == null) amount > 0L else amount != editing.amountPaisa
    }

    // ── The line under the amount ──

    /**
     * Which helper line to show. [typeLabel] is the word for the current type ("Expense"), used as the last
     * fallback for a name; the sheet reads it from the string resources.
     */
    fun helper(form: AddEntryForm, data: AddEntryData, fromBalanceCheck: Boolean, typeLabel: String): Helper? {
        val amount = form.amountPaisa
        val account = accountName(data, form.accountId) ?: ""
        val balance = balanceOf(data, form.accountId)
        val e = data.editing
        val type = form.type
        // A loan's amount can't change once saved: say so as soon as it is different
        if (amount != null && e != null && (e.type == EntryType.LENT || e.type == EntryType.BORROWED) && amount != e.amountPaisa) {
            return Helper.AmountLocked
        }
        return when {
            amount == null && form.amountTooLarge -> Helper.TooLarge
            amount == null -> Helper.NoAmount
            e != null && e.type.isRepayment && amount > editLimit(e, data) -> Helper.TooMuch(editLimit(e, data))
            e != null -> Helper.Editing(e.title.ifBlank { titleFallback(form, data, typeLabel) }, account)
            EntryLogic.isPeople(type) -> {
                val person = data.people.firstOrNull { it.id == form.personId }
                when {
                    (type == EntryType.LENT || type == EntryType.BORROWED) && form.installments ->
                        EntryLogic.eachInstallment(amount, form.plan.count).let { each ->
                            Helper.Installments(form.plan.count, form.plan.frequency, each, form.firstDue, amount - each * (form.plan.count - 1))
                        }
                    type.isRepayment && repayTarget(form, data) != null && amount > openTotal(form, data) ->
                        // One loan left: "too much for this loan". Several: "too much for everything they owe"
                        if (openTotal(form, data) == repayTarget(form, data)!!.outstandingPaisa) Helper.TooMuch(openTotal(form, data))
                        else Helper.TooMuchTotal(openTotal(form, data))
                    person == null -> null
                    else -> EntryLogic.personHelper(type, account, balance, amount, Names.firstWord(person.name), DebtMath.netWithPerson(personDebts(form, data)))
                }
            }
            type == EntryType.TRANSFER -> EntryLogic.helper(type, amount, account, balance, false)
            else -> EntryLogic.helper(type, amount, account, balance, fromBalanceCheck)
        }
    }

    // ── Starting values ──

    /**
     * The first time the data is here: fill the form from the entry being edited, or from the arguments.
     * Keeps whatever the person already typed in fields these don't set.
     */
    fun startingForm(form: AddEntryForm, data: AddEntryData, args: AddEntryArgs): AddEntryForm {
        var f = form.copy(initialized = true)
        val e = data.editing
        if (e != null) {
            f = f.copy(
                type = e.type,
                amountPaisa = e.amountPaisa,
                date = e.date,
                accountId = e.accountId,
                toAccountId = e.toAccountId,
                personId = e.personId,
                chosenDebtId = e.debtId,
                // New income / expense / transfer entries keep the typed text as their name (title); debt entries as note
                note = if (EntryLogic.isPeople(e.type)) e.note else e.title.ifBlank { e.note },
            )
            f = if (e.type == EntryType.INCOME) f.copy(incomeCategoryId = e.categoryId) else f.copy(expenseCategoryId = e.categoryId)
        } else {
            f = f.copy(
                type = args.type,
                accountId = args.accountId,
                personId = args.personId,
                note = args.title ?: if (args.fromBalanceCheck) args.balanceCheckNote else "",
            )
            args.categoryId?.let { id ->
                val inIncome = data.categories[CategoryKind.INCOME].orEmpty().any { it.id == id }
                f = if (inIncome) f.copy(incomeCategoryId = id) else f.copy(expenseCategoryId = id)
            }
        }
        if (EntryLogic.isPeople(f.type)) f = f.copy(lastPeopleType = f.type)
        if (f.accountId == null || data.balances.none { it.account.id == f.accountId }) {
            f = f.copy(accountId = data.balances.firstOrNull()?.account?.id)
        }
        // No category chosen (opened from +, not from a Quick add tile): file it under "Other" ("Other income"),
        // since the sheet no longer asks for a category; the Quick add tiles on Home are where you pick one
        fun fallback(kind: CategoryKind) = data.categories[kind].orEmpty().let { all ->
            all.firstOrNull { it.name.startsWith("Other", ignoreCase = true) } ?: all.lastOrNull()
        }?.id
        if (f.expenseCategoryId == null) f = f.copy(expenseCategoryId = fallback(CategoryKind.EXPENSE))
        if (f.incomeCategoryId == null) f = f.copy(incomeCategoryId = fallback(CategoryKind.INCOME))
        return ensureToAccount(f, data)
    }

    /** A transfer needs a "To" account that exists and is not the "From" account: pick the first other one if not. */
    fun ensureToAccount(form: AddEntryForm, data: AddEntryData): AddEntryForm {
        val to = form.toAccountId
        if (to == null || to == form.accountId || data.balances.none { it.account.id == to }) {
            return form.copy(toAccountId = data.balances.firstOrNull { it.account.id != form.accountId }?.account?.id)
        }
        return form
    }

    // ── Changing the form ──

    /** An existing entry keeps its family: income / expense / transfer can swap, people types can't. */
    fun canSwitchType(editing: Entry?, to: EntryType): Boolean =
        editing == null || (editing.type in MONEY_FAMILY && to in MONEY_FAMILY)

    /** A different type. A loan picked in "Applies to" belonged to the old type, so it is forgotten. */
    fun switchType(form: AddEntryForm, editing: Entry?, to: EntryType): AddEntryForm {
        if (!canSwitchType(editing, to)) return form
        return form.copy(
            type = to,
            lastPeopleType = if (EntryLogic.isPeople(to)) to else form.lastPeopleType,
            chosenDebtId = null,
        )
    }

    /** Result of picking an account in a transfer: the new form, and which side was moved to avoid a clash. */
    data class AccountPick(val form: AddEntryForm, val movedSide: MovedSide?)

    /** After a pick, a transfer's other side may have moved: this says which one ("To is now JazzCash"). */
    enum class MovedSide { TO, FROM }

    /** The account key (or the "From" key of a transfer). A transfer can't go to its own account: "To" moves away. */
    fun pickAccount(form: AddEntryForm, data: AddEntryData, id: Long): AccountPick {
        val clash = form.type == EntryType.TRANSFER && form.toAccountId == id
        var f = form.copy(accountId = id)
        if (clash) f = f.copy(toAccountId = null)
        f = ensureToAccount(f, data)
        return AccountPick(f, if (clash && f.toAccountId != null) MovedSide.TO else null)
    }

    /** The "To" key of a transfer. Picking the "From" account swaps them: "From" moves to the old "To". */
    fun pickToAccount(form: AddEntryForm, id: Long): AccountPick {
        val clash = id == form.accountId
        var f = form
        if (clash) f = f.copy(accountId = form.toAccountId)
        f = f.copy(toAccountId = id)
        return AccountPick(f, if (clash && f.accountId != null) MovedSide.FROM else null)
    }

    // ── Building what gets saved ──

    /** The edited entry: the old one with the new values. An entry keeps its family (see [canSwitchType]). */
    fun editedEntry(editing: Entry, form: AddEntryForm, amountPaisa: Long): Entry {
        val type = form.type
        val people = EntryLogic.isPeople(type)
        return editing.copy(
            type = type,
            amountPaisa = amountPaisa,
            date = form.date,
            accountId = form.accountId ?: editing.accountId,
            toAccountId = if (type == EntryType.TRANSFER) form.toAccountId else null,
            categoryId = categoryIdFor(form) ?: if (people) editing.categoryId else null,
            personId = if (type == EntryType.TRANSFER) null else form.personId,
            // People entries keep their title and write the typed text as the note; the others use it as the title
            title = if (people) editing.title else form.note,
            note = if (people) form.note else editing.note,
        )
    }

    /** What EntrySaver needs to save a NEW entry. [accountId] is already known to be set (canSave). */
    fun newEntry(form: AddEntryForm, data: AddEntryData, amountPaisa: Long, accountId: Long, taskId: Long?): NewEntry = NewEntry(
        type = form.type, amountPaisa = amountPaisa, date = form.date, accountId = accountId,
        toAccountId = form.toAccountId, categoryId = categoryIdFor(form), personId = form.personId, note = form.note,
        installmentCount = if (form.installments) form.plan.count else null,
        installmentFrequency = form.plan.frequency,
        firstDue = form.firstDue, dueDate = form.dueDate,
        repayDebtId = repayTarget(form, data)?.details?.debt?.id, taskId = taskId,
    )
}
