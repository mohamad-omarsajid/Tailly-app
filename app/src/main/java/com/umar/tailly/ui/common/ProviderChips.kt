package com.umar.tailly.ui.common

import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.chip.ChipGroup
import com.umar.tailly.R

/**
 * The provider chips of the Add account flows, in two separate groups: "Digital wallets" and "Banks",
 * each listing only the providers of [currency]. A group with nothing to show is left out.
 */
object ProviderChips {

    /**
     * Fills [container] with the groups. [hide] = names already added (they don't repeat).
     * [extraBank] = a last chip in the Banks group (e.g. "Other bank"); the group shows even when the currency has no list.
     */
    fun fill(
        container: LinearLayout,
        currency: String,
        hide: Set<String>,
        extraBank: Pair<String, () -> Unit>? = null,
        onPick: (Provider) -> Unit,
    ) {
        container.removeAllViews()
        val wallets = Providers.wallets(currency).filter { it.name !in hide }
        val banks = Providers.banks(currency).filter { it.name !in hide }
        group(container, R.string.cards_digital_wallets, wallets.map { p -> p.name to { onPick(p) } })
        group(container, R.string.cards_banks, banks.map { p -> p.name to { onPick(p) } } + listOfNotNull(extraBank))
    }

    private fun group(container: LinearLayout, title: Int, chips: List<Pair<String, () -> Unit>>) {
        if (chips.isEmpty()) return
        val ctx = container.context
        container.addView(TextView(ctx).apply {
            setText(title)
            setTextAppearance(R.style.TextAppearance_Tailly_BodySm_Medium)
            setTextColor(ContextCompat.getColor(ctx, R.color.text_tertiary))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            if (container.childCount > 0) topMargin = ctx.dp(16)
        })
        val group = ChipGroup(ctx).apply {
            chipSpacingHorizontal = ctx.dp(8)
            chipSpacingVertical = ctx.dp(8)
        }
        chips.forEach { (label, onClick) ->
            group.addView(Chips.make(ctx, label, R.drawable.ic_plus) { onClick() }, ChipGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ctx.dp(36)))
        }
        container.addView(group, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = ctx.dp(10)
        })
    }
}
