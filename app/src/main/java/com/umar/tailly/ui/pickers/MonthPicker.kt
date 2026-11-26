package com.umar.tailly.ui.pickers

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.umar.tailly.R
import com.umar.tailly.ui.common.dp
import java.time.Month
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/**
 * Jump to any month: a year with arrows on top, and the twelve months as tiles under it.
 *
 *        ‹    2026    ›
 *     Jan  Feb  Mar  Apr
 *     May  Jun  Jul  Aug
 *     Sep  Oct [Nov] Dec
 *
 * Money › Activity opens it from the month title. Stepping month by month with the two arrows is fine
 * for "last month", but reaching last March took eight taps. This takes two.
 *
 * Months after [latest] (the current month) are dimmed and can't be picked: nothing can be logged there yet.
 */
object MonthPicker {

    fun show(host: Fragment, selected: YearMonth, latest: YearMonth = YearMonth.now(), onPick: (YearMonth) -> Unit) {
        TaskPickerSheet.show(host, host.getString(R.string.picker_month_title)) { sheet, container ->
            val ctx = container.context
            var year = selected.year

            val root = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(ctx.dp(16), 0, ctx.dp(16), ctx.dp(24))
            }

            // ── Year row ──
            val yearRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val previous = arrow(ctx, R.drawable.ic_caret_left, ctx.getString(R.string.picker_previous_year))
            val next = arrow(ctx, R.drawable.ic_caret_right, ctx.getString(R.string.picker_next_year))
            val yearText = TextView(ctx).apply {
                setTextAppearance(R.style.TextAppearance_Tailly_HeadingH5)
                gravity = Gravity.CENTER
            }
            yearRow.addView(previous)
            yearRow.addView(yearText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            yearRow.addView(next)
            root.addView(yearRow)

            // ── Twelve months, four a row ──
            val grid = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            root.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ctx.dp(12) })

            fun draw() {
                yearText.text = year.toString()
                // No years after the current one: every month there would be dimmed
                next.isEnabled = year < latest.year
                next.alpha = if (next.isEnabled) 1f else 0.3f
                grid.removeAllViews()
                Month.values().toList().chunked(4).forEachIndexed { r, months ->
                    val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                    months.forEachIndexed { i, month ->
                        val value = YearMonth.of(year, month)
                        val future = value.isAfter(latest)
                        val tile = TextView(ctx).apply {
                            text = month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
                            contentDescription = month.getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + year
                            gravity = Gravity.CENTER
                            setTextAppearance(R.style.TextAppearance_Tailly_BodyMd_Medium)
                            // The month on screen is the filled tile; the others are the usual picker tiles
                            val chosen = value == selected
                            setBackgroundResource(if (chosen) R.drawable.bg_segment_selected else R.drawable.picker_bg_tile)
                            setTextColor(ContextCompat.getColor(ctx, if (chosen) R.color.text_primary else R.color.text_secondary))
                            alpha = if (future) 0.3f else 1f
                            isEnabled = !future
                            setOnClickListener { onPick(value); sheet.dismiss() }
                        }
                        row.addView(tile, LinearLayout.LayoutParams(0, ctx.dp(48), 1f).apply { if (i > 0) marginStart = ctx.dp(8) })
                    }
                    grid.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (r > 0) topMargin = ctx.dp(8) })
                }
            }

            previous.setOnClickListener { year -= 1; draw() }
            next.setOnClickListener { if (year < latest.year) { year += 1; draw() } }
            draw()
            root
        }
    }

    /** A 44dp tap target around a 24dp caret. */
    private fun arrow(ctx: android.content.Context, icon: Int, description: String): View = ImageView(ctx).apply {
        setImageResource(icon)
        contentDescription = description
        scaleType = ImageView.ScaleType.CENTER
        imageTintList = ContextCompat.getColorStateList(ctx, R.color.text_primary)
        layoutParams = LinearLayout.LayoutParams(ctx.dp(44), ctx.dp(44))
    }
}
