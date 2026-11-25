package com.umar.tailly.ui.cards

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.umar.tailly.R
import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.AccountColour
import com.umar.tailly.data.local.AccountType
import com.umar.tailly.ui.common.DateText
import com.umar.tailly.ui.common.MoneyFormat
import java.time.LocalDate

/** Icons, colours and the small lines of text the Cards area shows for an account. */
object CardsText {

    /** The icons an account can pick (Edit account, Figma 264:12643), with their short names. */
    val ICONS: List<Pair<String, Int>> = listOf(
        "bank" to R.string.cards_icon_bank,
        "wallet" to R.string.cards_icon_wallet,
        "device_mobile" to R.string.cards_icon_phone,
        "money" to R.string.cards_icon_cash,
        "briefcase" to R.string.cards_icon_work,
        "house" to R.string.cards_icon_home,
    )

    /** Every icon the "More icons" picker offers (ic_<name>), most useful for money first. */
    val ALL_ICONS: List<String> = listOf(
        "bank", "wallet", "device_mobile", "money", "credit_card", "coins", "briefcase", "house",
        "hand_heart", "gift", "heart", "users", "users_three", "user_circle", "graduation_cap", "chalkboard_teacher",
        "car", "bus", "shopping_bag", "fork_knife", "coffee", "lightbulb", "first_aid", "heartbeat",
        "pill", "phone", "wifi_high", "book_open", "chart_pie_slice", "scales", "film_slate", "hard_drives",
        "cloud_arrow_up", "lock", "star", "tag",
    )

    /** An icon made of typed letters is saved as "text:J" (up to 2 letters). */
    const val TEXT_ICON = "text:"
    fun isLetters(name: String) = name.startsWith(TEXT_ICON)
    fun letters(name: String) = name.removePrefix(TEXT_ICON)

    /** The picture for an icon name: its drawing, or the typed letters. */
    fun iconDrawable(ctx: Context, name: String): android.graphics.drawable.Drawable =
        if (isLetters(name)) LetterIconDrawable(ctx, letters(name))
        else androidx.core.content.ContextCompat.getDrawable(ctx, iconRes(ctx, name))!!.mutate()

    fun iconDrawable(ctx: Context, account: Account) = iconDrawable(ctx, iconName(account))

    /** "credit_card" → "Credit card", "text:J" → "J" (for screen readers). */
    fun iconDescription(name: String): String =
        if (isLetters(name)) letters(name) else name.replace('_', ' ').replaceFirstChar { it.uppercase() }

    val COLOURS: List<Pair<AccountColour, Int>> = listOf(
        AccountColour.PURPLE to R.string.cards_colour_purple,
        AccountColour.RED to R.string.cards_colour_red,
        AccountColour.ORANGE to R.string.cards_colour_orange,
        AccountColour.TEAL to R.string.cards_colour_teal,
    )

    /** Icon name of an account: the one it picked, or bank / money by type. */
    fun iconName(account: Account): String = account.icon ?: if (account.type == AccountType.CASH) "money" else "bank"

    @DrawableRes
    fun iconRes(ctx: Context, name: String): Int {
        @Suppress("DiscouragedApi")
        val id = ctx.resources.getIdentifier("ic_$name", "drawable", ctx.packageName)
        return if (id != 0) id else R.drawable.ic_bank
    }

    @DrawableRes
    fun iconRes(ctx: Context, account: Account): Int = iconRes(ctx, iconName(account))

    @StringRes
    fun iconLabel(name: String): Int = ICONS.firstOrNull { it.first == name }?.second ?: R.string.cards_icon_bank

    /** "Bank", "Credit card", "J": the short name of any icon, for the Icon key. */
    fun iconText(ctx: Context, name: String): String =
        ICONS.firstOrNull { it.first == name }?.second?.let { ctx.getString(it) } ?: iconDescription(name)

    /** Cash for the money icon; everything else is an account at a bank or wallet app. */
    fun typeFor(icon: String): AccountType = if (icon == "money") AccountType.CASH else AccountType.BANK

    /** Account row meta on Money › Accounts: "Checked 3 days ago", or the below-zero warning. */
    fun rowMeta(ctx: Context, account: Account, balancePaisa: Long, today: LocalDate): String = when {
        balancePaisa < 0 -> ctx.getString(R.string.cards_below_zero)
        account.lastCheckedOn == null -> ctx.getString(R.string.cards_never_checked)
        else -> ctx.getString(R.string.cards_checked, DateText.daysAgo(ctx, account.lastCheckedOn, today, weeks = true))
    }

    /** "Matched your bank app 3 days ago" (bank), "Matched your app today" (wallet apps), "Counted yesterday" (cash). */
    fun lastCheck(ctx: Context, account: Account, today: LocalDate): String {
        val day = account.lastCheckedOn ?: return ctx.getString(R.string.cards_never_checked)
        val ago = DateText.daysAgo(ctx, day, today, weeks = true)
        return when (iconName(account)) {
            "bank" -> ctx.getString(R.string.cards_matched_bank, ago)
            "money", "house" -> ctx.getString(R.string.cards_counted, ago)
            else -> ctx.getString(R.string.cards_matched_app, ago)
        }
    }

    /** "PKR 4,100", or "−PKR 650" below zero (the minus goes before PKR, as in Figma). */
    fun balance(ctx: Context, paisa: Long, hidden: Boolean): String = when {
        hidden -> MoneyFormat.money(0, hidden = true)
        paisa < 0 -> MoneyFormat.moneyOut(paisa)
        else -> MoneyFormat.money(paisa)
    }

    /** Just the number: "100,084", "−650", or the hidden dots. */
    fun number(paisa: Long, hidden: Boolean): String = if (hidden) MoneyFormat.HIDDEN else MoneyFormat.amount(paisa)
}
