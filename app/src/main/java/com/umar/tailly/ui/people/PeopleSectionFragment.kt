package com.umar.tailly.ui.people

import android.os.Bundle
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.umar.tailly.R
import com.umar.tailly.TaillyApp
import com.umar.tailly.app
import com.umar.tailly.databinding.PeopleItemPersonBinding
import com.umar.tailly.databinding.PeopleSectionBinding
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.common.Names
import com.umar.tailly.ui.common.Routes
import com.umar.tailly.ui.common.moneyWithCurrency
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

/** What Money › People shows: every active person, sorted overdue first, then soonest due. */
data class PeopleSectionUi(
    val people: List<PersonLedger>,
    /** "Hide amounts" (Home's eye button) applies here too. */
    val hidden: Boolean = false,
    /** Chosen currency code; part of the state so a change redraws the screen. */
    val currency: String = MoneyFormat.currency,
) {
    /** The same rule Home uses (DebtMath.totals), so the two screens can't disagree. */
    private val totals get() = com.umar.tailly.data.people.DebtMath.totals(people.flatMap { it.debts })
    val owedToMe: Long get() = totals.owedToMePaisa
    val iOwe: Long get() = totals.iOwePaisa
    val overdueCount: Int get() = people.count { it.overdue != null }
    /** Same rule as Home's People card: people with something still owed either way (settled people don't count). */
    val openCount: Int get() = people.count { it.open.isNotEmpty() }
}

class PeopleSectionViewModel(app: TaillyApp) : ViewModel() {
    // Overdue is worked out for a date: follow Today, which moves on at midnight
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val ui: StateFlow<PeopleSectionUi?> = combine(
        app.peopleRepository.activePeople,
        com.umar.tailly.ui.common.Today.flow.flatMapLatest { day -> app.peopleRepository.allDebts(day).map { it to day } },
        app.profileStore.amountsHidden,
        app.currency,
    ) { people, (debts, today), hidden, currency ->
        val byPerson = debts.groupBy { it.details.debt.personId }
        PeopleSectionUi(
            people.map { PersonLedger(it, byPerson[it.id].orEmpty(), today) }
                .sortedWith(compareBy({ it.sortKey }, { it.person.name.lowercase() })),
            hidden = hidden,
            currency = currency,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

/** Money › People (Figma 172:2716 and empty 248:9780). Hosted by MoneyFragment below the segmented control. */
class PeopleSectionFragment : Fragment(R.layout.people_section) {

    private val viewModel: PeopleSectionViewModel by viewModels {
        viewModelFactory { initializer { PeopleSectionViewModel(requireContext().app) } }
    }

    private var _binding: PeopleSectionBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = PeopleSectionBinding.bind(view)
        binding.addPerson.setOnClickListener { Routes.newPerson(host()) }
        binding.emptyAdd.setOnClickListener { Routes.newPerson(host()) }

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

    /** Navigate from the Money tab itself (a child fragment shares its NavController). */
    private fun host(): Fragment = parentFragment ?: this

    private fun show(ui: PeopleSectionUi) {
        val ctx = requireContext()
        val empty = ui.people.isEmpty()
        binding.empty.isVisible = empty
        binding.totals.isVisible = !empty
        binding.peopleCard.isVisible = !empty
        if (empty) return

        binding.owedToMe.text = ctx.moneyWithCurrency(MoneyFormat.amountOrHidden(ui.owedToMe, ui.hidden), 12, R.color.text_secondary, R.font.geist_medium, ui.currency)
        binding.iOwe.text = ctx.moneyWithCurrency(MoneyFormat.amountOrHidden(ui.iOwe, ui.hidden), 12, R.color.text_secondary, R.font.geist_medium, ui.currency)
        // Everyone settled: "Nothing owed right now" rather than "0 people"
        val count = if (ui.openCount == 0) getString(R.string.people_nothing_owed)
        else resources.getQuantityString(R.plurals.people_count, ui.openCount, ui.openCount)
        binding.totalsFootnote.text = if (ui.overdueCount > 0) getString(R.string.people_overdue_count, count, ui.overdueCount) else count

        binding.peopleCount.text = ui.people.size.toString()
        binding.rows.removeAllViews()
        ui.people.forEach { ledger ->
            val row = PeopleItemPersonBinding.inflate(layoutInflater, binding.rows, false)
            row.avatar.text = Names.initials(ledger.person.name)
            row.name.text = ledger.person.name
            val (meta, late) = PeopleText.personMeta(ctx, ledger)
            row.meta.text = meta
            row.meta.setTextColor(ContextCompat.getColor(ctx, if (late) R.color.status_error_text else R.color.text_secondary))
            row.amount.text = MoneyFormat.money(kotlin.math.abs(ledger.net), ui.hidden)
            row.amountLabel.setText(when {
                ledger.net > 0 -> R.string.people_owes_you
                ledger.net < 0 -> R.string.people_you_owe
                else -> R.string.people_settled
            })
            row.root.setOnClickListener { Routes.person(host(), ledger.person.id) }
            binding.rows.addView(row.root)
        }
    }
}
