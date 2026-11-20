package com.umar.tailly.ui.common

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.activity.enableEdgeToEdge
import androidx.core.view.updatePadding

/**
 * Adds padding so this view's content never sits under the status bar, the gesture bar
 * or the on-screen keyboard.
 *
 * Why we need it: on new Android versions apps draw edge-to-edge (behind the bars), and the
 * keyboard no longer pushes the screen up by itself. "Insets" are the sizes of those bars
 * and the keyboard, and Android sends them to us whenever they change, e.g. keyboard opens.
 */
fun View.padForSystemBarsAndKeyboard() {
    // Remember the padding from XML so we add to it instead of replacing it
    val startLeft = paddingLeft
    val startTop = paddingTop
    val startRight = paddingRight
    val startBottom = paddingBottom

    ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
        // For each side, the bigger of: system bar or keyboard
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
        view.updatePadding(
            left = startLeft + bars.left,
            top = startTop + bars.top,
            right = startRight + bars.right,
            bottom = startBottom + bars.bottom,
        )
        insets
    }
}

/**
 * Fades in the shell's status bar scrim as this page scrolls, so cards never sit under the clock,
 * while the glow at the top stays fully visible when the page is at rest (as in Figma).
 */
fun androidx.core.widget.NestedScrollView.driveStatusScrim() {
    val fadeOver = 24 * resources.displayMetrics.density
    fun update(y: Int) {
        rootView.findViewById<View>(com.umar.tailly.R.id.statusScrim)?.alpha = (y / fadeOver).coerceIn(0f, 1f)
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
