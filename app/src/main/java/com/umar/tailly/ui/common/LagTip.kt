package com.umar.tailly.ui.common

import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import androidx.fragment.app.FragmentActivity
import com.umar.tailly.R

/**
 * Notices when this phone struggles with the animations and offers, once, to make them lighter.
 *
 * While animations are full (Settings › Animations: Auto on a capable phone, or Full), Android reports how
 * long each frame took (free: it measures them anyway). Frames over 32ms are ones you can feel. If, after
 * at least 240 frames of using the app, more than a quarter were that slow, a tip appears:
 * "Feeling slow? Lighter animations can help this phone. [Make lighter]". It shows once ever. A phone that
 * stays smooth for 900 frames is left alone for the rest of the session (measuring stops).
 */
object LagTip {

    private const val PREFS = "motion"
    private const val KEY_SHOWN = "lag_tip_shown"
    private const val SLOW_NS = 32_000_000L
    private const val MIN_FRAMES = 240
    private const val SMOOTH_AFTER = 900

    private var thread: HandlerThread? = null

    fun watch(activity: FragmentActivity) {
        val prefs = activity.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_SHOWN, false) || Motion.lite) return
        val t = thread ?: HandlerThread("tailly-frames").also { it.start(); thread = it }
        var frames = 0
        var slow = 0
        lateinit var listener: Window.OnFrameMetricsAvailableListener
        listener = Window.OnFrameMetricsAvailableListener { window, metrics, _ ->
            // Only frames where something moved count (first frame of a screen is always slow: skip it)
            if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return@OnFrameMetricsAvailableListener
            frames++
            if (metrics.getMetric(FrameMetrics.TOTAL_DURATION) > SLOW_NS) slow++
            val done = when {
                Motion.lite -> true // already lighter (changed in Settings meanwhile)
                frames >= MIN_FRAMES && slow * 4 > frames -> {
                    window.decorView.post { show(activity) }
                    true
                }
                frames >= SMOOTH_AFTER -> true // this phone carries the animations fine
                else -> false
            }
            if (done) window.decorView.post { runCatching { window.removeOnFrameMetricsAvailableListener(listener) } }
        }
        runCatching { activity.window.addOnFrameMetricsAvailableListener(listener, Handler(t.looper)) }
    }

    private fun show(activity: FragmentActivity) {
        if (activity.isFinishing || activity.isDestroyed) return
        val prefs = activity.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_SHOWN, false)) return
        prefs.edit().putBoolean(KEY_SHOWN, true).apply()
        com.umar.tailly.ui.entry.EntryUi.snackbar(activity, activity.getString(R.string.motion_tip), actionText = activity.getString(R.string.motion_tip_action)) {
            Motion.setMode(activity, Motion.Mode.LIGHT)
        }
    }
}
