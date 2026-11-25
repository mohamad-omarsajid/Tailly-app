package com.umar.tailly.ui.common

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import com.umar.tailly.databinding.ViewEmptyStateBinding

/**
 * Fills in the shared Figma EmptyState (res/layout/view_empty_state.xml):
 *     binding.emptyState.show(R.drawable.ic_users, R.string.people_empty_title, R.string.people_empty_message)
 * With [action] set, a secondary button ("Add a task", "Add entry") appears under the message.
 */
fun ViewEmptyStateBinding.show(
    @DrawableRes icon: Int,
    @StringRes title: Int,
    @StringRes message: Int,
    @StringRes action: Int? = null,
    onAction: (() -> Unit)? = null,
) {
    emptyIcon.setImageResource(icon)
    emptyTitle.setText(title)
    emptyMessage.setText(message)
    emptyAction.isVisible = action != null
    if (action != null) {
        emptyAction.setText(action)
        emptyAction.setOnClickListener { onAction?.invoke() }
    }
    // The first time this message shows here: its icon tile floats up a little and the words follow
    if (root.getTag(com.umar.tailly.R.id.empty_shown) != title) {
        root.setTag(com.umar.tailly.R.id.empty_shown, title)
        (emptyIcon.parent as? android.view.View ?: emptyIcon).readyPop(0.85f)
        emptyTitle.slideInNew(40)
        emptyMessage.slideInNew(80)
        if (action != null) emptyAction.slideInNew(120)
    }
}
