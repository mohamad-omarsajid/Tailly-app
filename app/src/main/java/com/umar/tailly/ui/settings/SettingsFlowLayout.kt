package com.umar.tailly.ui.settings

import android.content.Context
import android.util.AttributeSet
import android.view.ViewGroup
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Lays children left to right and wraps to the next line (Figma "flex-wrap", 10dp gap both ways).
 * Children on a line are centred vertically, so the 36dp selected icon lines up with the 38dp ones.
 */
class SettingsFlowLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ViewGroup(context, attrs) {

    private val gap = (10 * resources.displayMetrics.density).roundToInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val maxWidth = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        var x = 0
        var lineHeight = 0
        var height = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == GONE) continue
            measureChild(child, widthMeasureSpec, heightMeasureSpec)
            if (x > 0 && x + child.measuredWidth > maxWidth) {
                height += lineHeight + gap
                x = 0
                lineHeight = 0
            }
            x += child.measuredWidth + gap
            lineHeight = max(lineHeight, child.measuredHeight)
        }
        height += lineHeight
        setMeasuredDimension(
            resolveSize(maxWidth + paddingLeft + paddingRight, widthMeasureSpec),
            resolveSize(height + paddingTop + paddingBottom, heightMeasureSpec),
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val maxWidth = r - l - paddingLeft - paddingRight
        // Group children into lines first, so each line can centre its items
        val lines = mutableListOf<MutableList<android.view.View>>(mutableListOf())
        var x = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == GONE) continue
            if (x > 0 && x + child.measuredWidth > maxWidth) {
                lines += mutableListOf<android.view.View>()
                x = 0
            }
            lines.last() += child
            x += child.measuredWidth + gap
        }
        var y = paddingTop
        for (line in lines) {
            val lineHeight = line.maxOfOrNull { it.measuredHeight } ?: 0
            var cx = paddingLeft
            for (child in line) {
                val top = y + (lineHeight - child.measuredHeight) / 2
                child.layout(cx, top, cx + child.measuredWidth, top + child.measuredHeight)
                cx += child.measuredWidth + gap
            }
            y += lineHeight + gap
        }
    }
}
