package com.umar.tailly.ui.common

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.umar.tailly.R
import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.Category
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Person
import com.umar.tailly.databinding.ItemEntryRowBinding

/** The names an EntryRow needs to look up. */
data class EntryNames(
    val categories: Map<Long, Category>,
    val accounts: Map<Long, Account>,
    val people: Map<Long, Person>,
)

/**
 * EntryRow (Figma 95:3393), used by Home › Recent, Money › Activity, Cards and a person's timeline.
 * Expense −PKR, income +PKR, a transfer has no sign.
 */
object EntryRows {

    fun create(
        inflater: LayoutInflater,
        parent: ViewGroup,
        entry: Entry,
        names: EntryNames,
        hidden: Boolean,
        onLongClick: ((Entry, View) -> Unit)? = null,
        onClick: (Entry) -> Unit,
    ): View {
        val row = ItemEntryRowBinding.inflate(inflater, parent, false)
        val ctx = parent.context
        val dot = ctx.getString(R.string.dot_separator)
        val category = entry.categoryId?.let { names.categories[it] }
        val from = names.accounts[entry.accountId]?.let { AccountCards.shortName(it.name) }.orEmpty()
        val to = entry.toAccountId?.let { names.accounts[it] }?.let { AccountCards.shortName(it.name) }.orEmpty()
        val person = entry.personId?.let { names.people[it] }

        row.entryIcon.setImageResource(Icons.forEntry(entry.type, category?.name))
        row.entryTitle.text = entry.title.ifBlank {
            category?.name ?: person?.name ?: when (entry.type) {
                EntryType.ADJUSTMENT_IN, EntryType.ADJUSTMENT_OUT -> ctx.getString(R.string.entry_adjustment)
                EntryType.TRANSFER -> ctx.getString(R.string.entry_type_transfer)
                else -> ""
            }
        }
        row.entryMeta.text = when (entry.type) {
            EntryType.TRANSFER -> ctx.getString(R.string.transfer_arrow, from, to)
            EntryType.INCOME, EntryType.EXPENSE -> listOfNotNull(category?.name, from.ifBlank { null }).joinToString(dot)
            EntryType.ADJUSTMENT_IN, EntryType.ADJUSTMENT_OUT -> listOfNotNull(ctx.getString(R.string.entry_not_recorded), from.ifBlank { null }).joinToString(dot)
            else -> listOfNotNull(ctx.getString(debtLabel(entry.type)), from.ifBlank { null }).joinToString(dot)
        }
        row.entryAmount.text = when {
            entry.type.balanceSign > 0 -> MoneyFormat.moneyIn(entry.amountPaisa, hidden)
            entry.type.balanceSign < 0 -> MoneyFormat.moneyOut(entry.amountPaisa, hidden)
            else -> MoneyFormat.money(entry.amountPaisa, hidden)
        }
        row.root.setOnClickListener { onClick(entry) }
        if (onLongClick != null) row.root.setOnLongClickListener { onLongClick(entry, it); true }
        return row.root
    }

    /** What a debt movement was, for the meta line: "Lent · Cash". The title already names the person. */
    private fun debtLabel(type: EntryType) = when (type) {
        EntryType.LENT -> R.string.entry_lent
        EntryType.BORROWED -> R.string.entry_borrowed
        EntryType.GOT_BACK -> R.string.entry_got_back
        else -> R.string.entry_paid_back
    }
}
