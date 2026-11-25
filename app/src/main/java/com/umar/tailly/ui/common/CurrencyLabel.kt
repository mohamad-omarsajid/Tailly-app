package com.umar.tailly.ui.common

import android.content.Context
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatTextView

/**
 * The small "PKR" label next to a big number. Shows the code chosen in Settings › Currency
 * (MoneyFormat.currency) instead of the layout's text, so layouts don't need code to set it.
 * Set once when inflated: a screen opened after a currency change shows the new code.
 * Code may still set its own text afterwards (e.g. first-time setup, before the choice is saved).
 */
class CurrencyLabel @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.textViewStyle,
) : AppCompatTextView(context, attrs, defStyleAttr) {
    init {
        text = MoneyFormat.currency
    }
}
