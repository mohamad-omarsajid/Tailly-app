package com.umar.tailly.ui.settings

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.databinding.SettingsSpendingRoomBinding
import com.umar.tailly.ui.common.MoneyFormat
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Settings · Spending room (361:22043), opened with Routes.spendingRoomSettings.
 * No limit / Monthly limit, the limit amount (sheet), and "Hold back unpaid must-pays".
 */
class SpendingRoomFragment : Fragment(R.layout.settings_spending_room) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = SettingsSpendingRoomBinding.bind(view)
        val store = requireContext().app.profileStore
        settingsInsets(binding.scroll, binding.content)
        binding.topBar.settings(this, getString(R.string.settings_spending_room))

        binding.noLimit.bind(getString(R.string.settings_no_limit), false) {
            viewLifecycleOwner.lifecycleScope.launch { store.setSpendingLimit(null) }
        }
        binding.monthly.bind(getString(R.string.settings_monthly_limit), false) {
            viewLifecycleOwner.lifecycleScope.launch {
                if (store.spendingLimitPaisa.first() == null) LimitSheet().show(childFragmentManager, "limit")
            }
        }
        binding.limitRow.bind(R.drawable.ic_money, getString(R.string.settings_monthly_limit)) {
            LimitSheet().show(childFragmentManager, "limit")
        }
        binding.holdBack.bind(getString(R.string.settings_hold_back_must_pays)) {
            viewLifecycleOwner.lifecycleScope.launch { store.setHoldBackMustPays(it) }
        }

        collectWhileStarted(combine(store.currency, store.spendingLimitPaisa) { c, l -> c to l }) { (currency, limit) ->
            binding.noLimit.root.isSelected = limit == null
            binding.monthly.root.isSelected = limit != null
            binding.limitRow.root.isVisible = limit != null
            if (limit != null) binding.limitRow.setValue(MoneyFormat.withCode(MoneyFormat.amount(limit), currency))
        }
        collectWhileStarted(store.holdBackMustPays) { binding.holdBack.show(it) }
    }
}
