package com.umar.tailly.ui.people

import android.os.Bundle
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.fragment.findNavController
import com.umar.tailly.R
import com.umar.tailly.TaillyApp
import com.umar.tailly.app
import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.Category
import com.umar.tailly.data.local.DebtDirection
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Frequency
import com.umar.tailly.data.local.Person
import com.umar.tailly.data.people.DebtSummary
import com.umar.tailly.data.people.InstallmentState
import com.umar.tailly.databinding.ItemTaskRowBinding
import com.umar.tailly.databinding.PeopleCardInstallmentsBinding
import com.umar.tailly.databinding.PeopleItemTimelineBinding
import com.umar.tailly.databinding.PeoplePersonBinding
import com.umar.tailly.ui.common.AccountCards
import com.umar.tailly.ui.common.Icons
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.common.Routes
import com.umar.tailly.ui.common.driveStatusScrim
import com.umar.tailly.ui.common.moneyWithCurrency
import com.umar.tailly.ui.entry.EntryUi
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** Everything a person's screen shows. [person] is null once they're gone (archived or deleted). */
data class PersonUi(
    val person: Person?,
    val ledger: PersonLedger?,
    val timeline: List<Entry>,
    val accounts: Map<Long, Account>,
    val categories: Map<Long, Category>,
    /** "Hide amounts" (Home's eye button) applies here too. */
    val hidden: Boolean = false,
    /** Chosen currency code; part of the state so a change redraws the screen. */
    val currency: String = MoneyFormat.currency,
)

class PersonViewModel(private val app: TaillyApp, val personId: Long) : ViewModel() {

