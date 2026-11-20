package com.umar.tailly.ui.common

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import com.umar.tailly.R
import kotlin.math.roundToInt

/**
 * Figma Chip (37:7052): 36 tall pill, 16 side padding, 20dp icon, 12 between icon and label (body/md).
 * Selected = white pill (bg/inverse) with dark text; otherwise bg/tint with light text.
 * Used by Tasks list chips, Add entry categories, Activity filters, pickers.
 */
object Chips {
    fun make(
        ctx: Context,
        label: CharSequence,
        @DrawableRes icon: Int? = null,
        selected: Boolean = false,
        onClick: () -> Unit,
    ): LinearLayout {
        val d = ctx.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).roundToInt()
        val ink = ContextCompat.getColor(ctx, if (selected) R.color.text_inverse else R.color.text_primary)
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(36)
            setPadding(dp(16), 0, dp(16), 0)
            setBackgroundResource(if (selected) R.drawable.bg_pill_white else R.drawable.bg_chip)
            isSelected = selected
            setOnClickListener { onClick() }
            if (icon != null) addView(ImageView(ctx).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(ink)
            }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(12) })
            addView(TextView(ctx).apply {
                setTextAppearance(R.style.TextAppearance_Tailly_BodyMd)
                setTextColor(ink)
                maxLines = 1
                text = label
            })
        }
    }

    /** Layout params for a chip in a horizontal row: 36 tall, 8 apart. */
    fun rowParams(ctx: Context, first: Boolean) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.WRAP_CONTENT, (36 * ctx.resources.displayMetrics.density).roundToInt(),
    ).apply { if (!first) marginStart = (8 * ctx.resources.displayMetrics.density).roundToInt() }
}
