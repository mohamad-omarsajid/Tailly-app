package com.umar.tailly.ui.cards

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.setFragmentResult
import com.umar.tailly.R
import com.umar.tailly.databinding.CardsDetailsSheetBinding
import com.umar.tailly.ui.common.AccountDetail
import com.umar.tailly.ui.common.ProviderKind
import com.umar.tailly.ui.common.TaillySheet

/**
 * Optional details for a new account: Mobile number for a wallet, Account number and IBAN for a bank
 * (either, both or none). Nothing here is required; the values go back to the Add account sheet with [RESULT].
 */
class AccountDetailsSheet : TaillySheet() {

    private var _b: CardsDetailsSheetBinding? = null
    private val b get() = _b!!

    override fun onCreateContent(inflater: LayoutInflater, container: ViewGroup): View =
        CardsDetailsSheetBinding.inflate(inflater, container, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val args = requireArguments()
        val wallet = ProviderKind.valueOf(args.getString(ARG_KIND)!!) == ProviderKind.WALLET
        title = getString(R.string.cards_details_title)
        // As the last step of Add account: say it is optional, and let the button finish the job
        if (args.getBoolean(ARG_LAST_STEP)) {
            description = getString(R.string.cards_details_step_note)
            b.done.setText(R.string.cards_add_account)
        }

        b.mobileGroup.isVisible = wallet
        b.accountGroup.isVisible = !wallet
        b.ibanGroup.isVisible = !wallet
        b.mobileLabel.root.findViewById<TextView>(R.id.label).setText(R.string.cards_mobile_number)
        b.accountLabel.root.findViewById<TextView>(R.id.label).setText(R.string.cards_account_number)
        b.ibanLabel.root.findViewById<TextView>(R.id.label).setText(R.string.cards_iban)
        if (savedInstanceState == null) {
            b.mobileInput.setText(args.getString(ARG_MOBILE))
            b.accountInput.setText(args.getString(ARG_ACCOUNT))
            b.ibanInput.setText(args.getString(ARG_IBAN))
        }
        val last = if (wallet) b.mobileInput else b.ibanInput
        last.imeOptions = EditorInfo.IME_ACTION_DONE
        last.setOnEditorActionListener { _, action, _ -> if (action == EditorInfo.IME_ACTION_DONE) { send(); true } else false }
        b.done.setOnClickListener { send() }
        (if (wallet) b.mobileInput else b.accountInput).requestFocus()
        showKeyboard()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    /** Only the fields of this kind are sent; the others go back empty so a wallet never keeps a bank's IBAN. */
    private fun send() {
        val wallet = b.mobileGroup.isVisible
        setFragmentResult(
            RESULT,
            bundleOf(
                ARG_MOBILE to if (wallet) AccountDetail.clean(b.mobileInput.text.toString(), AccountDetail.Field.MOBILE) else "",
                ARG_ACCOUNT to if (wallet) "" else AccountDetail.clean(b.accountInput.text.toString(), AccountDetail.Field.ACCOUNT_NUMBER),
                ARG_IBAN to if (wallet) "" else AccountDetail.clean(b.ibanInput.text.toString(), AccountDetail.Field.IBAN),
            ),
        )
        dismiss()
    }

    /** The values a host sheet keeps while the account is being added. */
    data class Values(val mobile: String = "", val account: String = "", val iban: String = "") {

        /** Drops the fields that don't belong to [kind] (a provider switched from bank to wallet). */
        fun keepOnly(kind: ProviderKind?): Values = when (kind) {
            ProviderKind.WALLET -> Values(mobile = mobile)
            ProviderKind.BANK -> Values(account = account, iban = iban)
            null -> Values()
        }

        /** The text of the details row: "Add mobile number · Optional" or "Account number, IBAN added · Edit". */
        fun buttonText(ctx: Context, kind: ProviderKind): String {
            val given = buildList {
                if (mobile.isNotEmpty()) add(ctx.getString(R.string.cards_mobile_number))
                if (account.isNotEmpty()) add(ctx.getString(R.string.cards_account_number))
                if (iban.isNotEmpty()) add(ctx.getString(R.string.cards_iban))
            }
            return when {
                given.isNotEmpty() -> ctx.getString(R.string.cards_details_added, given.joinToString(", "))
                kind == ProviderKind.WALLET -> ctx.getString(R.string.cards_details_add_mobile)
                else -> ctx.getString(R.string.cards_details_add_bank)
            }
        }

        fun save(out: Bundle) {
            out.putString(ARG_MOBILE, mobile); out.putString(ARG_ACCOUNT, account); out.putString(ARG_IBAN, iban)
        }

        companion object {
            fun from(b: Bundle?): Values = if (b == null) Values() else
                Values(b.getString(ARG_MOBILE).orEmpty(), b.getString(ARG_ACCOUNT).orEmpty(), b.getString(ARG_IBAN).orEmpty())
        }
    }

    companion object {
        const val RESULT = "cards_account_details"
        private const val TAG = "account_details"
        private const val ARG_KIND = "kind"
        private const val ARG_LAST_STEP = "last_step"
        private const val ARG_MOBILE = "mobile"
        private const val ARG_ACCOUNT = "account"
        private const val ARG_IBAN = "iban"

        /**
         * Opens the sheet from [host] (results arrive on its childFragmentManager).
         * [lastStep]: it is the final step of Add account, so its button reads "Add account".
         */
        fun show(host: Fragment, kind: ProviderKind, values: Values, lastStep: Boolean = false) {
            val fm = host.childFragmentManager
            if (fm.isStateSaved || fm.findFragmentByTag(TAG) != null) return
            AccountDetailsSheet().apply {
                arguments = bundleOf(ARG_KIND to kind.name, ARG_LAST_STEP to lastStep).also { values.save(it) }
            }.show(fm, TAG)
        }

        /** Listens on [host] for the values Done sends back. */
        fun listen(host: Fragment, onValues: (Values) -> Unit) {
            host.childFragmentManager.setFragmentResultListener(RESULT, host.viewLifecycleOwner) { _, result -> onValues(Values.from(result)) }
        }
    }
}
