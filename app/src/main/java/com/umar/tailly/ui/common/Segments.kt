package com.umar.tailly.ui.common

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.doOnLayout
import com.umar.tailly.R

/**
 * SegmentedControl selection (Money sections, entry type, Insights, Categories): one highlight pill that
 * slides to the tapped segment while the text colours fade, instead of the pill jumping.
 *
 * The pill is drawn by the track (the segments' parent) under the segments, so nothing is re-laid out.
 */
object Segments {

    /** [segments] are direct children of one track view. The first call places the pill without moving it. */
    fun select(segments: List<TextView>, selected: Int) {
        val track = segments.firstOrNull()?.parent as? ViewGroup ?: return
        val ctx = track.context
        val drawable = (track.background as? PillTrack) ?: PillTrack(
            track.background,
            ContextCompat.getDrawable(ctx, R.drawable.bg_segment_selected)!!,
        ).also { track.background = it }
        val on = ContextCompat.getColor(ctx, R.color.text_primary)
        val off = ContextCompat.getColor(ctx, R.color.text_secondary)
        val first = drawable.pill.bounds.isEmpty && drawable.target.isEmpty
        segments.forEachIndexed { i, seg ->
            seg.background = null
            seg.isSelected = i == selected
            val to = if (i == selected) on else off
            val from = seg.currentTextColor
            if (first || from == to) seg.setTextColor(to)
            else ValueAnimator.ofArgb(from, to).apply {
                duration = Motion.duration(seg, R.integer.motion_medium)
                interpolator = Motion.move
                addUpdateListener { seg.setTextColor(it.animatedValue as Int) }
                start()
            }
        }
        val target = segments.getOrNull(selected) ?: return
        target.doOnLayout { drawable.moveTo(Rect(target.left, target.top, target.right, target.bottom), animate = !first, view = track) }
        // Size changes (rotation, larger text): follow the segment without animating
        if (track.getTag(R.id.segments_watched) == null) {
            track.setTag(R.id.segments_watched, true)
            track.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                val sel = (0 until (v as ViewGroup).childCount).map { v.getChildAt(it) }.firstOrNull { it.isSelected } ?: return@addOnLayoutChangeListener
                drawable.moveTo(Rect(sel.left, sel.top, sel.right, sel.bottom), animate = false, view = v)
            }
        }
    }

    /** The track's own background plus the moving pill. */
    private class PillTrack(private val track: Drawable?, val pill: Drawable) : Drawable() {
        val target = Rect()
        private var anim: ValueAnimator? = null

        fun moveTo(to: Rect, animate: Boolean, view: View) {
            if (to == target && (anim?.isRunning == true || pill.bounds == to)) return
            target.set(to)
            anim?.cancel()
            val from = Rect(pill.bounds)
            if (!animate || from.isEmpty) {
                pill.bounds = to
                invalidateSelf()
                return
            }
            anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = Motion.duration(view, R.integer.motion_medium)
                interpolator = Motion.move
                addUpdateListener {
                    val f = it.animatedFraction
                    pill.setBounds(
                        lerp(from.left, to.left, f), lerp(from.top, to.top, f),
                        lerp(from.right, to.right, f), lerp(from.bottom, to.bottom, f),
                    )
                    invalidateSelf()
                }
                start()
            }
        }

        private fun lerp(a: Int, b: Int, f: Float) = (a + (b - a) * f).toInt()

        override fun onBoundsChange(bounds: Rect) { track?.bounds = bounds }
        override fun draw(canvas: Canvas) {
            track?.draw(canvas)
            if (!pill.bounds.isEmpty) pill.draw(canvas)
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
        override fun getPadding(padding: Rect): Boolean = track?.getPadding(padding) ?: false
    }
}
