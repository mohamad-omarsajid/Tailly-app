package com.umar.tailly.ui.entry

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.PopupWindow
import androidx.annotation.StringRes
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.room.withTransaction
import com.umar.tailly.R
import com.umar.tailly.app
import com.umar.tailly.data.local.Entry
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.databinding.EntryPopupMenuBinding
import com.umar.tailly.ui.common.Routes
import com.umar.tailly.ui.common.dp
import kotlinx.coroutines.launch

/**
 * What you can do with an existing entry, from anywhere:
 * - [showLongPress]: Figma "Home · Long-press an entry" (241:8068): a small menu (Add again · Edit · Delete).
 * - [edit]: the Add entry sheet in edit mode (241:7913).
 * - [addAgain]: the Add entry sheet pre-filled with the same type, category, account, amount and name, dated today.
 * - [confirmDelete]: asks first, then deletes with the Figma "Entry deleted.  Undo" snackbar (241:8798).
 */
object EntryActions {

    /**
     * Long-press menu for an entry row. Call from the row's long-click listener:
     *   row.setOnLongClickListener { EntryActions.showLongPress(this, entry, it); true }
     * The menu opens over the right side of [anchor], like the Figma frame.
     */
    fun showLongPress(fragment: Fragment, entry: Entry, anchor: View) {
        val ctx = fragment.requireContext()
        val menu = EntryPopupMenuBinding.inflate(LayoutInflater.from(ctx))
        val popup = PopupWindow(menu.root, ctx.dp(160), android.view.ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            elevation = ctx.dp(8).toFloat()
            isOutsideTouchable = true
        }
        menu.menuAddAgain.setOnClickListener { popup.dismiss(); addAgain(fragment, entry) }
        menu.menuEdit.setOnClickListener { popup.dismiss(); edit(fragment, entry.id) }
        menu.menuDelete.setOnClickListener { popup.dismiss(); confirmDelete(fragment, entry) }
        anchor.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        // Figma: the menu's right edge lines up with the row's, its top 24dp into the row.
        popup.showAsDropDown(anchor, 0, -anchor.height + ctx.dp(24), Gravity.END)
    }

    /** Opens the Add entry sheet pre-filled to edit [entryId]. */
    fun edit(from: Fragment, entryId: Long) {
        val nav = from.findNavController()
        if (nav.currentDestination?.parent?.id == R.id.nav_add_entry) return
        nav.navigate(R.id.nav_add_entry, bundleOf("entryId" to entryId))
    }

    /** A new entry like [entry], dated today. */
    fun addAgain(from: Fragment, entry: Entry) {
        val type = when (entry.type) {
            EntryType.ADJUSTMENT_IN -> EntryType.INCOME
            EntryType.ADJUSTMENT_OUT -> EntryType.EXPENSE
            else -> entry.type
        }
        Routes.addEntry(
            from, type = type, categoryId = entry.categoryId ?: -1L, accountId = entry.accountId,
            personId = entry.personId ?: -1L, amountPaisa = entry.amountPaisa, title = entry.title.ifBlank { null },
        )
    }

    /**
     * Asks "Delete this entry?" and deletes only on yes. EVERY Delete button goes through here, so no
     * path can skip the question. A loan gets a stronger warning: its plan and repayments go with it.
     * [onConfirmed] runs just before the delete, e.g. to close the screen that showed the entry.
     */
    fun confirmDelete(fragment: Fragment, entry: Entry, onConfirmed: () -> Unit = {}) {
        val activity = fragment.requireActivity()
        val isLoan = (entry.type == EntryType.LENT || entry.type == EntryType.BORROWED) && entry.debtId != null
        com.umar.tailly.ui.pickers.TaskPickers.confirm(
            fragment,
            fragment.getString(R.string.entry_delete_confirm_title),
            fragment.getString(if (isLoan) R.string.entry_delete_confirm_loan else R.string.entry_delete_confirm_message),
            fragment.getString(R.string.entry_delete),
        ) {
            onConfirmed()
            delete(activity, entry)
        }
    }

    /**
     * Deletes [entry] and shows "Entry deleted.  Undo" on the screen underneath.
     * Screens call [confirmDelete], not this: it deletes straight away.
     * Lending / borrowing entries ARE the debt, so the whole debt goes (installments and repayments too) and Undo puts it all back.
     */
    private fun delete(activity: FragmentActivity, entry: Entry, anchor: View? = null) {
        val app = activity.app
        val db = app.database
        activity.lifecycleScope.launch {
            val undo: suspend () -> Unit = when {
                (entry.type == EntryType.LENT || entry.type == EntryType.BORROWED) && entry.debtId != null -> {
                    val details = db.debtDao().getWithDetails(entry.debtId) ?: return@launch
                    app.peopleRepository.deleteDebt(entry.debtId)
                    suspend {
                        db.withTransaction {
                            db.debtDao().insertDebt(details.debt)
                            db.debtDao().insertInstallments(details.installments)
                            details.entries.sortedBy { it.id }.forEach { db.entryDao().insert(it) }
                        }
                    }
                }
                else -> {
                    app.moneyRepository.deleteEntry(entry)
                    suspend { db.entryDao().insert(entry) } // same id, so links (Entry detail) still work
                }
            }
            EntryUi.snackbar(activity, activity.getString(R.string.entry_deleted), anchor) {
                activity.lifecycleScope.launch { runCatching { undo() } }
            }
        }
    }

    @StringRes
    fun typeLabel(type: EntryType): Int = when (type) {
        EntryType.EXPENSE -> R.string.entry_type_expense
        EntryType.INCOME -> R.string.entry_type_income
        EntryType.TRANSFER -> R.string.entry_type_transfer
        EntryType.LENT -> R.string.entry_lent
        EntryType.BORROWED -> R.string.entry_borrowed
        EntryType.GOT_BACK -> R.string.entry_got_back
        EntryType.PAID_BACK -> R.string.entry_paid_back
        EntryType.ADJUSTMENT_IN, EntryType.ADJUSTMENT_OUT -> R.string.entry_type_adjustment
    }
}
