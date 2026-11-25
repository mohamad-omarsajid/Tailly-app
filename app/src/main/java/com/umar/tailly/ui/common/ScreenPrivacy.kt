package com.umar.tailly.ui.common

import android.view.Window
import android.view.WindowManager

/**
 * Keeps the app out of screenshots and out of the recent-apps preview while App lock is on.
 *
 * Android takes a picture of every app for the recent-apps screen. Without this, someone could
 * see balances there without ever passing the lock. FLAG_SECURE tells Android to leave the window
 * out of that picture (and blocks screenshots and screen recording of it).
 *
 * It follows the App lock switch: lock off, screenshots work as normal.
 */
object ScreenPrivacy {

    private const val SECURE = WindowManager.LayoutParams.FLAG_SECURE

    /** Turns the protection on or off for one window. */
    fun apply(window: Window, secure: Boolean) {
        if (secure) window.addFlags(SECURE) else window.clearFlags(SECURE)
    }

    /**
     * A bottom sheet or dialog is its own window, so it needs the flag too:
     * it takes the same setting as the screen it opened from.
     */
    fun match(screen: Window, sheet: Window?) {
        sheet ?: return
        apply(sheet, secure = screen.attributes.flags and SECURE != 0)
    }
}
