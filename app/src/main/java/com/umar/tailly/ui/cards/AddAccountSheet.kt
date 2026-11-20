package com.umar.tailly.ui.cards

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.lifecycleScope
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.AccountColour
import com.umar.tailly.databinding.CardsAddAccountSheetBinding
import com.umar.tailly.ui.common.AmountKeypad
import com.umar.tailly.ui.common.TaillySheet
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Money · Add account (Figma 264:12507): "Add NayaPay" / "How much is in it today?",
 * the opening balance on the AmountKeypad, field keys Name, Icon, Used for, Note, and "Add account".
 * The opening balance is the account's openingBalancePaisa (not an income entry).
 */
class AddAccountSheet : TaillySheet() {

    private var _b: CardsAddAccountSheetBinding? = null
    private val b get() = _b!!
    private lateinit var pad: AmountKeypad

    private var name = ""
    private var icon = "bank"
    private var usedFor = ""
    private var note = ""
    private var saving = false

    override fun onCreateContent(inflater: LayoutInflater, container: ViewGroup): View =
        CardsAddAccountSheetBinding.inflate(inflater, container, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        savedInstanceState?.let {
            name = it.getString(STATE_NAME, "")
            icon = it.getString(STATE_ICON, "bank")
            usedFor = it.getString(STATE_USED_FOR, "")
            note = it.getString(STATE_NOTE, "")
        }
        description = getString(R.string.cards_how_much_today)

        // onChange runs once inside the AmountKeypad constructor, before pad is assigned
        pad = AmountKeypad(b.keypad, b.amount, allowZero = true) { if (::pad.isInitialized) refresh() }
        pad.helper = getString(R.string.cards_opening_helper)
        pad.setSave(getString(R.string.cards_add_account)) { save() }

        childFragmentManager.setFragmentResultListener(AccountFieldSheet.RESULT, viewLifecycleOwner) { _, result ->
            val value = result.getString(AccountFieldSheet.ARG_VALUE).orEmpty()
            when (result.getString(AccountFieldSheet.ARG_FIELD)) {
                AccountFieldSheet.FIELD_NAME -> name = value
                AccountFieldSheet.FIELD_ICON -> icon = value.ifEmpty { icon }
                AccountFieldSheet.FIELD_USED_FOR -> usedFor = value
                AccountFieldSheet.FIELD_NOTE -> note = value
            }
            refresh()
        }
        refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_NAME, name)
        outState.putString(STATE_ICON, icon)
        outState.putString(STATE_USED_FOR, usedFor)
        outState.putString(STATE_NOTE, note)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    private fun refresh() {
        if (_b == null) return
        title = if (name.isBlank()) getString(R.string.cards_add_account) else getString(R.string.cards_add_named, name)
        val add = getString(R.string.cards_field_add)
        pad.field(0, getString(R.string.cards_name), name.ifBlank { add }) { edit(AccountFieldSheet.FIELD_NAME, name) }
        pad.field(1, getString(R.string.cards_icon), getString(CardsText.iconLabel(icon))) { edit(AccountFieldSheet.FIELD_ICON, icon) }
        pad.field(2, getString(R.string.cards_used_for), usedFor.ifBlank { add }) { edit(AccountFieldSheet.FIELD_USED_FOR, usedFor) }
        pad.field(3, getString(R.string.cards_note), note.ifBlank { add }) { edit(AccountFieldSheet.FIELD_NOTE, note) }
    }

    private fun edit(field: String, value: String) {
        if (childFragmentManager.findFragmentByTag(FIELD_TAG) != null) return
        AccountFieldSheet.newInstance(field, value).show(childFragmentManager, FIELD_TAG)
    }

    private fun save() {
        val opening = pad.paisa ?: return
        if (name.isBlank()) {
            edit(AccountFieldSheet.FIELD_NAME, name)
            return
        }
        if (saving) return
        saving = true
        val app = requireContext().app
        lifecycleScope.launch {
            withContext(NonCancellable) {
                val dao = app.database.accountDao()
                val existing = dao.observeAll().first()
                dao.insert(
                    Account(
                        name = name.trim(),
                        type = CardsText.typeFor(icon),
                        openingBalancePaisa = opening,
                        colour = nextColour(existing),
                        icon = icon,
                        usedFor = usedFor.trim(),
                        note = note.trim(),
                    ),
                )
            }
            dismiss()
        }
    }

    /** The card colour used least so far, so a new card stands out in the stack. */
    private fun nextColour(existing: List<Account>): AccountColour {
        val active = existing.filter { !it.isArchived }
        return AccountColour.values().minBy { c -> active.count { it.colour == c } }
    }

    companion object {
        private const val FIELD_TAG = "cards_field"
        private const val STATE_NAME = "name"
        private const val STATE_ICON = "icon"
        private const val STATE_USED_FOR = "usedFor"
        private const val STATE_NOTE = "note"
    }
}
