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
        iconDrawable: android.graphics.drawable.Drawable? = null,
        onClick: () -> Unit,
    ): LinearLayout {
        val ink = ContextCompat.getColor(ctx, if (selected) R.color.text_inverse else R.color.text_primary)
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ctx.dp(36)
            setPadding(ctx.dp(16), 0, ctx.dp(16), 0)
            setBackgroundResource(if (selected) R.drawable.bg_pill_white else R.drawable.bg_chip)
            isSelected = selected
            setOnClickListener { onClick() }
            pressFeedback()
            if (icon != null || iconDrawable != null) addView(ImageView(ctx).apply {
                if (iconDrawable != null) setImageDrawable(iconDrawable) else setImageResource(icon!!)
                imageTintList = ColorStateList.valueOf(ink)
            }, LinearLayout.LayoutParams(ctx.dp(20), ctx.dp(20)).apply { marginEnd = ctx.dp(12) })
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
        LinearLayout.LayoutParams.WRAP_CONTENT, ctx.dp(36),
    ).apply { if (!first) marginStart = ctx.dp(8) }
}
