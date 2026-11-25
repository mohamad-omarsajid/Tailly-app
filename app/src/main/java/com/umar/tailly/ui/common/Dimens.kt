package com.umar.tailly.ui.common

import android.content.Context
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.fragment.app.Fragment
import kotlin.math.roundToInt

/** [v] dp in whole pixels (rounded). */
fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

fun View.dp(v: Int): Int = context.dp(v)

fun Fragment.dp(v: Int): Int = requireContext().dp(v)

/** [v] dp in exact (fractional) pixels, for translations, elevations and radii. */
fun Context.dpF(v: Float): Float = v * resources.displayMetrics.density

fun View.dpF(v: Float): Float = context.dpF(v)

/**
 * Lets a small control (a 24dp checkbox) take taps [extraDp] around it, through its parent,
 * so it is easy to hit with a finger without changing how it looks.
 */
fun View.expandTouchArea(extraDp: Int) {
    val parentView = parent as? View ?: return
    // After layout, when the control's place in its parent is known
    parentView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        val r = android.graphics.Rect()
        getHitRect(r)
        val extra = dp(extraDp)
        r.inset(-extra, -extra)
        parentView.touchDelegate = android.view.TouchDelegate(r, this)
    }
}

/** Puts the keyboard away for this view's window and drops its focus. */
fun View.hideKeyboard() {
    (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(windowToken, 0)
    clearFocus()
}
