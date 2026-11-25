package com.umar.tailly.ui.entry

import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import com.umar.tailly.data.people.OverpaymentException
import com.umar.tailly.data.money.InvalidEntryException
import com.umar.tailly.data.money.EntryProblem
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentActivity
import com.google.android.material.snackbar.Snackbar
import com.umar.tailly.R
import com.umar.tailly.data.local.Category
import com.umar.tailly.data.local.EntryType
import com.umar.tailly.data.local.Person
import com.umar.tailly.data.people.DebtMath
import com.umar.tailly.data.people.DebtSummary
import com.umar.tailly.databinding.EntryPersonRowBinding
import com.umar.tailly.ui.common.DateText
import com.umar.tailly.ui.common.confirmHaptic
import com.umar.tailly.ui.common.Icons
import com.umar.tailly.ui.common.MoneyFormat
import com.umar.tailly.ui.common.Names
import com.umar.tailly.ui.common.dp
import java.time.LocalDate
import kotlin.math.abs

/** Small view helpers shared by the Add entry sheet, Entry detail and the money pickers. */
internal object EntryUi {

    /** Kept only for EntryDetailFragment; everything else calls ui.common's Context.dp. */
    fun dp(ctx: Context, v: Int): Int = ctx.dp(v)

    /** Kept only for EntryDetailFragment; everything else calls [DateText.dayLabel]. */
    fun day(ctx: Context, date: LocalDate, today: LocalDate = LocalDate.now()): String = DateText.dayLabel(ctx, date, today)

    /** Category icon: the stored icon name (ic_<name>) first, then the Figma pickers' icons, then Icons.forCategory. */
    @DrawableRes
    fun categoryIcon(ctx: Context, category: Category?): Int {
        category?.icon?.let { name ->
            val id = ctx.resources.getIdentifier("ic_$name", "drawable", ctx.packageName)
            if (id != 0) return id
        }
        return when (category?.name?.lowercase()) {
            "gift", "gifts" -> R.drawable.ic_gift
            "sadqa", "charity" -> R.drawable.ic_hand_heart
            "home", "rent" -> R.drawable.ic_house
            "health" -> R.drawable.ic_first_aid
            else -> Icons.forCategory(category?.name)
        }
    }

    @DrawableRes
    fun entryIcon(ctx: Context, type: EntryType, category: Category?): Int = when (type) {
        EntryType.INCOME, EntryType.EXPENSE -> categoryIcon(ctx, category)
        else -> Icons.forEntry(type, category?.name)
    }

