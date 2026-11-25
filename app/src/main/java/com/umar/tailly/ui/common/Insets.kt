package com.umar.tailly.ui.common

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.doOnLayout
import androidx.core.view.WindowInsetsCompat
import androidx.activity.enableEdgeToEdge
import androidx.core.view.updatePadding

/**
 * Fades in the shell's status bar scrim as this page scrolls, so cards never sit under the clock,
 * while the glow at the top stays fully visible when the page is at rest (as in Figma).
 */
fun androidx.core.widget.NestedScrollView.driveStatusScrim() {
    val fadeOver = dpF(24f)
    // Found once, not on every scroll frame (a lookup walks the whole screen)
    var scrim: View? = null
    fun update(y: Int) {
        val view = scrim ?: rootView.findViewById<View>(com.umar.tailly.R.id.statusScrim)?.also { scrim = it } ?: return
        val alpha = (y / fadeOver).coerceIn(0f, 1f)
        if (view.alpha != alpha) view.alpha = alpha
    }
    setOnScrollChangeListener { _: androidx.core.widget.NestedScrollView, _: Int, y: Int, _: Int, _: Int -> update(y) }
    post { update(scrollY) }
}

/**
 * Figma centres each line's glyphs inside its line height ("half leading").
 * Android always reserves the font's full ascent and descent, so a line height smaller than
 * the font (Anton balance at 1.0, card names at 0.85) leaves extra space.
 * This is how much Figma trims from the top and the bottom of the text: (ascent + descent − line height) / 2.
 */
fun android.widget.TextView.figmaLeadingTrim(lineHeightPx: Int): Float {
    val fm = paint.fontMetrics
    // With font padding on (the TextView default), Android reserves the font's top/bottom, not just ascent/descent
    val above = if (includeFontPadding) -fm.top else -fm.ascent
    val below = if (includeFontPadding) fm.bottom else fm.descent
    return ((above + below - lineHeightPx) / 2f).coerceAtLeast(0f)
}

/**
 * For a single-line TextView: pull the neighbours in by the trimmed amount, using negative margins,
 * so the text box is exactly [lineHeightPx] tall like the Figma text layer.
 * Call it after the text size is final. Safe to call again: it remembers the original margins.
 */
fun android.widget.TextView.trimToLineHeight(lineHeightPx: Int) {
    val params = layoutParams as? android.view.ViewGroup.MarginLayoutParams ?: return
    // Figma positions the baseline from ascent/descent, so drop Android's extra font padding first
    includeFontPadding = false
    @Suppress("UNCHECKED_CAST")
    val original = (getTag(com.umar.tailly.R.id.tag_original_margins) as? IntArray)
        ?: intArrayOf(params.topMargin, params.bottomMargin).also { setTag(com.umar.tailly.R.id.tag_original_margins, it) }
    val trim = figmaLeadingTrim(lineHeightPx).toInt()
    params.topMargin = original[0] - trim
    params.bottomMargin = original[1] - trim
    layoutParams = params
}

/**
 * A button label beside an icon inside a fixed-size button: with large system text "Add entry" was cut to
 * "Add". Shrinks the font (down to [minScale] of its size) until the label fits the room the button leaves
 * it. Safe to change the font here: the button's size is fixed, so nothing around it moves.
 */
fun android.widget.TextView.fitLabel(minScale: Float = 0.5f) {
    maxLines = 1
    ellipsize = android.text.TextUtils.TruncateAt.END // last resort if even the smallest size is too wide
    val row = parent as? android.view.ViewGroup ?: return
    val full = textSize
    row.doOnLayout {
        var room = row.width - row.paddingLeft - row.paddingRight
        for (i in 0 until row.childCount) {
            val child = row.getChildAt(i)
            val lp = child.layoutParams as? android.view.ViewGroup.MarginLayoutParams
            room -= (lp?.leftMargin ?: 0) + (lp?.rightMargin ?: 0)
            if (child !== this && child.visibility != View.GONE) room -= child.width
        }
        if (room <= 0) return@doOnLayout
        val measure = android.text.TextPaint(paint)
        var size = full
        while (size > full * minScale) {
            measure.textSize = size
            if (android.text.Layout.getDesiredWidth(text, measure) <= room) break
            size *= 0.94f
        }
        if (size != textSize) setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size.coerceAtLeast(full * minScale))
    }
}

/**
 * A big one-line figure (Home's total, a card balance) that always shows whole: it never wraps, and when
 * it is wider than its space it is drawn smaller (down to [minScale]) to fit.
 *
 * Why one line: with maxLines=1 alone, a long amount ("PKR 107,713.45") wrapped onto a hidden second line,
 * and Android then applied the tight line height to the visible line, cutting off the bottom of the digits.
 *
 * Why a scale and not a smaller font: a smaller font also made the line shorter, so everything below it
 * jumped up and down when the eye switched between "PKR ••••" and a long total. The scale is only how it
 * is drawn (pinned to one edge and the baseline): the line keeps its exact height and nothing moves.
 *
 * [target] is what gets widened and scaled: the text itself, or a row holding it with something beside
 * it ([extra] px wide, e.g. a card's copy button), so the two shrink together and the button stays on screen.
 */
fun android.widget.TextView.fitOneLine(
    minScale: Float = 0.5f,
    target: View = this,
    extra: Int = 0,
    /** Right-aligned (a card balance): shrinks towards its right edge instead of its left. */
    alignEnd: Boolean = false,
) {
    setHorizontallyScrolling(true)
    maxLines = 1
    val box = target.parent as? View ?: return
    box.doOnLayout {
        val params = target.layoutParams as? android.view.ViewGroup.MarginLayoutParams ?: return@doOnLayout
        val available = box.width - box.paddingLeft - box.paddingRight - params.leftMargin - params.rightMargin
        if (available <= 0) return@doOnLayout
        val textWidth = kotlin.math.ceil(android.text.Layout.getDesiredWidth(text, paint)).toInt() + paddingLeft + paddingRight
        val needed = textWidth + extra
        val scale = if (needed <= available) 1f else (available.toFloat() / needed).coerceAtLeast(minScale)
        // Wide enough to lay the whole line out (it is then drawn scaled back inside the space)
        val width = if (scale < 1f) needed else android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        if (params.width != width) {
            params.width = width
            target.layoutParams = params
        }
        target.pivotX = if (alignEnd) needed.toFloat() else 0f
        target.pivotY = ((if (target === this) 0 else top) + baseline).coerceAtLeast(0).toFloat()
        target.scaleX = scale
        target.scaleY = scale
    }
}

/**
 * Edge to edge with LIGHT status and navigation bar icons, always.
 * Tailly is dark only, so the plain enableEdgeToEdge() would pick dark icons when the phone
 * is in light mode, and they'd vanish on our charcoal background.
 */
fun androidx.activity.ComponentActivity.edgeToEdgeDark() {
    val transparent = android.graphics.Color.TRANSPARENT
    enableEdgeToEdge(
        statusBarStyle = androidx.activity.SystemBarStyle.dark(transparent),
        navigationBarStyle = androidx.activity.SystemBarStyle.dark(transparent),
    )
}
