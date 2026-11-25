package com.umar.tailly.ui.common

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Wraps a sideways carousel (ViewPager2) that sits inside a vertical scroll view.
 *
 * Without it the scroll view steals the gesture as soon as a finger drifts a few pixels up or down,
 * so a slightly diagonal swipe scrolled the page instead of moving the cards and needed several tries.
 * Here, from the moment a finger lands, the scroll view is asked to wait; once the finger has moved
 * past the touch slop, a mostly sideways drag stays with the carousel and a mostly vertical one is
 * handed back to the page. Taps still reach the cards (nothing is consumed here).
 *
 * With a [pullDown] set, a clearly downward drag while [canPullDown] (the page is at its top) belongs to it
 * instead: Cards uses that to drag the card back down and return Home, the reverse of pulling it out.
 */
class NestedScrollableHost @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    interface PullDown {
        /** The finger is [dy] px below where it started (never negative). */
        fun onPull(dy: Float)
        /** Let go: [dy] px down, moving at [velocityY] px/s (positive = down). [cancelled] when the touch was taken. */
        fun onRelease(dy: Float, velocityY: Float, cancelled: Boolean)
    }

    var pullDown: PullDown? = null
    var canPullDown: () -> Boolean = { false }

    /** The same for a drag to the RIGHT while [canPullRight] (Cards: the first card, sliding back to Home). */
    var pullRight: PullDown? = null
    var canPullRight: () -> Boolean = { false }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var startX = 0f
    private var startY = 0f
    private var decided = false
    private var pulling = false
    private var sideways = false // the pull is to the right, not down
    private var velocity: VelocityTracker? = null

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = e.x
                startY = e.y
                decided = false
                pulling = false
                sideways = false
                velocity?.recycle()
                velocity = VelocityTracker.obtain().also { it.addMovement(e) }
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(e)
                if (!decided) {
                    val dx = abs(e.x - startX)
                    val dy = abs(e.y - startY)
                    if (dx > touchSlop || dy > touchSlop) {
                        decided = true
                        // Sideways wins unless the drag is clearly vertical (more than ~1.2x steeper)
                        val vertical = dy > dx * 1.2f
                        val down = e.y > startY
                        if (vertical && down && pullDown != null && canPullDown()) {
                            // The card is dragged down: this gesture is ours, not the page's
                            pulling = true
                            parent?.requestDisallowInterceptTouchEvent(true)
                            return true
                        }
                        if (!vertical && e.x > startX && pullRight != null && canPullRight()) {
                            // The first card is dragged right, back towards Home's stack: ours too
                            pulling = true
                            sideways = true
                            parent?.requestDisallowInterceptTouchEvent(true)
                            return true
                        }
                        parent?.requestDisallowInterceptTouchEvent(!vertical)
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
        }
        return false
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!pulling) return super.onTouchEvent(e)
        velocity?.addMovement(e)
        val target = if (sideways) pullRight else pullDown
        val dy = if (sideways) (e.x - startX - touchSlop).coerceAtLeast(0f) else (e.y - startY - touchSlop).coerceAtLeast(0f)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> target?.onPull(dy)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocity?.computeCurrentVelocity(1000)
                val vy = (if (sideways) velocity?.xVelocity else velocity?.yVelocity) ?: 0f
                pulling = false
                parent?.requestDisallowInterceptTouchEvent(false)
                target?.onRelease(dy, vy, cancelled = e.actionMasked == MotionEvent.ACTION_CANCEL)
                velocity?.recycle()
                velocity = null
            }
        }
        return true
    }
}
