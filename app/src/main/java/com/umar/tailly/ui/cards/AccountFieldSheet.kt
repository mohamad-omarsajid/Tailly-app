package com.umar.tailly.ui.cards

import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.setFragmentResult
import com.umar.tailly.R
import com.umar.tailly.databinding.CardsFieldSheetBinding
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.common.ProviderChips
import com.umar.tailly.ui.common.Providers
import com.umar.tailly.ui.common.TaillySheet

/**
 * Edits one Add account field key: Name, Used for, Note (text) or Icon (the six icon buttons).
 * Sends the new value back with a fragment result ([RESULT]) to the sheet that opened it.
 */
class AccountFieldSheet : TaillySheet() {

    private var _b: CardsFieldSheetBinding? = null
    private val b get() = _b!!

    private val field get() = requireArguments().getString(ARG_FIELD)!!

    override fun onCreateContent(inflater: LayoutInflater, container: ViewGroup): View =
        CardsFieldSheetBinding.inflate(inflater, container, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val value = requireArguments().getString(ARG_VALUE).orEmpty()
        when (field) {
            FIELD_ICON -> {
                title = getString(R.string.cards_icon)
                b.input.isVisible = false
                b.icons.isVisible = true
                b.done.isVisible = false
                AccountChoices.icons(b.icons, value) { send(it) }
            }
            else -> {
                title = getString(
                    when (field) {
                        FIELD_NAME -> R.string.cards_name
                        FIELD_USED_FOR -> R.string.cards_used_for
                        else -> R.string.cards_note
                    },
                )
                b.input.setHint(
                    when (field) {
                        FIELD_NAME -> R.string.cards_name_hint
                        FIELD_USED_FOR -> R.string.cards_used_for_hint
                        else -> R.string.cards_note_hint
                    },
                )
                if (field == FIELD_NAME) {
                    ProviderChips.fill(b.providers, MoneyFormat.currency, hide = emptySet()) { p ->
                        send(p.name, icon = Providers.iconFor(p.kind))
                    }
                    b.providers.isVisible = b.providers.childCount > 0
                }
                if (field != FIELD_NAME) b.input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                if (savedInstanceState == null) b.input.setText(value)
                b.input.setSelection(b.input.text.length)
                b.input.setOnEditorActionListener { _, action, _ ->
                    if (action == EditorInfo.IME_ACTION_DONE) { send(b.input.text.toString().trim()); true } else false
                }
                b.done.setOnClickListener { send(b.input.text.toString().trim()) }
                b.input.requestFocus()
                dialog?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    /** [icon]: a picked provider also sets the account's icon (phone for a wallet, bank for a bank). */
    private fun send(value: String, icon: String? = null) {
        setFragmentResult(RESULT, bundleOf(ARG_FIELD to field, ARG_VALUE to value, ARG_ICON to icon))
        dismiss()
    }

    companion object {
        const val RESULT = "cards_account_field"
        const val ARG_FIELD = "field"
        const val ARG_VALUE = "value"
        const val ARG_ICON = "providerIcon"
        const val FIELD_NAME = "name"
        const val FIELD_ICON = "icon"
        const val FIELD_USED_FOR = "usedFor"
        const val FIELD_NOTE = "note"

        fun newInstance(field: String, value: String) =
            AccountFieldSheet().apply { arguments = bundleOf(ARG_FIELD to field, ARG_VALUE to value) }
    }
}
