package com.umar.tailly.ui.auth

import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import androidx.fragment.app.activityViewModels
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.umar.tailly.R
import com.umar.tailly.databinding.AuthSheetAddAccountBinding
import androidx.core.view.isVisible
import com.umar.tailly.ui.cards.AccountDetailsSheet
import com.umar.tailly.ui.common.AmountKeypad
import com.umar.tailly.ui.common.Providers
import com.umar.tailly.ui.common.TaillySheet
import com.umar.tailly.ui.common.dp

/**
 * First launch · Add account (opening balance), Figma 194:6310.
 * "Add JazzCash" / "How much is in it today?", the big amount, and the AmountKeypad with
 * Name · Icon · Used for · Note keys. Also opens for an account already added (tap its row) to edit or remove it.
 */
class AddAccountSheet : TaillySheet() {

    companion object { const val TAG = "add_account" }

    private val vm: SetupViewModel by activityViewModels()
    private var _b: AuthSheetAddAccountBinding? = null
    private val b get() = _b!!
    private lateinit var pad: AmountKeypad
    private lateinit var draft: AccountDraft

    override fun onCreateContent(inflater: LayoutInflater, container: ViewGroup): View =
        AuthSheetAddAccountBinding.inflate(inflater, container, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val start = vm.draftBeingEdited()
        if (start == null) { dismiss(); return }
        draft = start
        val editing = vm.editingIndex >= 0

        description = getString(R.string.auth_add_account_description)
        // An opening balance may be 0 (an empty wallet), so Save stays on even with no amount typed
        pad = AmountKeypad(b.keypad, b.amount, initialPaisa = draft.openingPaisa.takeIf { it > 0 }) { b.keypad.save.isEnabled = true }
        pad.currency = vm.currency
        pad.helper = getString(R.string.auth_add_account_helper)
        pad.setSave(getString(if (editing) R.string.auth_save_account else R.string.auth_add_account_save)) { save() }
        b.keypad.save.setOnClickListener { save() }
        if (editing) {
            headerAction(R.drawable.ic_trash, getString(R.string.auth_remove_account)) {
                vm.removeEditing()
                dismiss()
            }
        }
        AccountDetailsSheet.listen(this) { v ->
            draft = draft.copy(mobileNumber = v.mobile, accountNumber = v.account, iban = v.iban)
            refreshFields()
        }
        refreshFields()
    }

    private fun details() = AccountDetailsSheet.Values(draft.mobileNumber, draft.accountNumber, draft.iban)

    private fun refreshFields() {
        // Wallet: Mobile number; bank: Account number / IBAN; cash and others: no details row
        val kind = Providers.kindFor(draft.name, draft.icon)
        b.details.isVisible = kind != null
        if (kind != null) {
            b.details.text = details().keepOnly(kind).buttonText(requireContext(), kind)
            b.details.setOnClickListener { AccountDetailsSheet.show(this, kind, details().keepOnly(kind)) }
        }
        // Re-opening an account already in the list edits it: "Edit Cash", not "Add Cash"
        title = getString(if (vm.editingIndex >= 0) R.string.auth_edit_account_title else R.string.auth_add_account_title, draft.name)
        pad.field(0, getString(R.string.auth_field_name), draft.name) {
            askText(R.string.auth_field_name, draft.name, InputType.TYPE_TEXT_FLAG_CAP_WORDS) { text ->
                if (text.isNotBlank()) draft = draft.copy(name = text.trim().take(40))
            }
        }
        // Icon: the full picker (dozens of icons, or your own letters like "J"), not just the next of five
        pad.field(1, getString(R.string.auth_field_icon), com.umar.tailly.ui.cards.CardsText.iconText(requireContext(), draft.icon)) {
            com.umar.tailly.ui.cards.IconPickerSheet.show(this, draft.icon) { picked ->
                draft = draft.copy(icon = picked)
                refreshFields()
            }
        }
        pad.field(2, getString(R.string.auth_field_used_for), draft.usedFor.ifBlank { getString(R.string.auth_field_add) }) {
            askText(R.string.auth_field_used_for, draft.usedFor, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) { draft = draft.copy(usedFor = it.trim()) }
        }
        pad.field(3, getString(R.string.auth_field_note), draft.note.ifBlank { getString(R.string.auth_field_add) }) {
            askText(R.string.auth_field_note, draft.note, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) { draft = draft.copy(note = it.trim()) }
        }
    }

    /** A small text dialog for the Name / Used for / Note keys. */
    private fun askText(label: Int, current: String, capFlag: Int, onDone: (String) -> Unit) {
        val ctx = requireContext()
        val pad16 = ctx.dp(16)
        val input = EditText(ctx).apply {
            setText(current)
            setSelection(current.length)
            inputType = InputType.TYPE_CLASS_TEXT or capFlag
            setTextAppearance(R.style.TextAppearance_Tailly_BodyLg)
            setBackgroundResource(R.drawable.auth_bg_field)
            setPadding(pad16 * 3 / 4, 0, pad16 * 3 / 4, 0)
            minHeight = ctx.dp(54)
            if (android.os.Build.VERSION.SDK_INT >= 29) setTextCursorDrawable(R.drawable.auth_cursor)
        }
        val box = FrameLayout(ctx).apply {
            setPadding(pad16 + pad16 / 2, pad16 / 2, pad16 + pad16 / 2, 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(label)
            .setView(box)
            .setPositiveButton(R.string.auth_dialog_save) { _, _ -> onDone(input.text.toString()); refreshFields() }
            .setNegativeButton(R.string.auth_dialog_cancel, null)
            .show()
        input.requestFocus()
    }

    private fun save() {
        // Only the details that fit what the account is now (its icon or name may have changed since)
        val kept = details().keepOnly(Providers.kindFor(draft.name, draft.icon))
        vm.save(draft.copy(openingPaisa = pad.paisa ?: 0L, mobileNumber = kept.mobile, accountNumber = kept.account, iban = kept.iban))
        dismiss()
    }

    /** A typed amount on a new account would be lost by closing (an edit keeps its saved draft). */
    override fun hasUnsavedInput(): Boolean =
        vm.editingIndex < 0 && ::pad.isInitialized && (pad.paisa ?: 0L) > 0L

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
