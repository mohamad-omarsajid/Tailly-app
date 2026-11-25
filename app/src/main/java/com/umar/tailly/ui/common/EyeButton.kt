package com.umar.tailly.ui.common

import android.widget.ImageView
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.umar.tailly.R
import com.umar.tailly.app
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The eye on any screen's top bar: the same switch as Home's eye and Settings › Hide amounts. One tap shows
 * every amount and account number in the app, the next hides them all; every eye follows.
 */
object EyeButton {
    fun attach(host: Fragment, eye: ImageView) {
        eye.isVisible = true
        val store = host.requireContext().app.profileStore
        var shown: Boolean? = null
        host.viewLifecycleOwner.lifecycleScope.launch {
            host.viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                store.amountsHidden.distinctUntilChanged().collect { hidden ->
                    eye.setImageResource(if (hidden) R.drawable.ic_eye_slash else R.drawable.ic_eye)
                    eye.contentDescription = host.getString(if (hidden) R.string.home_show_amounts else R.string.home_hide_amounts)
                    if (shown != null && shown != hidden) eye.pop() // blink when it changes, not on first draw
                    shown = hidden
                }
            }
        }
        eye.setOnClickListener {
            host.viewLifecycleOwner.lifecycleScope.launch { store.setAmountsHidden(!store.amountsHidden.first()) }
        }
    }
}
