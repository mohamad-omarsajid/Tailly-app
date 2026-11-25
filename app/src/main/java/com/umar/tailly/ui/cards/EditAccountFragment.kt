package com.umar.tailly.ui.cards

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.setFragmentResult
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.AccountColour
import com.umar.tailly.data.local.AccountType
import com.umar.tailly.databinding.CardsEditFragmentBinding
import com.umar.tailly.ui.common.Providers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Cards · Edit account (Figma 264:12620): name, icon, card colour, used for.
 * Save changes goes back to Cards, which shows "Account updated." with Undo.
 * Archive account: archived when it has entries (old entries keep it), deleted when it has none.
 */
class EditAccountFragment : Fragment(R.layout.cards_edit_fragment) {

    private var _binding: CardsEditFragmentBinding? = null
    private val binding get() = _binding!!

    private var account: Account? = null
    private var icon: String = "bank"
    private var colour: AccountColour = AccountColour.ORANGE
    private var hasEntries = true
    private var busy = false
    /** Optional details being edited (saved with Save changes). */
    private var details = AccountDetailsSheet.Values()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = CardsEditFragmentBinding.bind(view)

        val top = binding.content.paddingTop
        val bottom = binding.content.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.scroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            binding.content.updatePadding(top = top + bars.top, bottom = bottom + bars.bottom)
            insets
        }

        binding.topBar.topBack.isVisible = true
        binding.topBar.topBack.setOnClickListener { findNavController().navigateUp() }
        binding.topBar.topTitle.setText(R.string.cards_edit_account)
        binding.topBar.topSubtitle.isVisible = false
        binding.topBar.topAction.isVisible = false

        if (savedInstanceState != null) {
            icon = savedInstanceState.getString(STATE_ICON, icon)
            colour = AccountColour.valueOf(savedInstanceState.getString(STATE_COLOUR, colour.name))
            details = AccountDetailsSheet.Values.from(savedInstanceState)
        }
        AccountDetailsSheet.listen(this) { details = it; drawDetails() }

        binding.nameInput.doAfterTextChanged { refreshSave(); drawDetails() }
        binding.save.setOnClickListener { save() }
        binding.archive.setOnClickListener { archive() }

        val id = arguments?.getLong(ARG_ACCOUNT_ID, -1L) ?: -1L
        val restoring = savedInstanceState != null
        viewLifecycleOwner.lifecycleScope.launch {
            val dao = requireContext().app.database.accountDao()
            val loaded = dao.get(id)
            if (loaded == null) {
                findNavController().navigateUp()
                return@launch
            }
            account = loaded
            hasEntries = dao.entryCount(id) > 0
            if (!restoring) {
                icon = CardsText.iconName(loaded)
                colour = loaded.colour
                binding.nameInput.setText(loaded.name)
                binding.usedForInput.setText(loaded.usedFor)
                details = AccountDetailsSheet.Values(loaded.mobileNumber, loaded.accountNumber, loaded.iban)
            }
            binding.archive.setText(if (hasEntries) R.string.cards_archive_account else R.string.cards_delete_account)
            binding.archiveNote.setText(if (hasEntries) R.string.cards_archive_note else R.string.cards_delete_note)
            drawChoices()
            refreshSave()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_ICON, icon)
        outState.putString(STATE_COLOUR, colour.name)
        details.save(outState)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun drawChoices() {
        AccountChoices.icons(binding.icons, icon) { icon = it; drawChoices() }
        AccountChoices.colours(binding.colours, colour) { colour = it; drawChoices() }
        drawDetails()
    }

    /** Wallet: Mobile number; bank: Account number / IBAN (by its name or icon); others: no details row. */
    private fun drawDetails() {
        if (_binding == null) return
        val kind = Providers.kindFor(binding.nameInput.text.toString(), icon)
        binding.details.isVisible = kind != null
        if (kind != null) {
            binding.details.text = details.keepOnly(kind).buttonText(requireContext(), kind)
            binding.details.setOnClickListener { AccountDetailsSheet.show(this, kind, details.keepOnly(kind)) }
        }
    }

    private fun refreshSave() {
        val ok = account != null && binding.nameInput.text.isNotBlank()
        binding.save.isEnabled = ok
        binding.save.alpha = if (ok) 1f else 0.4f
    }

    private fun save() {
        val before = account ?: return
        val name = binding.nameInput.text.toString().trim()
        if (name.isEmpty() || busy) return
        val usedFor = binding.usedForInput.text.toString().trim()
        val kept = details.keepOnly(Providers.kindFor(name, icon))
        val changed = name != before.name || icon != CardsText.iconName(before) || colour != before.colour || usedFor != before.usedFor ||
            kept.mobile != before.mobileNumber || kept.account != before.accountNumber || kept.iban != before.iban
        if (!changed) {
            findNavController().navigateUp()
            return
        }
        busy = true
        val after = before.copy(
            name = name, icon = icon, colour = colour, usedFor = usedFor,
            mobileNumber = kept.mobile, accountNumber = kept.account, iban = kept.iban,
        )
        val app = requireContext().app
        lifecycleScope.launch {
            app.database.accountDao().update(after)
            setFragmentResult(RESULT_UPDATED, resultOf(before))
            findNavController().navigateUp()
        }
    }

    /** Archive if it has entries, otherwise delete; then leave Cards (the card is gone). */
    private fun archive() {
        val current = account ?: return
        if (busy) return
        val app = requireContext().app
        lifecycleScope.launch {
            // Money still in it would silently drop out of the total balance: say so first
            val balance = app.moneyRepository.balances.first().firstOrNull { it.account.id == current.id }?.balancePaisa ?: 0L
            if (balance != 0L) {
                com.umar.tailly.ui.pickers.TaskPickers.confirm(
                    this@EditAccountFragment,
                    getString(R.string.cards_archive_money_title, current.name),
                    getString(R.string.cards_archive_money_message, com.umar.tailly.ui.common.MoneyFormat.money(balance)),
                    getString(R.string.cards_archive_account),
                ) { archiveNow(current) }
            } else {
                archiveNow(current)
            }
        }
    }

    private fun archiveNow(current: Account) {
        if (busy) return
        busy = true
        val app = requireContext().app
        lifecycleScope.launch {
            val dao = app.database.accountDao()
            // Delete when nothing uses it (money tasks are unlinked); otherwise, or if the delete is refused, archive
            val deleted = runCatching { app.moneyRepository.deleteAccountIfUnused(current) }.getOrDefault(false)
            if (!deleted) {
                dao.update(current.copy(isArchived = true))
                // Bills paid from it would log into a hidden account: they fall back to the first account instead
                app.database.taskDao().clearAccount(current.id)
            }
            val nav = findNavController()
            if (!nav.popBackStack(R.id.nav_cards, true)) nav.navigateUp()
        }
    }

    private fun resultOf(a: Account) = bundleOf(
        KEY_ID to a.id, KEY_NAME to a.name, KEY_ICON to a.icon, KEY_COLOUR to a.colour.name,
        KEY_USED_FOR to a.usedFor, KEY_TYPE to a.type.name,
        KEY_MOBILE to a.mobileNumber, KEY_ACCOUNT_NUMBER to a.accountNumber, KEY_IBAN to a.iban,
    )

    companion object {
        const val ARG_ACCOUNT_ID = "accountId"
        /** Fragment result sent to Cards after Save changes; holds the values before the edit. */
        const val RESULT_UPDATED = "cards_account_updated"

        private const val STATE_ICON = "icon"
        private const val STATE_COLOUR = "colour"
        private const val KEY_ID = "id"
        private const val KEY_NAME = "name"
        private const val KEY_ICON = "icon"
        private const val KEY_COLOUR = "colour"
        private const val KEY_USED_FOR = "usedFor"
        private const val KEY_TYPE = "type"
        private const val KEY_MOBILE = "mobile"
        private const val KEY_ACCOUNT_NUMBER = "accountNumber"
        private const val KEY_IBAN = "iban"

        /** The values before the edit (only the fields Edit account changes are filled in). */
        fun accountFrom(b: Bundle): Account? {
            val id = b.getLong(KEY_ID, -1L).takeIf { it > 0 } ?: return null
            return Account(
                id = id,
                name = b.getString(KEY_NAME).orEmpty(),
                type = AccountType.valueOf(b.getString(KEY_TYPE, AccountType.BANK.name)),
                icon = b.getString(KEY_ICON),
                colour = AccountColour.valueOf(b.getString(KEY_COLOUR, AccountColour.ORANGE.name)),
                usedFor = b.getString(KEY_USED_FOR).orEmpty(),
                mobileNumber = b.getString(KEY_MOBILE).orEmpty(),
                accountNumber = b.getString(KEY_ACCOUNT_NUMBER).orEmpty(),
                iban = b.getString(KEY_IBAN).orEmpty(),
            )
        }
    }
}
