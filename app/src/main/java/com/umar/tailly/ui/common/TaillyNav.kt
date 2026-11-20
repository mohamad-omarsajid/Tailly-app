package com.umar.tailly.ui.common

import android.content.res.ColorStateList
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.umar.tailly.R
import com.umar.tailly.databinding.ViewTaillyNavBinding

/**
 * TaillyNav (Figma 109:3835): Home, Money, Tasks.
 * The open tab is a white pill with a filled dark icon and a medium label; the others are muted outlines.
 */
class TaillyNav(private val binding: ViewTaillyNavBinding) {

    enum class Tab { HOME, MONEY, TASKS }

    private class TabViews(
        val root: LinearLayout,
        val icon: ImageView,
        val label: TextView,
        @DrawableRes val outline: Int,
        @DrawableRes val filled: Int,
    )

    private val tabs = mapOf(
        Tab.HOME to TabViews(binding.tabHome, binding.tabHomeIcon, binding.tabHomeLabel, R.drawable.ic_house, R.drawable.ic_house_fill),
        Tab.MONEY to TabViews(binding.tabMoney, binding.tabMoneyIcon, binding.tabMoneyLabel, R.drawable.ic_wallet, R.drawable.ic_wallet_fill),
        Tab.TASKS to TabViews(binding.tabTasks, binding.tabTasksIcon, binding.tabTasksLabel, R.drawable.ic_check_square, R.drawable.ic_check_square_fill),
    )

    fun setOnTabClick(onClick: (Tab) -> Unit) {
        tabs.forEach { (tab, views) -> views.root.setOnClickListener { onClick(tab) } }
    }

    fun select(selected: Tab) {
        val ctx = binding.root.context
        val active = ContextCompat.getColor(ctx, R.color.text_inverse)
        val muted = ContextCompat.getColor(ctx, R.color.text_secondary)
        val medium = ResourcesCompat.getFont(ctx, R.font.geist_medium)
        val regular = ResourcesCompat.getFont(ctx, R.font.geist_regular)
        tabs.forEach { (tab, v) ->
            val on = tab == selected
            v.root.background = if (on) ContextCompat.getDrawable(ctx, R.drawable.bg_pill_white) else null
            v.icon.setImageResource(if (on) v.filled else v.outline)
            v.icon.imageTintList = ColorStateList.valueOf(if (on) active else muted)
            v.label.setTextColor(if (on) active else muted)
            v.label.typeface = if (on) medium else regular
            v.root.isSelected = on
        }
    }
}
