package com.umar.tailly.ui.balance

import androidx.activity.addCallback
import android.os.Bundle
import android.view.View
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
import androidx.navigation.fragment.findNavController
import com.google.android.material.snackbar.Snackbar
import com.umar.tailly.R
import com.umar.tailly.ui.common.staggerIn
import com.umar.tailly.app
import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.AccountType
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.databinding.BalanceCheckBinding
import com.umar.tailly.databinding.ItemEntryRowBinding
import com.umar.tailly.ui.common.AccountCards
import com.umar.tailly.ui.common.dp
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.common.Routes
import com.umar.tailly.ui.common.driveStatusScrim
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * Balance check (Figma "9 · Balance check"): one step per active account, then All checked.
 * "It's different" opens [BalanceEnterSheet] (the amount keypad) to type what the bank app shows.
 */
class BalanceCheckFragment : Fragment(R.layout.balance_check) {

    private val viewModel: BalanceCheckViewModel by viewModels {
        viewModelFactory { initializer { BalanceCheckViewModel(requireContext().app, arguments?.getLong("accountId", -1L) ?: -1L) } }
    }

    /** The step on screen (index, phase): a change animates. */
    private var shownStep: Pair<Int, CheckPhase>? = null

    private var _binding: BalanceCheckBinding? = null
    private val binding get() = _binding!!