    // Overdue is worked out for a date: follow Today, which moves on at midnight
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val ui: StateFlow<PersonUi?> = combine(
        app.database.personDao().observeAll().map { all -> all.firstOrNull { it.id == personId } },
        com.umar.tailly.ui.common.Today.flow.flatMapLatest { day -> app.peopleRepository.debtsOf(personId, day).map { it to day } },
        app.peopleRepository.timelineOf(personId),
        app.database.accountDao().observeAll(),
        combine(app.moneyRepository.allCategories, app.profileStore.amountsHidden, app.currency) { c, h, cur -> Triple(c, h, cur) },
    ) { person, (debts, today), entries, accounts, (categories, hidden, currency) ->
        PersonUi(
            person = person,
            ledger = person?.let { PersonLedger(it, debts, today) },
            timeline = entries,
            accounts = accounts.associateBy { it.id },
            categories = categories.associateBy { it.id },
            hidden = hidden,
            currency = currency,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The newest entry id already shown, to spot entries saved from Add entry (for the Undo snackbar). */
    var lastSeenEntryId: Long? = null
    var wasOverdue = false

    fun undoDebt(debtId: Long) = viewModelScope.launch { app.peopleRepository.deleteDebt(debtId) }
    fun undoEntry(entry: Entry) = viewModelScope.launch { app.database.entryDao().delete(entry) }
}

/** A person's screen (Figma "10 · People": Ali 209:6827, Hamza 259:11690, Bilal 283:18951, snackbars 283:18381/18571/18756). */
class PersonFragment : Fragment(R.layout.people_person) {

    private val viewModel: PersonViewModel by viewModels {
        viewModelFactory { initializer { PersonViewModel(requireContext().app, requireArguments().getLong("personId", -1L)) } }
    }

    private var _binding: PeoplePersonBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = PeoplePersonBinding.bind(view)

        ViewCompat.setOnApplyWindowInsetsListener(binding.scroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.content.updatePadding(top = bars.top + dp(20), bottom = bars.bottom + dp(24))
            insets
        }
        binding.scroll.driveStatusScrim()
        binding.topBar.topBack.isVisible = true
        binding.topBar.topBack.setOnClickListener { findNavController().navigateUp() }
        binding.topBar.topAction.setImageResource(R.drawable.ic_pencil_simple)
        binding.topBar.topAction.contentDescription = getString(R.string.people_edit)
        binding.topBar.topAction.setOnClickListener {
            val nav = findNavController()
            if (nav.currentDestination?.id != R.id.personFragment) return@setOnClickListener
            nav.navigate(
                R.id.editPersonFragment,
                bundleOf("personId" to viewModel.personId),
                androidx.navigation.NavOptions.Builder()
                    .setEnterAnim(R.anim.slide_in_right).setExitAnim(R.anim.fade_out)
                    .setPopEnterAnim(R.anim.fade_in).setPopExitAnim(R.anim.slide_out_right)
                    .build(),
            )
        }

        // "Bilal added." after New person opened this screen
        PeopleEvents.takeMessage(viewModel.personId)?.let { EntryUi.snackbar(requireActivity(), it, onUndo = null) }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.ui.collect { if (it != null) show(it) }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun show(ui: PersonUi) {
        val person = ui.person
        val ledger = ui.ledger
        if (person == null || ledger == null || person.isArchived) {
            // Gone (archived from Edit person, or a bad id): leave once
            val nav = findNavController()
            if (nav.currentDestination?.id == R.id.personFragment) nav.navigateUp()
            return
        }
        val ctx = requireContext()
        val first = PersonLedger.firstName(person.name)
        val lent = ledger.direction == DebtDirection.LENT

        binding.topBar.topTitle.text = person.name
        binding.topBar.topSubtitle.text = person.phone
        binding.topBar.topSubtitle.isVisible = person.phone.isNotBlank()

        // Balance
        binding.balanceLabel.text = when {
            ledger.net > 0 -> getString(R.string.people_owes_you_label, first)
            ledger.net < 0 -> getString(R.string.people_you_owe_label, first)
            else -> getString(R.string.people_settled_label, first)
        }
        binding.balanceCurrency.text = ui.currency
        binding.balanceAmount.text = MoneyFormat.amountOrHidden(kotlin.math.abs(ledger.net), ui.hidden)
        showStatus(ledger, ui.timeline, ui.hidden)
        val dir = if (lent) DebtDirection.LENT else DebtDirection.BORROWED
        binding.statOutLabel.setText(if (lent) R.string.people_lent else R.string.people_borrowed)
        binding.statOut.text = ctx.moneyWithCurrency(MoneyFormat.amountOrHidden(ledger.principalOf(dir), ui.hidden), 12, R.color.text_secondary, R.font.geist_medium, ui.currency)
        binding.statIn.text = ctx.moneyWithCurrency(MoneyFormat.amountOrHidden(ledger.repaidOf(dir), ui.hidden), 12, R.color.text_secondary, R.font.geist_medium, ui.currency)

        // Actions: record money with this person pre-filled in Add entry
        binding.actionOutText.setText(if (lent) R.string.people_i_lent else R.string.people_i_borrowed)
        binding.actionInText.setText(if (lent) R.string.people_got_back else R.string.people_i_paid_back)
        binding.actionOut.setOnClickListener {
            Routes.addEntry(this, type = if (lent) EntryType.LENT else EntryType.BORROWED, personId = person.id)
        }
        binding.actionIn.setOnClickListener {
            Routes.addEntry(this, type = if (lent) EntryType.GOT_BACK else EntryType.PAID_BACK, personId = person.id)
        }

        // Installments: one card per open installment plan
        binding.installments.removeAllViews()
        ledger.loans.filter { it.details.debt.frequency != null && !it.isSettled }.forEach { binding.installments.addView(installmentsCard(it, ui)) }

        // Timeline: newest first, opening balance last
        binding.timelineRows.removeAllViews()
        val repaymentInstallment = ledger.debts.flatMap { PersonLedger.firstInstallmentOf(it).entries }.associate { it.key to it.value }
        val debtsById = ledger.debts.associateBy { it.details.debt.id }
        ui.timeline.forEach { binding.timelineRows.addView(timelineRow(it, ui, debtsById, repaymentInstallment)) }
        ledger.opening?.let { binding.timelineRows.addView(openingRow(it, first, ui.hidden)) }
        binding.timeline.isVisible = binding.timelineRows.childCount > 0

        binding.footnote.text = when {
            ledger.loans.isEmpty() -> getString(R.string.people_foot_empty, first)
            lent -> getString(R.string.people_foot_lent, first)
            else -> getString(R.string.people_foot_borrowed)
        }

        announceNewEntry(ui, first)
    }

    /** "Next: PKR 1,500 on 15 Nov", red "Overdue 2 days · PKR 1,000 was due 7 Nov", or "No due date yet". */
    private fun showStatus(ledger: PersonLedger, timeline: List<Entry>, hidden: Boolean) {
        val ctx = requireContext()
        val overdue = ledger.overdue
        val next = ledger.nextDue
        var icon = R.drawable.ic_clock_counter_clockwise
        var color = R.color.text_secondary
        binding.statusText.text = when {
            overdue != null -> {
                icon = R.drawable.ic_warning_circle
                color = R.color.status_error_text
                getString(
                    R.string.people_overdue_line,
                    PeopleText.overdueDays(ctx, ledger.overdueDays),
                    MoneyFormat.amountOrHidden(overdue.second.remainingPaisa, hidden),
                    PeopleText.date(overdue.second.dueDate!!, ledger.today),
                    MoneyFormat.currency,
                )
            }
            next != null -> {
                // Just repaid today: a tick instead of the clock (Figma "Hamza after a repayment")
                val repaidToday = timeline.any { (it.type == EntryType.GOT_BACK || it.type == EntryType.PAID_BACK) && it.date == ledger.today }
                if (repaidToday) icon = R.drawable.ic_check_circle
                getString(R.string.people_next, MoneyFormat.amountOrHidden(next.second.remainingPaisa, hidden), PeopleText.date(next.second.dueDate!!, ledger.today), MoneyFormat.currency)
            }
            ledger.open.isNotEmpty() -> getString(R.string.people_no_due_yet)
            else -> getString(R.string.people_nothing_owed)
        }
        binding.statusIcon.setImageResource(icon)
        binding.statusIcon.imageTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(ctx, color))
        binding.statusText.setTextColor(ContextCompat.getColor(ctx, color))
    }

    private fun installmentsCard(debt: DebtSummary, ui: PersonUi): View {
        val ctx = requireContext()
        val card = PeopleCardInstallmentsBinding.inflate(layoutInflater, binding.installments, false)
        val paid = debt.installments.count { it.state == InstallmentState.PAID }
        card.installmentsTitle.text = getString(R.string.people_installments_title, paid, debt.installments.size)
        val finishedBy = PersonLedger.completedBy(debt)
        val today = LocalDate.now()
        val lent = debt.details.debt.direction == DebtDirection.LENT
        debt.installments.forEach { inst ->
            val row = ItemTaskRowBinding.inflate(layoutInflater, card.installmentRows, false)
            val done = inst.state == InstallmentState.PAID
            row.taskTitle.text = getString(R.string.people_installment, inst.number)
            val due = inst.dueDate
            row.taskMeta.text = when {
                done -> {
                    val by = finishedBy[inst.number]
                    listOfNotNull(
                        by?.let { getString(R.string.people_paid_on, PeopleText.dateOrToday(ctx, it.date, today)) },
                        by?.let { ui.accounts[it.accountId] }?.let { AccountCards.shortName(it.name) },
                    ).joinToString(getString(R.string.dot_separator))
                }
                inst.state == InstallmentState.OVERDUE && due != null -> {
                    val days = ChronoUnit.DAYS.between(due, today).toInt()
                    val date = PeopleText.date(due, today)
                    if (days == 1) getString(R.string.people_was_due_one, date) else getString(R.string.people_was_due, date, days)
                }
                due == null -> getString(R.string.people_no_deadline)
                inst.paidPaisa > 0 -> getString(R.string.people_due_partly, PeopleText.date(due, today), MoneyFormat.amountOrHidden(inst.paidPaisa, ui.hidden), MoneyFormat.currency)
                else -> getString(R.string.people_due_on, PeopleText.dateOrToday(ctx, due, today))
            }
            row.taskMeta.isVisible = row.taskMeta.text.isNotBlank()
            row.taskMeta.setTextColor(ContextCompat.getColor(ctx, when {
                done -> R.color.text_tertiary
                inst.state == InstallmentState.OVERDUE -> R.color.status_error_text
                else -> R.color.text_secondary
            }))
            row.taskAmount.text = PeopleText.money(ctx, inst.amountPaisa, ui.hidden)
            if (done) {
                row.taskTitle.setTextColor(ContextCompat.getColor(ctx, R.color.text_tertiary))
                row.taskAmount.setTextColor(ContextCompat.getColor(ctx, R.color.text_tertiary))
            }
            row.taskCheck.setBackgroundResource(if (done) R.drawable.bg_checkbox_checked else R.drawable.bg_checkbox)
            row.taskCheck.setImageResource(if (done) R.drawable.ic_check else 0)
            row.taskCheck.contentDescription = row.taskTitle.text
            if (!done) {
                // Ticking an installment records its repayment, pre-filled
                val record = View.OnClickListener {
                    Routes.addEntry(
                        this,
                        type = if (lent) EntryType.GOT_BACK else EntryType.PAID_BACK,
                        personId = viewModel.personId,
                        amountPaisa = inst.remainingPaisa,
                    )
                }
                row.taskCheck.setOnClickListener(record)
                row.root.setOnClickListener(record)
            } else {
                row.taskCheck.isClickable = false
            }
            card.installmentRows.addView(row.root)
        }
        return card.root
    }

    private fun timelineRow(entry: Entry, ui: PersonUi, debts: Map<Long, DebtSummary>, repaymentInstallment: Map<Long, Int>): View {
        val ctx = requireContext()
        val today = LocalDate.now()
        val row = PeopleItemTimelineBinding.inflate(layoutInflater, binding.timelineRows, false)
        val dot = getString(R.string.dot_separator)
        val account = ui.accounts[entry.accountId]?.let { AccountCards.shortName(it.name) }
        val date = PeopleText.dateOrToday(ctx, entry.date, today)
        val debt = entry.debtId?.let { debts[it] }

        // Money that comes to me points in (down-left), money that leaves points out (up-right)
        row.icon.setImageResource(when (entry.type) {
            EntryType.LENT, EntryType.PAID_BACK -> R.drawable.ic_arrow_up_right
            EntryType.BORROWED, EntryType.GOT_BACK -> R.drawable.ic_arrow_down_left
            else -> Icons.forEntry(entry.type, entry.categoryId?.let { ui.categories[it] }?.name)
        })
        val parts = mutableListOf<String?>()
        when (entry.type) {
            EntryType.LENT, EntryType.BORROWED -> {
                row.title.setText(if (entry.type == EntryType.LENT) R.string.people_lent else R.string.people_borrowed)
                val plan = debt?.installments.orEmpty()
                if (debt != null && plan.size > 1) {
                    parts += getString(
                        if (debt.details.debt.frequency == Frequency.WEEKLY) R.string.people_weekly_installments else R.string.people_monthly_installments,
                        plan.size,
                    )
                    parts += account
                    parts += date
                } else {
                    parts += getString(R.string.people_one_time)
                    parts += account
                    val due = plan.firstOrNull()?.dueDate
                    parts += if (due != null) getString(R.string.people_due_short, PeopleText.date(due, today)) else date
                }
            }
            EntryType.GOT_BACK, EntryType.PAID_BACK -> {
                row.title.setText(if (entry.type == EntryType.GOT_BACK) R.string.people_got_back else R.string.people_paid_back)
                val number = repaymentInstallment[entry.id]
                if (number != null && (debt?.installments?.size ?: 0) > 1) parts += getString(R.string.people_installment, number)
                parts += account
                parts += date
            }
            else -> {
                val category = entry.categoryId?.let { ui.categories[it] }?.name
                row.title.text = entry.title.ifBlank { category ?: account.orEmpty() }
                parts += category
                parts += getString(R.string.people_tagged)
                parts += date
            }
        }
        row.meta.text = parts.filterNot { it.isNullOrBlank() }.joinToString(dot)
        row.amount.text = when {
            entry.type.balanceSign > 0 -> PeopleText.moneyIn(ctx, entry.amountPaisa, ui.hidden)
            entry.type.balanceSign < 0 -> PeopleText.moneyOut(ctx, entry.amountPaisa, ui.hidden)
            else -> PeopleText.money(ctx, entry.amountPaisa, ui.hidden)
        }
        row.root.setOnClickListener { Routes.entryDetail(this, entry.id) }
        return row.root
    }

    private fun openingRow(opening: DebtSummary, first: String, hidden: Boolean): View {
        val ctx = requireContext()
        val row = PeopleItemTimelineBinding.inflate(layoutInflater, binding.timelineRows, false)
        row.icon.setImageResource(R.drawable.ic_scales)
        row.title.setText(R.string.people_opening_balance)
        val who = if (opening.details.debt.direction == DebtDirection.LENT) getString(R.string.people_they_owed_you, first)
        else getString(R.string.people_you_owed_them, first)
        row.meta.text = getString(R.string.people_before_tailly) + getString(R.string.dot_separator) + who
        row.amount.text = PeopleText.money(ctx, opening.principalPaisa, hidden)
        row.root.isClickable = false
        row.root.background = null
        return row.root
    }

    /**
     * Figma shows a snackbar with Undo after saving from Add entry ("Loan to Ali saved.", "Debt to Sara saved.",
     * "Repayment saved. No longer overdue."). Add entry returns nothing, so spot the new entry here.
     */
    private fun announceNewEntry(ui: PersonUi, first: String) {
        val ledger = ui.ledger ?: return
        // Debts and timeline are separate flows: wait until both include the same debt entries
        val inTimeline = ui.timeline.filter { it.debtId != null }.map { it.id }.toSet()
        val inDebts = ledger.debts.flatMap { d -> d.details.entries.map { it.id } }.toSet()
        if (inTimeline != inDebts) return
        val newest = ui.timeline.maxByOrNull { it.id }
        val seen = viewModel.lastSeenEntryId
        val wasOverdue = viewModel.wasOverdue
        viewModel.lastSeenEntryId = newest?.id ?: 0L
        viewModel.wasOverdue = ledger.overdue != null
        if (seen == null || newest == null || newest.id <= seen) return

        val message = when (newest.type) {
            EntryType.LENT -> getString(R.string.people_loan_saved, first)
            EntryType.BORROWED -> getString(R.string.people_debt_saved, first)
            EntryType.GOT_BACK, EntryType.PAID_BACK ->
                getString(if (wasOverdue && ledger.overdue == null) R.string.people_repayment_saved_clear else R.string.people_repayment_saved)
            else -> getString(R.string.people_entry_saved)
        }
        // Same white pill as the Money screens (EntryUi.snackbar), above the tab bar when it shows
        EntryUi.snackbar(requireActivity(), message) {
            val debtId = newest.debtId
            if ((newest.type == EntryType.LENT || newest.type == EntryType.BORROWED) && debtId != null) viewModel.undoDebt(debtId)
            else viewModel.undoEntry(newest)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()
}
