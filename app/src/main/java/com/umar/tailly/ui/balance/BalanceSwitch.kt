package com.umar.tailly.ui.balance

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.umar.tailly.R

/**
 * Figma Switch (37:6832), drawn exactly: 44x24 track (action/primary when on), 20dp white thumb
 * 2dp from the edge with a soft shadow (0 2 5, bg/shadow). No Material purple anywhere.
 * The row around it handles taps and calls [setChecked].
 */
class BalanceSwitch @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private val onColor = ContextCompat.getColor(context, R.color.action_primary)
    private val offColor = ContextCompat.getColor(context, R.color.border_strong)
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumb = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_on_color)
        setShadowLayer(5 * density / 2f, 0f, 2 * density, ContextCompat.getColor(context, R.color.balance_switch_shadow))
    }
    private val rect = RectF()

    /** 0 = off, 1 = on; animated in between. */
    private var position = 0f
    private var animator: ValueAnimator? = null

    var isChecked: Boolean = false
        private set

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null) // shadow layer needs software drawing
    }

    fun setChecked(checked: Boolean, animate: Boolean = true) {
        if (checked == isChecked && animator == null) { position = if (checked) 1f else 0f; invalidate(); return }
        isChecked = checked
        animator?.cancel()
        val target = if (checked) 1f else 0f
        if (!animate || !isLaidOut) { position = target; invalidate(); return }
        animator = ValueAnimator.ofFloat(position, target).apply {
            duration = 150
            addUpdateListener { position = it.animatedValue as Float; invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { animator = null }
            })
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        // The view is taller than the 24dp track so the thumb's shadow isn't clipped; the track sits centred
        val w = width.toFloat(); val h = 24 * density
        val top = (height - h) / 2
        track.color = blend(offColor, onColor, position)
        rect.set(0f, top, w, top + h)
        canvas.drawRoundRect(rect, h / 2, h / 2, track)
        val inset = 2 * density
        val r = (h - 2 * inset) / 2
        val cx = inset + r + (w - 2 * inset - 2 * r) * position
        canvas.drawCircle(cx, top + h / 2, r, thumb)
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(shift: Int) = (((a shr shift) and 0xFF) + (((b shr shift) and 0xFF) - ((a shr shift) and 0xFF)) * t).toInt() and 0xFF
        return (ch(24) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}
