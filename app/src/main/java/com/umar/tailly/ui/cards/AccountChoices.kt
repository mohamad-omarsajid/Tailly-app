package com.umar.tailly.ui.cards

import android.content.res.ColorStateList
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.umar.tailly.R
import com.umar.tailly.data.local.AccountColour
import kotlin.math.roundToInt

/** The Icon and Card colour rows of Edit account (Figma 264:12641, 264:12668). */
object AccountChoices {

    /**
     * Six round IconButtons, 10 apart: selected = 36 brand circle, others = 38 charcoal (as drawn in Figma).
     * Icons are 16, text/primary.
     */
    fun icons(row: LinearLayout, selected: String, onPick: (String) -> Unit) {
        val ctx = row.context
        val d = ctx.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).roundToInt()
        row.removeAllViews()
        CardsText.ICONS.forEachIndexed { i, (name, label) ->
            val isSelected = name == selected
            val size = dp(if (isSelected) 36 else 38)
            row.addView(ImageView(ctx).apply {
                setImageResource(CardsText.iconRes(ctx, name))
                imageTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.text_primary))
                setBackgroundResource(if (isSelected) R.drawable.bg_circle_brand else R.drawable.bg_circle_secondary)
                scaleType = ImageView.ScaleType.FIT_CENTER
                val pad = (size - dp(16)) / 2
                setPadding(pad, pad, pad, pad)
                contentDescription = ctx.getString(label)
                this.isSelected = isSelected
                setOnClickListener { if (name != selected) onPick(name) }
            }, LinearLayout.LayoutParams(size, size).apply { if (i > 0) marginStart = dp(10) })
        }
    }

    /** Chips 32 tall, 12 side padding, body/sm; selected = white pill with dark text. 8 apart. */
    fun colours(row: LinearLayout, selected: AccountColour, onPick: (AccountColour) -> Unit) {
        val ctx = row.context
        val d = ctx.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).roundToInt()
        row.removeAllViews()
        CardsText.COLOURS.forEachIndexed { i, (colour, label) ->
            val isSelected = colour == selected
            row.addView(TextView(ctx).apply {
                setTextAppearance(R.style.TextAppearance_Tailly_BodySm)
                setTextColor(ContextCompat.getColor(ctx, if (isSelected) R.color.text_inverse else R.color.text_secondary))
                setBackgroundResource(if (isSelected) R.drawable.bg_pill_white else R.drawable.bg_chip)
                gravity = Gravity.CENTER
                includeFontPadding = false
                maxLines = 1
                setPadding(dp(12), 0, dp(12), 0)
                text = ctx.getString(label)
                this.isSelected = isSelected
                setOnClickListener { if (colour != selected) onPick(colour) }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)).apply { if (i > 0) marginStart = dp(8) })
        }
    }
}
