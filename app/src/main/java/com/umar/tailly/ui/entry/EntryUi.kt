package com.umar.tailly.ui.entry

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
import com.umar.tailly.ui.common.Icons
import com.umar.tailly.ui.common.MoneyFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Small view helpers shared by the Add entry sheet, Entry detail and the money pickers. */
internal object EntryUi {

    const val NBSP = ' '

    fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density).roundToInt()

    /** "PKR 1,500" (the chosen currency code) with a non-breaking space; negative values keep the real minus ("−900"). */
    fun pkr(paisa: Long) = MoneyFormat.money(paisa)

    /** "−PKR 900" (real minus before the code), as Figma writes a balance below zero. */
    fun signedPkr(paisa: Long) = MoneyFormat.signedMoney(paisa)

    private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

    /** "Today", "Yesterday", "Tomorrow", else "30 Nov". */
    fun day(ctx: Context, date: LocalDate, today: LocalDate = LocalDate.now()): String = when (date) {
        today -> ctx.getString(R.string.day_today).replaceFirstChar { it.uppercase() }
        today.minusDays(1) -> ctx.getString(R.string.day_yesterday).replaceFirstChar { it.uppercase() }
        today.plusDays(1) -> ctx.getString(R.string.day_tomorrow)
        else -> date.format(dayMonth)
    }

    fun shortDate(date: LocalDate): String = date.format(dayMonth)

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
            setPadding(dp(ctx, 12), 0, dp(ctx, 12), 0)
            setBackgroundResource(if (selected) R.drawable.bg_pill_white else R.drawable.bg_chip)
            isSelected = selected
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 32))
                .apply { if (!first) marginStart = dp(ctx, 8) }
        }

    /** "Next due 15 Nov · 2 of 5 paid" (red when overdue). Returns text and whether it's an error. */
    fun personMeta(ctx: Context, focus: DebtSummary?, today: LocalDate): Pair<String, Boolean> =
        when (val m = EntryLogic.personMeta(focus, today)) {
            is EntryLogic.PersonMeta.Overdue ->
                (if (m.days == 1) ctx.getString(R.string.entry_person_overdue_one, m.paid, m.total)
                else ctx.getString(R.string.entry_person_overdue, m.days, m.paid, m.total)) to true
            is EntryLogic.PersonMeta.NextDue -> ctx.getString(R.string.entry_person_next_due, shortDate(m.date), m.paid, m.total) to false
            is EntryLogic.PersonMeta.OneTimeDue -> ctx.getString(R.string.entry_person_due_one_time, shortDate(m.date)) to false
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
        row.personInitials.text = EntryLogic.initials(person.name)
        row.personName.text = person.name
        val (meta, error) = personMeta(ctx, focus, today)
        row.personMeta.text = if (withPhone && person.phone.isNotBlank()) {
            val due = focus?.nextDue?.dueDate
            listOfNotNull(person.phone, due?.let { ctx.getString(R.string.picker_due, shortDate(it)) })
                .joinToString(ctx.getString(R.string.dot_separator))
        } else meta
        row.personMeta.setTextColor(ContextCompat.getColor(ctx, if (error && !withPhone) R.color.status_error_text else R.color.text_secondary))
        val net = DebtMath.netWithPerson(debts)
        row.personAmountBlock.isVisible = true
        row.personAmount.text = pkr(abs(net))
        row.personAmountLabel.setText(
            when {
                net > 0 -> R.string.entry_owes_you
                net < 0 -> R.string.entry_you_owe
                else -> R.string.entry_settled
            },
        )
    }

    /**
     * Figma snackbar ("Lunch with friends saved.  Undo"): a centred white pill, dark text, dark medium "Undo".
     * Shown on the screen underneath (navHost), above the SmartAddBox / nav when they're visible, or above [anchor].
     */
    fun snackbar(activity: FragmentActivity, message: CharSequence, anchor: View? = null, onUndo: (() -> Unit)?) {
        val parent = activity.findViewById<View>(R.id.navHost) ?: return
        val bar = Snackbar.make(parent, message, Snackbar.LENGTH_LONG)
        val ink = ContextCompat.getColor(activity, R.color.text_inverse)
        if (onUndo != null) bar.setAction(R.string.undo) { onUndo() }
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
        bar.show()
    }
}
