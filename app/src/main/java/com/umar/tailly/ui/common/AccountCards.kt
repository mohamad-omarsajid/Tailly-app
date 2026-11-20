package com.umar.tailly.ui.common

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import com.umar.tailly.R
import com.umar.tailly.data.local.AccountColour
import com.umar.tailly.data.money.AccountBalance
import com.umar.tailly.databinding.ViewAccountCardBinding
import java.time.LocalDate
import kotlin.math.roundToInt

/** Builds AccountCard views (Figma 33:188) for Home's card stack and the Cards screen. */
object AccountCards {

    /** Cards in the Home stack sit 16dp below each other; the newest account is in front. */
    private const val STACK_STEP_DP = 16

    fun fillStack(stack: FrameLayout, accounts: List<AccountBalance>, today: LocalDate, hidden: Boolean) {
        stack.removeAllViews()
        val step = (STACK_STEP_DP * stack.resources.displayMetrics.density).roundToInt()
        accounts.take(4).forEachIndexed { index, balance ->
            val card = bind(LayoutInflater.from(stack.context), stack, balance, today, hidden)
            val params = FrameLayout.LayoutParams(card.layoutParams).apply { topMargin = index * step }
            stack.addView(card, params)
        }
    }

    fun bind(
        inflater: LayoutInflater,
        parent: FrameLayout,
        balance: AccountBalance,
        today: LocalDate,
        hidden: Boolean,
    ): android.view.View {
        val b = ViewAccountCardBinding.inflate(inflater, parent, false)
        val ctx = parent.context
        val account = balance.account
        b.cardArt.setImageResource(artFor(account.colour))
        b.cardName.text = account.name
        // Below zero reads "−PKR 650" (Figma "Accounts, extreme content")
        b.cardBalance.text = if (hidden) MoneyFormat.money(0, hidden = true) else MoneyFormat.signedMoney(balance.balancePaisa)
        b.cardNumber.text = account.numberLabel
        b.cardChecked.text = account.lastCheckedOn?.let {
            ctx.getString(R.string.checked_on, RelativeDays.ago(ctx, it, today))
        }.orEmpty()

        // Light colours (teal) use dark ink so text stays readable
        val ink = ContextCompat.getColor(ctx, if (account.colour == AccountColour.TEAL) R.color.text_inverse else R.color.text_on_color)
        listOf(b.cardName, b.cardBalance, b.cardNumber, b.cardChecked).forEach { it.setTextColor(ink) }
        b.cardCopy.imageTintList = ColorStateList.valueOf(ink)
        return b.root
    }

    fun artFor(colour: AccountColour) = when (colour) {
        AccountColour.PURPLE -> R.drawable.card_art_purple
        AccountColour.RED -> R.drawable.card_art_red
        AccountColour.ORANGE -> R.drawable.card_art_orange
        AccountColour.TEAL -> R.drawable.card_art_teal
    }

    /** "Meezan Bank" → "Meezan": the short name rows use ("Freelance · Meezan"). */
    fun shortName(name: String): String = name.trim().substringBefore(' ')
}
