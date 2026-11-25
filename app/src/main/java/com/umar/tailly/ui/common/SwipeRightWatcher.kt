package com.umar.tailly.ui.common

import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/**
 * Notices one gesture: a quick swipe from left to right. Home uses it to open the sidebar.
 *
 * It only WATCHES touches (MainActivity shows it every touch before the views get them) and never
 * takes one away, so scrolling, taps and the card stack keep working exactly as before.
 *
 * A swipe counts when the finger:
 * - moved right by at least [minDistancePx],
 * - moved sideways at least twice as far as up or down (so scrolling the page never triggers it),
 * - finished within [MAX_MILLIS] (a slow drag is not a swipe),
 * - did not start on a view that has its own sideways gesture ([isBlocked], e.g. the card stack).
 */
class SwipeRightWatcher(
    private val minDistancePx: Float,
    private val isBlocked: (x: Float, y: Float) -> Boolean,
    private val onSwipe: () -> Unit,
) {
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var tracking = false

    fun watch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                downTime = event.eventTime
                tracking = !isBlocked(downX, downY)
            }
            // A second finger means pinch or something else: not our swipe
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> tracking = false
            MotionEvent.ACTION_UP -> {
                if (!tracking) return
                tracking = false
                val dx = event.rawX - downX
                val dy = abs(event.rawY - downY)
                val quick = event.eventTime - downTime <= MAX_MILLIS
                if (quick && dx >= minDistancePx && dx >= dy * 2) onSwipe()
            }
        }
    }

    companion object {
        private const val MAX_MILLIS = 500L

        /** True when the point (screen coordinates) is on [view]. Used to skip views with their own gesture. */
        fun isOn(view: View?, x: Float, y: Float): Boolean {
            if (view == null || !view.isShown) return false
            val at = IntArray(2)
            view.getLocationOnScreen(at)
            return x >= at[0] && x <= at[0] + view.width && y >= at[1] && y <= at[1] + view.height
        }
    }
}