    /** The account the card on screen shows, so we don't rebuild it on every balance tick. */
    private var cardKey: Any? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = BalanceCheckBinding.bind(view)
        viewModel // create it now: a restored BalanceEnterSheet looks it up from this fragment

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.content.updatePadding(top = bars.top + dp(20))
            binding.bottom.updatePadding(bottom = bars.bottom + dp(12))
            insets
        }
        binding.scroll.driveStatusScrim()

        binding.topBar.topTitle.setText(R.string.balance_title)
        binding.topBar.topAction.isVisible = false
        // Back steps back inside the check ("It's different" → ask again); only then leaves.
        // Accounts already confirmed stay checked either way.
        val back = { if (!viewModel.back()) findNavController().navigateUp() }
        binding.topBar.topBack.setOnClickListener { back() }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner) { back() }
        binding.optionEntry.setOnClickListener { viewModel.selectFix(CheckFix.ENTRY) }
        binding.optionAdjust.setOnClickListener { viewModel.selectFix(CheckFix.ADJUST) }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.ui.collect { if (it != null) show(it) }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
        shownStep = null
        cardKey = null
    }

    private fun show(ui: BalanceCheckUi) {
        val done = ui.phase == CheckPhase.DONE
        val asking = ui.phase == CheckPhase.ASK
        val different = ui.phase == CheckPhase.DIFFERENT

        // A new step (next account, "It's different", All checked) rises in instead of snapping
        val step = ui.index to ui.phase
        if (shownStep != null && shownStep != step) binding.content.staggerIn(max = 4)
        shownStep = step

        binding.topBar.topBack.isVisible = !done
        val current = ui.current
        binding.topBar.topSubtitle.isVisible = !done && current != null
        if (current != null) {
            binding.topBar.topSubtitle.text = getString(R.string.balance_step, ui.index + 1, ui.total, current.account.name)
        }

        binding.checkHeader.isVisible = (asking || different) && current != null
        binding.cardHost.isVisible = asking && current != null
        binding.diffGroup.isVisible = different && current != null
        binding.doneGroup.isVisible = done
        binding.secondaryButton.isVisible = asking

        if (current != null && (asking || different)) drawProgress(ui)
        when {
            done -> showDone(ui)
            asking && current != null -> showAsk(ui)
            different && current != null -> showDifference(ui)
        }
    }

    // ── One account: It matches / It's different (206:6528, 270:16293) ──

    private fun showAsk(ui: BalanceCheckUi) {
        val current = ui.current!!
        val account = current.account
        val short = AccountCards.shortName(account.name)
        val cash = account.type == AccountType.CASH
        val amount = MoneyFormat.withCode(MoneyFormat.amount(current.balancePaisa))

        binding.checkTitle.text = when {
            cash -> getString(R.string.balance_ask_title_cash)
            ui.index == 0 -> getString(R.string.balance_ask_title_first)
            else -> getString(R.string.balance_ask_title, short)
        }
        val prefix = ui.previous?.let { (prev, outcome) ->
            val name = AccountCards.shortName(prev.name)
            getString(if (outcome == CheckOutcome.Matched) R.string.balance_prev_matched else R.string.balance_prev_fixed, name) + " "
        }
        binding.checkDescription.text = if (prefix == null) {
            if (cash) getString(R.string.balance_ask_cash, amount) else getString(R.string.balance_ask_open, short, amount)
        } else {
            prefix + if (cash) getString(R.string.balance_ask_cash_next, amount) else getString(R.string.balance_ask_open_next, short, amount)
        }

        // AccountCard: rebuild only when the account or what it shows changes
        val key = Triple(account, current.balancePaisa, ui.today)
        if (key != cardKey) {
            cardKey = key
            binding.cardHost.removeAllViews()
            binding.cardHost.addView(AccountCards.bind(layoutInflater, binding.cardHost, current, ui.today, revealed = true)) // the balance is what is being checked
        }

        binding.primaryButton.setText(R.string.balance_it_matches)
        binding.primaryButton.setOnClickListener { viewModel.matches() }
        binding.secondaryButton.setOnClickListener {
            if (childFragmentManager.findFragmentByTag(BalanceEnterSheet.TAG) == null) {
                BalanceEnterSheet().show(childFragmentManager, BalanceEnterSheet.TAG)
            }
        }
    }

    // ── Difference, fix it (206:6671, 270:16351) ──

    private fun showDifference(ui: BalanceCheckUi) {
        val current = ui.current!!
        val account = current.account
        val diff = ui.differencePaisa
        val gap = MoneyFormat.withCode(MoneyFormat.amount(abs(diff)))
        val less = diff < 0
        val cash = account.type == AccountType.CASH
        val yours = MoneyFormat.withCode(MoneyFormat.amount(ui.typedPaisa ?: 0L))
        val shortName = AccountCards.shortName(account.name)
        // The headline says WHO has less: "You have PKR 100 less than Tailly says".
        // ("PKR 100 less than Tailly" left the reader to work out which side was short.)
        val headline = getString(
            when {
                less && cash -> R.string.balance_headline_less_cash
                less -> R.string.balance_headline_less_bank
                cash -> R.string.balance_headline_more_cash
                else -> R.string.balance_headline_more_bank
            },
            gap,
        )

        binding.checkTitle.text = headline
        binding.checkDescription.setText(if (less) R.string.balance_less_desc else R.string.balance_more_desc)
        binding.compareTailly.text = MoneyFormat.amount(current.balancePaisa)
        binding.compareYours.text = MoneyFormat.amount(ui.typedPaisa ?: 0L)
        binding.compareYoursLabel.setText(if (cash) R.string.balance_compare_yours_cash else R.string.balance_compare_yours)
        binding.compareResult.text = getString(if (less) R.string.balance_less else R.string.balance_more, gap)

        val entry = ui.fix == CheckFix.ENTRY
        binding.radioEntry.setImageResource(if (entry) R.drawable.balance_radio_on else R.drawable.balance_radio_off)
        binding.radioAdjust.setImageResource(if (entry) R.drawable.balance_radio_off else R.drawable.balance_radio_on)
        binding.optionEntry.isSelected = entry
        binding.optionAdjust.isSelected = !entry
        // Each choice is something the user can answer about themselves, with what Tailly will then do:
        //   "I know what it was"          → you add the missing PKR 100 spend yourself
        //   "I don't know where it went"  → Tailly's balance is set to PKR 3,400
        binding.optionEntryTitle.setText(R.string.balance_know_title)
        binding.optionEntrySub.text = getString(if (less) R.string.balance_know_sub_out else R.string.balance_know_sub_in, gap, shortName)
        binding.optionAdjustTitle.setText(if (less) R.string.balance_unknown_title_out else R.string.balance_unknown_title_in)
        binding.optionAdjustSub.text = getString(R.string.balance_unknown_sub, shortName, yours)
        // One short line under the choices: what the second one leaves behind
        binding.fixExplain.setText(R.string.balance_fix_note)

        // The button says what it will do, with the number, instead of "Continue"
        binding.primaryButton.text = if (entry) getString(R.string.balance_do_entry) else getString(R.string.balance_do_adjust, yours)
        binding.primaryButton.setOnClickListener {
            if (ui.fix == CheckFix.ENTRY) {
                viewModel.startEntryFix()
                Routes.addEntry(
                    this,
                    type = if (less) EntryType.EXPENSE else EntryType.INCOME,
                    accountId = account.id,
                    amountPaisa = abs(diff),
                    fromBalanceCheck = true,
                )
            } else {
                viewModel.recordAdjustment {
                    view?.let { Snackbar.make(it, R.string.balance_adjust_failed, Snackbar.LENGTH_SHORT).show() }
                }
            }
        }
    }

    // ── All checked (206:6734) ──

    private fun showDone(ui: BalanceCheckUi) {
        val ctx = requireContext()
        val n = ui.results.size
        binding.doneTitle.text = resources.getQuantityString(R.plurals.balance_all_checked, n, n)

        val matched = ui.results.count { it.second == CheckOutcome.Matched }
        val fixed = n - matched
        val summary = when {
            n == 0 -> ""
            fixed == 0 -> getString(R.string.balance_summary_all_matched)
            matched == 0 -> getString(R.string.balance_summary_all_fixed)
            else -> getString(
                R.string.balance_summary_mixed,
                numberWord(ctx, matched, capital = true),
                resources.getQuantityString(R.plurals.balance_summary_fixed, fixed, numberWord(ctx, fixed)),
            )
        }
        val next = ui.nextCheck?.let {
            getString(R.string.balance_summary_next, it.format(DateTimeFormatter.ofPattern("EEEE d MMM", Locale.ENGLISH)))
        }
        binding.doneSummary.text = listOfNotNull(summary.ifEmpty { null }, next).joinToString(" ")
        binding.doneSummary.isVisible = binding.doneSummary.text.isNotEmpty()

        binding.resultRows.removeAllViews()
        ui.results.forEach { (balance, outcome) ->
            val row = ItemEntryRowBinding.inflate(layoutInflater, binding.resultRows, false)
            row.root.background = null
            row.entryIcon.setImageDrawable(com.umar.tailly.ui.cards.CardsText.iconDrawable(requireContext(), balance.account))
            row.entryTitle.text = balance.account.name
            row.entryMeta.text = when (outcome) {
                CheckOutcome.Matched -> getString(R.string.balance_result_matched)
                CheckOutcome.EntryAdded -> getString(R.string.balance_result_entry)
                is CheckOutcome.Adjusted -> getString(
                    R.string.balance_result_adjusted,
                    getString(
                        if (outcome.signedPaisa < 0) R.string.balance_signed_out else R.string.balance_signed_in,
                        MoneyFormat.withCode(MoneyFormat.amount(abs(outcome.signedPaisa))),
                    ),
                )
            }
            row.entryAmount.text = MoneyFormat.money(balance.balancePaisa)
            binding.resultRows.addView(row.root)
        }

        binding.primaryButton.setText(R.string.balance_done)
        binding.primaryButton.setOnClickListener { findNavController().navigateUp() }
    }

    /** CheckHeader progress: one 4dp bar per account, 6 apart; brand up to the current one. */
    private fun drawProgress(ui: BalanceCheckUi) {
        val bar = binding.progress
        if (bar.childCount != ui.total) {
            bar.removeAllViews()
            repeat(ui.total) { i ->
                bar.addView(View(requireContext()), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                    if (i > 0) marginStart = dp(6)
                })
            }
        }
        for (i in 0 until bar.childCount) {
            bar.getChildAt(i).setBackgroundResource(if (i <= ui.index) R.drawable.balance_progress_on else R.drawable.balance_progress_off)
        }
    }

}
