package com.umar.tailly.ui.balance

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Switch
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.viewModels
import com.umar.tailly.R
import com.umar.tailly.data.local.AccountType
import com.umar.tailly.databinding.BalanceEnterSheetBinding
import com.umar.tailly.ui.common.AccountCards
import com.umar.tailly.ui.common.AmountKeypad
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.common.TaillySheet

/**
 * Figma 206:6570 "Balance check · Enter what the bank shows": SheetHeader "What does Meezan show?",
 * the big amount, and the AmountKeypad with Account / Tailly says / As of / Note keys and "Compare".
 * Shown by [BalanceCheckFragment] in its child fragment manager and shares its ViewModel.
 */
class BalanceEnterSheet : TaillySheet() {

    private val viewModel: BalanceCheckViewModel by viewModels(ownerProducer = { requireParentFragment() })

    private var _binding: BalanceEnterSheetBinding? = null
    private val binding get() = _binding!!
    private var keypad: AmountKeypad? = null

    override fun onCreateContent(inflater: LayoutInflater, container: ViewGroup): View =
        BalanceEnterSheetBinding.inflate(inflater, container, false).also { _binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val current = viewModel.ui.value?.current
        if (current == null) { dismiss(); return }
        val account = current.account
        val cash = account.type == AccountType.CASH
        val tailly = MoneyFormat.amount(current.balancePaisa)

        title = if (cash) getString(R.string.balance_sheet_title_cash)
        else getString(R.string.balance_sheet_title, AccountCards.shortName(account.name))
        description = getString(if (cash) R.string.balance_sheet_desc_cash else R.string.balance_sheet_desc)

        val start = binding.enterRoot.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.enterRoot) { v, insets ->
            v.updatePadding(bottom = start + insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom)
            insets
        }

        val pad = AmountKeypad(binding.keypad, binding.amount, allowZero = true)
        pad.helper = getString(R.string.balance_helper_tailly, MoneyFormat.withCode(tailly))
        // Side keys are information here, not pickers
        pad.field(0, getString(R.string.balance_field_account), account.name)
        pad.field(1, getString(R.string.balance_field_tailly), tailly)
        pad.field(2, getString(R.string.balance_field_as_of), getString(R.string.balance_field_today))
        pad.field(3, getString(R.string.balance_field_note), getString(R.string.balance_field_add))
        // Overdrawn bank / credit account: the bank shows a minus balance. Cash can't go below zero.
        // Starts on when Tailly's own balance is already negative, so typing the same number matches.
        binding.overdrawn.isVisible = !cash
        val startNegative = !cash && (savedInstanceState?.getBoolean(KEY_NEGATIVE) ?: (current.balancePaisa < 0))
        pad.negative = startNegative
        binding.overdrawnSwitch.setChecked(startNegative, animate = false)
        binding.overdrawn.setOnClickListener {
            val on = !pad.negative
            pad.negative = on
            binding.overdrawnSwitch.setChecked(on)
        }
        ViewCompat.setAccessibilityDelegate(binding.overdrawn, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Switch::class.java.name
                info.isCheckable = true
                info.isChecked = keypad?.negative == true
            }
        })
        keypad = pad

        pad.setSave(getString(R.string.balance_compare)) {
            // Negative when "Overdrawn (minus)" is on
            val typed = pad.paisa ?: return@setSave
            viewModel.compare(typed)
            dismiss()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        keypad?.let { outState.putBoolean(KEY_NEGATIVE, it.negative) }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        keypad = null
        _binding = null
    }

    companion object {
        const val TAG = "balanceEnter"
        private const val KEY_NEGATIVE = "negative"
    }
}
