package com.umar.tailly.ui.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.lifecycle.lifecycleScope
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.databinding.SettingsLimitSheetBinding
import com.umar.tailly.ui.common.TaillySheet
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** "Monthly limit" amount for Spending room. Whole rupees; saved as paisa. */
class LimitSheet : TaillySheet() {

    private var _b: SettingsLimitSheetBinding? = null
    private val b get() = _b!!

    override fun onCreateContent(inflater: LayoutInflater, container: ViewGroup): View =
        SettingsLimitSheetBinding.inflate(inflater, container, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val store = requireContext().app.profileStore
        viewLifecycleOwner.lifecycleScope.launch {
            title = getString(R.string.settings_monthly_limit) + " (" + store.currency.first() + ")"
            if (savedInstanceState == null) {
                store.spendingLimitPaisa.first()?.let { b.amountField.setText((it / 100).toString()) }
                b.amountField.setSelection(b.amountField.text.length)
            }
        }
        b.amountField.requestFocus()
        showKeyboard()
        b.amountField.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) { save(); true } else false
        }
        b.save.setOnClickListener { save() }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    private fun save() {
        val rupees = b.amountField.text.toString().filter { it.isDigit() }.toLongOrNull() ?: return
        if (rupees <= 0) return
        val store = requireContext().app.profileStore
        lifecycleScope.launch {
            store.setSpendingLimit(rupees * 100)
            dismiss()
        }
    }
}
