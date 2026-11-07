package com.umar.tailly.ui.common

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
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
