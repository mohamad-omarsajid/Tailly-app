package com.umar.tailly.ui.entry

import android.os.Bundle
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.Category
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Person
import com.umar.tailly.databinding.EntryDetailRowBinding
import com.umar.tailly.databinding.EntryFragmentDetailBinding
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.common.driveStatusScrim
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Figma "Entry detail · Lunch with friends" (241:7783). Argument: entryId. */
class EntryDetailFragment : Fragment(R.layout.entry_fragment_detail) {

    private var _b: EntryFragmentDetailBinding? = null
    private val b get() = _b!!
    private var entry: Entry? = null
    private var deleting = false

    private val entryId get() = arguments?.getLong("entryId", -1L) ?: -1L

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _b = EntryFragmentDetailBinding.bind(view)

        ViewCompat.setOnApplyWindowInsetsListener(b.scroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            b.content.updatePadding(top = bars.top + EntryUi.dp(requireContext(), 20))
            b.bottomSpace.updateLayoutParams { height = maxOf(EntryUi.dp(requireContext(), 32), bars.bottom + EntryUi.dp(requireContext(), 8)) }
            insets
        }
        b.scroll.driveStatusScrim()

        b.topBar.topTitle.setText(R.string.entry_detail_title)
        // The app-wide eye, right here: no need to go back to Home to show or hide amounts
        com.umar.tailly.ui.common.EyeButton.attach(this, b.topBar.topEye)
        b.topBar.topSubtitle.isVisible = false
        b.topBar.topAction.isVisible = false
        b.topBar.topBack.isVisible = true
        b.topBar.topBack.setOnClickListener { findNavController().navigateUp() }

        b.edit.setOnClickListener { entry?.let { EntryActions.edit(this, it.id) } }
        b.addAgain.setOnClickListener { entry?.let { EntryActions.addAgain(this, it) } }
        b.delete.setOnClickListener {
            val e = entry ?: return@setOnClickListener
            val isLoan = (e.type == EntryType.LENT || e.type == EntryType.BORROWED) && e.debtId != null
            // Ask first: one mis-tap shouldn't lose an entry (Undo still follows on the screen underneath)
            com.umar.tailly.ui.pickers.TaskPickers.confirm(
                this,
                getString(R.string.entry_delete_confirm_title),
                getString(if (isLoan) R.string.entry_delete_confirm_loan else R.string.entry_delete_confirm_message),
                getString(R.string.entry_delete),
            ) {
                deleting = true
                EntryActions.delete(requireActivity(), e)
                findNavController().navigateUp()
            }
        }

        val app = requireContext().app
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    app.database.entryDao().observe(entryId),
                    app.moneyRepository.allCategories,
                    app.database.accountDao().observeAll(),
                    app.database.personDao().observeAll(),
                ) { e, cats, accounts, people ->
                    Shown(e, cats.associateBy { it.id }, accounts.associateBy { it.id }, people.associateBy { it.id })
                }.collect { s -> if (s.entry != null) show(s) else if (!deleting) entry = null }
            }
        }
    }

    private data class Shown(
        val entry: Entry?,
        val categories: Map<Long, Category>,
        val accounts: Map<Long, Account>,
        val people: Map<Long, Person>,
    )

    private fun show(s: Shown) {
        val e = s.entry ?: return
        entry = e
        val ctx = requireContext()
        val category = e.categoryId?.let { s.categories[it] }
        val account = s.accounts[e.accountId]
        val toAccount = e.toAccountId?.let { s.accounts[it] }
        val person = e.personId?.let { s.people[it] }
        val typeLabel = getString(EntryActions.typeLabel(e.type))
        val none = getString(R.string.entry_value_none)

        b.headerIcon.setImageResource(EntryUi.entryIcon(ctx, e.type, category))
        b.headerTitle.text = e.title.ifBlank { category?.name ?: person?.name ?: typeLabel }
        val amount = MoneyFormat.withCode(MoneyFormat.amount(e.amountPaisa))
        b.headerAmount.text = when {
            e.type.balanceSign > 0 -> getString(R.string.money_in, amount)
            e.type.balanceSign < 0 -> getString(R.string.money_out, amount)
            else -> getString(R.string.money_plain, amount)
        }
        val dot = getString(R.string.dot_separator)
        b.headerMeta.text = when (e.type) {
            EntryType.TRANSFER -> listOfNotNull(typeLabel, account?.name, toAccount?.name).joinToString(dot)
            else -> listOfNotNull(typeLabel, category?.name ?: person?.name, account?.name).joinToString(dot)
        }

        b.rows.removeAllViews()
        fun row(icon: Int, label: Int, value: String) {
            val r = EntryDetailRowBinding.inflate(layoutInflater, b.rows, false)
            r.rowIcon.setImageResource(icon)
            r.rowLabel.setText(label)
            r.rowValue.text = value
            b.rows.addView(r.root)
        }
        row(R.drawable.ic_arrows_left_right, R.string.entry_row_type, typeLabel)
        if (e.type == EntryType.TRANSFER) {
            row(R.drawable.ic_wallet, R.string.entry_row_from, account?.name ?: none)
            row(R.drawable.ic_wallet, R.string.entry_row_to, toAccount?.name ?: none)
        } else {
            if (e.type == EntryType.INCOME || e.type == EntryType.EXPENSE) row(R.drawable.ic_tag, R.string.entry_row_category, category?.name ?: none)
            row(R.drawable.ic_wallet, R.string.entry_row_account, account?.name ?: none)
        }
        row(R.drawable.ic_calendar_blank, R.string.entry_row_date, dateText(e))
        if (e.type != EntryType.TRANSFER) row(R.drawable.ic_users, R.string.entry_row_person, person?.name ?: none)
        row(R.drawable.ic_text_align_left, R.string.entry_row_note, e.note.ifBlank { none })
    }

    /** "Today, 1:20 PM": the day, plus the time it was logged when it was logged that same day. */
    private fun dateText(e: Entry): String {
        val day = EntryUi.day(requireContext(), e.date, LocalDate.now())
        val created = Instant.ofEpochMilli(e.createdAt).atZone(ZoneId.systemDefault())
        return if (created.toLocalDate() == e.date) {
            getString(R.string.entry_date_time, day, created.format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)))
        } else day
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
