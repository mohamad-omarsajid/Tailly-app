package com.umar.tailly.ui.common

import android.content.Context
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.TextViewCompat
import com.umar.tailly.R
import kotlin.math.roundToInt

/**
 * One line of a "where the money went" list: the name and amount over a thin bar.
 *
 *     Food                PKR 6,200
 *     ████████████░░░░░░░░░░░░░░░░░
 *
 * Money › Activity (top spending) and Insights both show these, so the row is built in one place.
 */
object CategoryBar {

    /**
     * [fraction] is how full the bar is, 0 to 1 (this amount ÷ the biggest amount in the list).
     * [gapAbovePx] is the space above the row, in pixels (0 for the first row).
     */
    fun make(ctx: Context, name: String, paisa: Long, hidden: Boolean, fraction: Float, gapAbovePx: Int): View {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = gapAbovePx }
        }

        val top = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        // The name takes the room that's left and ends in "…" rather than pushing the amount off screen
        top.addView(label(ctx, R.style.TextAppearance_Tailly_BodyMd, name).apply { ellipsize = TextUtils.TruncateAt.END },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = ctx.dp(8) })
        top.addView(label(ctx, R.style.TextAppearance_Tailly_BodyMd_Medium, MoneyFormat.money(paisa, hidden)))
        row.addView(top)

        val barHeight = ctx.dp(6)
        val track = FrameLayout(ctx).apply { setBackgroundResource(R.drawable.bg_track) }
        row.addView(track, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, barHeight).apply { topMargin = ctx.dp(6) })
        // The fill needs the track's width, which is only known after layout: post waits for that
        track.post {
            val fill = View(ctx).apply { setBackgroundResource(R.drawable.bg_track_fill_highlight) }
            // Never thinner than it is tall, so even a tiny share shows as a dot
            track.addView(fill, FrameLayout.LayoutParams((track.width * fraction).roundToInt().coerceAtLeast(barHeight), barHeight))
        }
        return row
    }

    private fun label(ctx: Context, style: Int, text: String) = TextView(ctx).apply {
        setTextAppearance(style)
        includeFontPadding = false
        TextViewCompat.setLineHeight(this, ctx.dp(20))
        maxLines = 1
        this.text = text
    }
}
