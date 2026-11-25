package com.umar.tailly.ui.common

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs

/**
 * Turns paisa into the text Figma shows: 120,334 or 1,250.50.
 * Whole rupees show no decimals; anything with paisa shows two.
 * Always uses "," for thousands, whatever the phone's language, so amounts look the same everywhere.
 */
object MoneyFormat {

    private val symbols = DecimalFormatSymbols(Locale.US)
    private val whole = DecimalFormat("#,##0", symbols)

    /** The code before every amount when nothing has been chosen yet. */
    const val DEFAULT_CURRENCY = "PKR"

    /** Keeps the code and the number on one line. */
    const val NBSP = ' '

    /**
     * The currency code the user picked in Settings › Currency ("PKR", "USD"...). Only the code changes;
     * amounts are never converted. Kept in sync with ProfileStore.currency by TaillyApp (and by each screen's
     * state flow through TaillyApp.currency, so a screen never draws with a stale code).
     */
    @Volatile
    var currency: String = DEFAULT_CURRENCY

    /** 12033400 → "120,334". Negative amounts keep their minus sign. */
    fun amount(paisa: Long): String {
        val sign = if (paisa < 0) "−" else ""
        val p = abs(paisa)
        // Rupees and paisa are formatted as two whole numbers: 15050 → "150" + "." + "50"
        val rupees = whole.format(p / 100)
        val text = if (p % 100 == 0L) rupees else rupees + "." + (p % 100).toString().padStart(2, '0')
        return sign + text
    }

    /** The number, or [HIDDEN] when "Hide amounts" is on. */
    fun amountOrHidden(paisa: Long, hidden: Boolean): String = if (hidden) HIDDEN else amount(paisa)

    /** "PKR 1,500" (non-breaking space), "PKR ••••" when hidden. Negative values read "PKR −900". */
    fun money(paisa: Long, hidden: Boolean = false): String = withCode(amountOrHidden(paisa, hidden))

    /** "−PKR 1,500" (real minus before the code); the sign of [paisa] is ignored. */
    fun moneyOut(paisa: Long, hidden: Boolean = false): String = "−" + money(abs(paisa), hidden)

    /** "+PKR 1,500"; the sign of [paisa] is ignored. */
    fun moneyIn(paisa: Long, hidden: Boolean = false): String = "+" + money(abs(paisa), hidden)

    /** "−PKR 900" below zero, else "PKR 900", as Figma writes a balance. */
    fun signedMoney(paisa: Long, hidden: Boolean = false): String =
        if (paisa < 0) moneyOut(paisa, hidden) else money(paisa, hidden)

    /** Puts [code] (the current one unless given) before already formatted text: "1,500" → "PKR 1,500". */
    fun withCode(text: String, code: String = currency): String = "$code$NBSP$text"

    /** Stand-in when "Hide amounts" is on. */
    const val HIDDEN = "••••"
}
