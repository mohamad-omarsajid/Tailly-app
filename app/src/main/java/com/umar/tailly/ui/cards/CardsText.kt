package com.umar.tailly.ui.cards

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.umar.tailly.R
import com.umar.tailly.data.local.Account
import com.umar.tailly.data.local.AccountColour
import com.umar.tailly.data.local.AccountType
import com.umar.tailly.ui.common.MoneyFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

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

    /** Cash for the money icon; everything else is an account at a bank or wallet app. */
    fun typeFor(icon: String): AccountType = if (icon == "money") AccountType.CASH else AccountType.BANK

    /** "today", "yesterday", "3 days ago", "last week", "3 weeks ago", "on 2 Oct". */
    fun ago(ctx: Context, day: LocalDate, today: LocalDate): String =
        when (val days = ChronoUnit.DAYS.between(day, today).toInt()) {
            in Int.MIN_VALUE..0 -> ctx.getString(R.string.cards_day_today)
            1 -> ctx.getString(R.string.cards_day_yesterday)
            in 2..6 -> ctx.getString(R.string.cards_days_ago, days)
            in 7..13 -> ctx.getString(R.string.cards_last_week)
            in 14..30 -> ctx.getString(R.string.cards_weeks_ago, days / 7)
            else -> ctx.getString(R.string.cards_on_date, day.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)))
        }

    /** Account row meta on Money › Accounts: "Checked 3 days ago", or the below-zero warning. */
    fun rowMeta(ctx: Context, account: Account, balancePaisa: Long, today: LocalDate): String = when {
        balancePaisa < 0 -> ctx.getString(R.string.cards_below_zero)
        account.lastCheckedOn == null -> ctx.getString(R.string.cards_never_checked)
        else -> ctx.getString(R.string.cards_checked, ago(ctx, account.lastCheckedOn, today))
    }

    /** "Matched your bank app 3 days ago" (bank), "Matched your app today" (wallet apps), "Counted yesterday" (cash). */
    fun lastCheck(ctx: Context, account: Account, today: LocalDate): String {
        val day = account.lastCheckedOn ?: return ctx.getString(R.string.cards_never_checked)
        val ago = ago(ctx, day, today)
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
