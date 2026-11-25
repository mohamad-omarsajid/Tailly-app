package com.umar.tailly.ui.common

import android.content.Context
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.umar.tailly.R

/**
 * "Discard what you typed?" before a form with input closes on Back, the close X, a tap outside or a
 * swipe down. Without it, one Back press threw away a half-typed person, entry or account.
 */
object Discard {
    fun ask(ctx: Context, onDiscard: () -> Unit) {
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.discard_title)
            .setMessage(R.string.discard_message)
            .setPositiveButton(R.string.discard_yes) { _, _ -> onDiscard() }
            .setNegativeButton(R.string.discard_keep, null)
            .show()
    }
}