    /**
     * Small Chip (Figma Chip size sm): 32 tall pill, 12 side padding, body/sm.
     * Selected = white pill with dark text; otherwise bg/tint with secondary text.
     */
    fun smallChip(ctx: Context, label: CharSequence, selected: Boolean, first: Boolean, onClick: () -> Unit): TextView =
        TextView(ctx).apply {
            setTextAppearance(R.style.TextAppearance_Tailly_BodySm)
            setTextColor(ContextCompat.getColor(ctx, if (selected) R.color.text_inverse else R.color.text_secondary))
            includeFontPadding = false
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            text = label
            setPadding(ctx.dp(12), 0, ctx.dp(12), 0)
            setBackgroundResource(if (selected) R.drawable.bg_pill_white else R.drawable.bg_chip)
            isSelected = selected
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ctx.dp(32))
                .apply { if (!first) marginStart = ctx.dp(8) }
        }

    /** "Next due 15 Nov · 2 of 5 paid" (red when overdue). Returns text and whether it's an error. */
    fun personMeta(ctx: Context, focus: DebtSummary?, today: LocalDate): Pair<String, Boolean> =
        when (val m = EntryLogic.personMeta(focus, today)) {
            is EntryLogic.PersonMeta.Overdue ->
                (if (m.days == 1) ctx.getString(R.string.entry_person_overdue_one, m.paid, m.total)
                else ctx.getString(R.string.entry_person_overdue, m.days, m.paid, m.total)) to true
            is EntryLogic.PersonMeta.NextDue -> ctx.getString(R.string.entry_person_next_due, DateText.short(m.date), m.paid, m.total) to false
            is EntryLogic.PersonMeta.OneTimeDue -> ctx.getString(R.string.entry_person_due_one_time, DateText.short(m.date)) to false
            EntryLogic.PersonMeta.OneTimeNoDate -> ctx.getString(R.string.entry_person_no_date) to false
            EntryLogic.PersonMeta.NothingOpen -> ctx.getString(R.string.entry_person_nothing_open) to false
        }

    /** Fills a PersonRow. [meta] overrides the grey line (the person picker shows the phone first). */
    fun bindPerson(
        row: EntryPersonRowBinding,
        person: Person?,
        debts: List<DebtSummary>,
        focus: DebtSummary?,
        today: LocalDate,
        withPhone: Boolean = false,
    ) {
        val ctx = row.root.context
        if (person == null) {
            row.personInitials.isVisible = false
            row.personPlus.isVisible = true
            row.personName.setText(R.string.entry_choose_person)
            row.personMeta.setText(R.string.entry_choose_person_meta)
            row.personMeta.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            row.personAmountBlock.isVisible = false
            return
        }
        row.personInitials.isVisible = true
        row.personPlus.isVisible = false
        row.personInitials.text = Names.initials(person.name)
        row.personName.text = person.name
        val (meta, error) = personMeta(ctx, focus, today)
        row.personMeta.text = if (withPhone && person.phone.isNotBlank()) {
            val due = focus?.nextDue?.dueDate
            listOfNotNull(person.phone, due?.let { ctx.getString(R.string.picker_due, DateText.short(it)) })
                .joinToString(ctx.getString(R.string.dot_separator))
        } else meta
        row.personMeta.setTextColor(ContextCompat.getColor(ctx, if (error && !withPhone) R.color.status_error_text else R.color.text_secondary))
        val net = DebtMath.netWithPerson(debts)
        row.personAmountBlock.isVisible = true
        row.personAmount.text = MoneyFormat.money(abs(net))
        row.personAmountLabel.setText(
            when {
                net > 0 -> R.string.entry_owes_you
                net < 0 -> R.string.entry_you_owe
                else -> R.string.entry_settled
            },
        )
    }

    /**
     * Why a save was refused, in words for the person using the app.
     * The exception's own message is for developers ("Only 500000 paisa is still owed") and is never shown.
     */
    fun errorText(ctx: Context, error: Throwable): String = when (error) {
        is OverpaymentException -> ctx.getString(R.string.entry_helper_too_much, MoneyFormat.money(error.outstandingPaisa))
        is InvalidEntryException -> ctx.getString(
            when (error.problems.firstOrNull()) {
                EntryProblem.AMOUNT_NOT_POSITIVE -> R.string.entry_error_amount
                EntryProblem.AMOUNT_TOO_LARGE -> R.string.entry_helper_too_large
                EntryProblem.CATEGORY_MISSING -> R.string.entry_error_category
                EntryProblem.PERSON_MISSING -> R.string.entry_error_person
                EntryProblem.DEBT_MISSING -> R.string.entry_error_debt
                EntryProblem.TRANSFER_TARGET_INVALID -> R.string.entry_error_transfer
                null -> R.string.entry_error_generic
            },
        )
        else -> ctx.getString(R.string.entry_error_generic)
    }

    /**
     * Runs an Undo. If it fails, says so: a silent failure would leave the user believing
     * the entry was taken back when it wasn't.
     */
    fun runUndo(activity: FragmentActivity, undo: suspend () -> Unit) {
        activity.lifecycleScope.launch {
            try {
                undo()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e // the screen is closing: not an error to report
            } catch (e: Exception) {
                snackbar(activity, activity.getString(R.string.entry_undo_failed), onUndo = null)
            }
        }
    }

    /**
     * Figma snackbar ("Lunch with friends saved.  Undo"): a centred white pill, dark text, dark medium "Undo".
     * Shown on the screen underneath (navHost), above the SmartAddBox / nav when they're visible, or above [anchor].
     */
    fun snackbar(activity: FragmentActivity, message: CharSequence, anchor: View? = null, actionText: CharSequence? = null, onUndo: (() -> Unit)?) {
        val parent = activity.findViewById<View>(R.id.navHost) ?: return
        val bar = Snackbar.make(parent, message, Snackbar.LENGTH_LONG)
        val ink = ContextCompat.getColor(activity, R.color.text_inverse)
        if (onUndo != null) bar.setAction(actionText ?: activity.getString(R.string.undo)) { onUndo() }
        bar.setTextColor(ink)
        bar.setActionTextColor(ink)
        val view = bar.view
        view.setBackgroundResource(R.drawable.bg_pill_white)
        view.backgroundTintList = null
        (view.layoutParams as? FrameLayout.LayoutParams)?.let {
            it.width = ViewGroup.LayoutParams.WRAP_CONTENT
            it.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            view.layoutParams = it
        }
        view.findViewById<TextView>(com.google.android.material.R.id.snackbar_text)?.apply {
            setTextAppearance(R.style.TextAppearance_Tailly_BodyMd)
            setTextColor(ink)
        }
        view.findViewById<TextView>(com.google.android.material.R.id.snackbar_action)?.apply {
            setTextAppearance(R.style.TextAppearance_Tailly_BodyMd_Medium)
            setTextColor(ink)
        }
        val target = anchor
            ?: activity.findViewById<View>(R.id.smartAdd)?.takeIf { it.isShown }
            ?: activity.findViewById<View>(R.id.nav)?.takeIf { it.isShown }
        if (target != null) bar.anchorView = target
        // The pill pops in (grows from 80% and fades in) instead of sliding up from the bottom edge, and a
        // light "done" tap confirms the save in the hand
        bar.animationMode = Snackbar.ANIMATION_MODE_FADE
        parent.confirmHaptic()
        bar.show()
    }
}
