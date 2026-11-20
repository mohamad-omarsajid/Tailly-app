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

/** Puts the keyboard away for this view's window and drops its focus. */
fun View.hideKeyboard() {
    (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(windowToken, 0)
    clearFocus()
}
