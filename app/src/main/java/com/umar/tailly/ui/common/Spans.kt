package com.umar.tailly.ui.common

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.MetricAffectingSpan
import androidx.annotation.ColorRes
import androidx.annotation.FontRes
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat

/** Draws part of a text in another font (TypefaceSpan(Typeface) needs Android 9; we support 8). */
class FontSpan(private val typeface: Typeface) : MetricAffectingSpan() {
    override fun updateDrawState(paint: TextPaint) = apply(paint)
    override fun updateMeasureState(paint: TextPaint) = apply(paint)
    private fun apply(paint: Paint) {
        paint.typeface = typeface
    }
}

/**
 * "PKR 120,334" where "PKR" is smaller and muted, as on every Figma amount.
 * The rest of the text keeps the TextView's own style.
 */
fun Context.moneyWithCurrency(
    amount: String,
    currencySizeSp: Int,
    @ColorRes currencyColor: Int,
    @FontRes currencyFont: Int? = null,
    currency: String = MoneyFormat.currency,
): CharSequence {
    val text = SpannableStringBuilder()
    text.append(currency)
    val end = text.length
    val sizePx = (currencySizeSp * resources.displayMetrics.scaledDensity).toInt()
    text.setSpan(AbsoluteSizeSpan(sizePx), 0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    text.setSpan(ForegroundColorSpan(ContextCompat.getColor(this, currencyColor)), 0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    if (currencyFont != null) {
        ResourcesCompat.getFont(this, currencyFont)?.let {
            text.setSpan(FontSpan(it), 0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
    // Non-breaking space: "PKR" and the number always stay on one line together
    text.append(" ").append(amount)
    return text
}
