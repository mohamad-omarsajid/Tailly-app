package com.umar.tailly.ui.auth

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Edge-to-edge padding for the full-screen auth screens.
 *
 * Figma frames start under the status bar (their top padding is the XML paddingTop) and end with
 * [gapAboveBottomDp] + a 32dp home-indicator strip. On a phone that strip is the gesture/nav bar,
 * so the bottom becomes gap + max(nav bar, 32dp); when the keyboard is open the content sits 12dp above it.
 * [glow] (artwork placed from the frame's top edge) moves down with the status bar too.
 */
internal fun View.applyAuthInsets(gapAboveBottomDp: Int, glow: View? = null) {
    val density = resources.displayMetrics.density
    fun dp(v: Int) = (v * density).roundToInt()
    val startLeft = paddingLeft
    val startTop = paddingTop
    val startRight = paddingRight
    ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
        val bottom = if (ime.bottom > bars.bottom) ime.bottom + dp(12) else dp(gapAboveBottomDp) + max(bars.bottom, dp(32))
        view.updatePadding(
            left = startLeft + bars.left,
            top = startTop + bars.top,
            right = startRight + bars.right,
            bottom = bottom,
        )
        glow?.translationY = bars.top.toFloat()
        insets
    }
}
