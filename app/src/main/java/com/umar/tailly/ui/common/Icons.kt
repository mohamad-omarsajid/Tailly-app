package com.umar.tailly.ui.common

import androidx.annotation.DrawableRes
import com.umar.tailly.R
import com.umar.tailly.data.local.EntryType

/**
 * Which Phosphor icon each category and entry type uses (as in the Figma Recent and Activity lists).
 * Matched by category name, so renamed categories fall back to the tag icon.
 */
object Icons {

    @DrawableRes
    fun forCategory(name: String?): Int = when (name?.lowercase()) {
        "food" -> R.drawable.ic_fork_knife
        "transport" -> R.drawable.ic_car
        "bills" -> R.drawable.ic_lightbulb
        "shopping" -> R.drawable.ic_shopping_bag
        "health" -> R.drawable.ic_first_aid
        "education" -> R.drawable.ic_graduation_cap
        "family" -> R.drawable.ic_users_three
        "salary" -> R.drawable.ic_money
        "freelance" -> R.drawable.ic_briefcase
        "teaching" -> R.drawable.ic_chalkboard_teacher
        "gifts", "gift" -> R.drawable.ic_gift
        "sadqa", "charity" -> R.drawable.ic_hand_heart
        "home", "rent" -> R.drawable.ic_house
        "other income" -> R.drawable.ic_coins
        else -> R.drawable.ic_tag
    }

    @DrawableRes
    fun forEntry(type: EntryType, categoryName: String?): Int = when (type) {
        EntryType.INCOME, EntryType.EXPENSE -> forCategory(categoryName)
        EntryType.TRANSFER -> R.drawable.ic_arrows_left_right
        EntryType.LENT, EntryType.PAID_BACK -> R.drawable.ic_arrow_up_right
        EntryType.BORROWED, EntryType.GOT_BACK -> R.drawable.ic_arrow_down_left
        EntryType.ADJUSTMENT_IN, EntryType.ADJUSTMENT_OUT -> R.drawable.ic_scales
    }
}

/**
 * A category's icon: the one the user picked in Settings (saved as "fork_knife" → ic_fork_knife),
 * else one guessed from its name. EVERY screen asks here, so a category never shows two different icons.
 */
@DrawableRes
fun Icons.forCategory(ctx: android.content.Context, category: com.umar.tailly.data.local.Category?): Int {
    val picked = category?.icon?.let { ctx.resources.getIdentifier("ic_$it", "drawable", ctx.packageName) } ?: 0
    return if (picked != 0) picked else forCategory(category?.name)
}

/** An entry's icon: its category's icon for income and expenses, a fixed one for every other type. */
@DrawableRes
fun Icons.forEntry(ctx: android.content.Context, type: EntryType, category: com.umar.tailly.data.local.Category?): Int = when (type) {
    EntryType.INCOME, EntryType.EXPENSE -> forCategory(ctx, category)
    else -> forEntry(type, category?.name)
}
