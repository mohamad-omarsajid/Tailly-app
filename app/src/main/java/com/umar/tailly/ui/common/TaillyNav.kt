package com.umar.tailly.ui.common

import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.doOnLayout
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import com.umar.tailly.R
import com.umar.tailly.databinding.ViewTaillyNavBinding

/**
 * TaillyNav (Figma 109:3835): Home, Money, Tasks.
 * The open tab is a white pill with a filled dark icon and a medium label; the others are muted outlines.
 * Switching tabs slides the pill across and fades the icon and label colours, instead of jumping.
 */
class TaillyNav(private val binding: ViewTaillyNavBinding) {

    enum class Tab { HOME, MONEY, TASKS }

    private class TabViews(
        val root: LinearLayout,
        val icon: ImageView,
        val label: TextView,
        @DrawableRes val outline: Int,
        @DrawableRes val filled: Int,
    ) {
        var colourAnim: ValueAnimator? = null
    }

    private val tabs = mapOf(
        Tab.HOME to TabViews(binding.tabHome, binding.tabHomeIcon, binding.tabHomeLabel, R.drawable.ic_house, R.drawable.ic_house_fill),
        Tab.MONEY to TabViews(binding.tabMoney, binding.tabMoneyIcon, binding.tabMoneyLabel, R.drawable.ic_wallet, R.drawable.ic_wallet_fill),
        Tab.TASKS to TabViews(binding.tabTasks, binding.tabTasksIcon, binding.tabTasksLabel, R.drawable.ic_check_square, R.drawable.ic_check_square_fill),
    )

    private val ctx = binding.root.context
    private val active = ContextCompat.getColor(ctx, R.color.text_inverse)
    private val muted = ContextCompat.getColor(ctx, R.color.text_secondary)
    private val medium = ResourcesCompat.getFont(ctx, R.font.geist_medium)
    private val regular = ResourcesCompat.getFont(ctx, R.font.geist_regular)
    private val duration = ctx.resources.getInteger(R.integer.motion_medium).toLong()
    private val easing = FastOutSlowInInterpolator()
    private var current: Tab? = null

    init {
        // Rotation, font size changes: keep the pill on the open tab without animating
        // (only when the tabs really change size: a label's font switch also lays them out, mid-slide)
        binding.tabHome.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ ->
            if (r - l != or - ol) current?.let { placePill(it, animate = false) }
        }
    }

    fun setOnTabClick(onClick: (Tab) -> Unit) {
        tabs.forEach { (tab, views) -> views.root.setOnClickListener { onClick(tab) } }
    }

    fun select(selected: Tab) {
        if (selected == current) return
        val animate = current != null
        current = selected
        tabs.forEach { (tab, v) ->
            val on = tab == selected
            v.icon.setImageResource(if (on) v.filled else v.outline)
            v.label.typeface = if (on) medium else regular
            v.root.isSelected = on
            fadeColour(v, if (on) active else muted, animate)
            // The opened tab's icon pops in (filled now) as the pill glides under it
            if (on && animate) v.icon.readyPop(0.8f)
        }
        placePill(selected, animate)
    }

    /** The white pill sits behind the open tab (same size); it glides there when the tab changes. */
    private fun placePill(tab: Tab, animate: Boolean) {
        val pill: View = binding.navPill
        val target = tabs.getValue(tab).root
        target.doOnLayout {
            if (pill.layoutParams.width != target.width) {
                pill.layoutParams = pill.layoutParams.apply { width = target.width }
            }
            val x = target.left.toFloat()
            if (animate) {
                pill.animate().translationX(x).setDuration(duration).setInterpolator(easing).withLayer().start()
            } else {
                pill.animate().cancel()
                pill.translationX = x
            }
        }
    }

    private fun fadeColour(v: TabViews, to: Int, animate: Boolean) {
        v.colourAnim?.cancel()
        val apply = { c: Int ->
            v.label.setTextColor(c)
            v.icon.imageTintList = ColorStateList.valueOf(c)
        }
        val from = v.label.currentTextColor
        if (!animate || from == to) { apply(to); return }
        v.colourAnim = ValueAnimator.ofArgb(from, to).apply {
            duration = this@TaillyNav.duration
            interpolator = easing
            addUpdateListener { apply(it.animatedValue as Int) }
            start()
        }
    }
}
