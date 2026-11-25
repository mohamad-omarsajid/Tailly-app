package com.umar.tailly.ui.common

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.snackbar.Snackbar
import com.umar.tailly.R
import kotlinx.coroutines.launch

/**
 * The app's one snackbar: the white pill that says what just happened, with an optional Undo.
 * Part of the shared kit, so every area (money, people, tasks, settings) shows the same message style.
 */
object TaillySnackbar {

    /**
     * Figma snackbar ("Lunch with friends saved.  Undo"): a centred white pill, dark text, dark medium "Undo".
     * Shown on the screen underneath (navHost), above the SmartAddBox / nav when they're visible, or above [anchor].
     */
    fun show(activity: FragmentActivity, message: CharSequence, anchor: View? = null, actionText: CharSequence? = null, onUndo: (() -> Unit)?) {
        val parent = activity.findViewById<View>(R.id.navHost) ?: return
        val bar = Snackbar.make(parent, message, Snackbar.LENGTH_LONG)
        val ink = ContextCompat.getColor(activity, R.color.text_inverse)
        if (onUndo != null) bar.setAction(actionText ?: activity.getString(R.string.undo)) { onUndo() }
        bar.setTextColor(ink)
        bar.setActionTextColor(ink)
        val view = bar.view
        view.setBackgroundResource(R.drawable.bg_pill_white)
        view.backgroundTintList = null
        (view.layoutParams as? FrameLayout.LayoutParams)?.let {
            it.width = ViewGroup.LayoutParams.WRAP_CONTENT
            it.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            view.layoutParams = it
        }
        view.findViewById<TextView>(com.google.android.material.R.id.snackbar_text)?.apply {
            setTextAppearance(R.style.TextAppearance_Tailly_BodyMd)
            setTextColor(ink)
        }
        view.findViewById<TextView>(com.google.android.material.R.id.snackbar_action)?.apply {
            setTextAppearance(R.style.TextAppearance_Tailly_BodyMd_Medium)
            setTextColor(ink)
        }
        val target = anchor
            ?: activity.findViewById<View>(R.id.smartAdd)?.takeIf { it.isShown }
            ?: activity.findViewById<View>(R.id.nav)?.takeIf { it.isShown }
        if (target != null) bar.anchorView = target
        // The pill pops in (grows from 80% and fades in) instead of sliding up from the bottom edge, and a
        // light "done" tap confirms the save in the hand
        bar.animationMode = Snackbar.ANIMATION_MODE_FADE
        parent.confirmHaptic()
        bar.show()
    }

    /**
     * Runs an Undo. If it fails, says so: a silent failure would leave the user believing
     * the entry was taken back when it wasn't.
     */
    fun runUndo(activity: FragmentActivity, undo: suspend () -> Unit) {
        activity.lifecycleScope.launch {
            try {
                undo()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e // the screen is closing: not an error to report
            } catch (e: Exception) {
                show(activity, activity.getString(R.string.entry_undo_failed), onUndo = null)
            }
        }
    }
}
