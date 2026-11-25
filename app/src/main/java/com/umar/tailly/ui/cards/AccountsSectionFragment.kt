package com.umar.tailly.ui.cards

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.databinding.CardsAccountRowBinding
import com.umar.tailly.databinding.CardsAccountsSectionBinding
import com.umar.tailly.ui.common.Routes
import kotlinx.coroutines.launch

/**
 * Money › Accounts (Figma 172:2573), the part below the segmented control.
 * MoneyFragment hosts it in its scrolling page, so nine accounts simply make the page longer (381:23948).
 */
class AccountsSectionFragment : Fragment(R.layout.cards_accounts_section) {

    private val viewModel: CardsViewModel by viewModels {
        viewModelFactory { initializer { CardsViewModel(requireContext().app) } }
    }

    private var _binding: CardsAccountsSectionBinding? = null
    private val binding get() = _binding!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = CardsAccountsSectionBinding.bind(view)

        // Child fragment: Routes navigates from the host (MoneyFragment) so the back stack stays the Money tab's
        val host = parentFragment ?: this
        binding.addAccount.setOnClickListener { Routes.addAccount(host) }
        binding.transfer.setOnClickListener { Routes.addEntry(host, type = EntryType.TRANSFER) }
        binding.balanceCheck.setOnClickListener { Routes.balanceCheck(host) }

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

    private fun show(ui: CardsUi) {
        val ctx = requireContext()
        val host = parentFragment ?: this
        binding.accountCount.text = ui.balances.size.toString()
        binding.rows.removeAllViews()
        ui.balances.forEach { balance ->
            val account = balance.account
            val row = CardsAccountRowBinding.inflate(layoutInflater, binding.rows, false)
            row.rowIcon.setImageDrawable(CardsText.iconDrawable(ctx, account))
            row.rowName.text = account.name
            row.rowMeta.text = CardsText.rowMeta(ctx, account, balance.balancePaisa, ui.today)
            row.rowBalance.text = CardsText.balance(ctx, balance.balancePaisa, ui.hidden)
            row.root.setOnClickListener { Routes.cards(host, account.id) }
            binding.rows.addView(row.root)
        }
        binding.rows.isVisible = ui.balances.isNotEmpty()
        binding.empty.isVisible = ui.balances.isEmpty()
    }
}
