package com.umar.tailly.ui.common

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.umar.tailly.databinding.ViewEmptyStateBinding

/**
 * Fills in the shared empty state (res/layout/view_empty_state.xml).
 *
 * This is a Kotlin "extension function": it adds a show() function to the
 * generated ViewEmptyStateBinding class, so any screen can write:
 *     binding.emptyState.show(R.drawable.ic_people, R.string.people_empty_title, R.string.people_empty_message)
 */
fun ViewEmptyStateBinding.show(
    @DrawableRes icon: Int,
    @StringRes title: Int,
    @StringRes message: Int,
) {
    emptyIcon.setImageResource(icon)
    emptyTitle.setText(title)
    emptyMessage.setText(message)
}
