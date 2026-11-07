package com.umar.tailly.security

import android.os.SystemClock
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner

/**
 * Remembers whether the app is locked right now.
 *
 * - Every time the app starts fresh, it's locked.
 * - If you leave the app for more than 1 minute, it locks again.
 *   Shorter trips (checking a message, copying a number) don't ask for the PIN again.
 *
 * ProcessLifecycleOwner tells us when the WHOLE app goes to the background or comes back,
 * not just one screen.
 */
object AppLock : DefaultLifecycleObserver {

    private const val TIMEOUT_MILLIS = 60_000L

    var isLocked: Boolean = true
        private set

    private var wentToBackgroundAt = 0L

    /** Called once from TaillyApp when the app starts. */
    fun startWatching() {
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
    }

    fun unlock() {
        isLocked = false
    }

    override fun onStop(owner: LifecycleOwner) {
        // elapsedRealtime counts time since the phone booted. Changing the clock in Settings doesn't affect it.
        wentToBackgroundAt = SystemClock.elapsedRealtime()
    }

    override fun onStart(owner: LifecycleOwner) {
        val awayFor = SystemClock.elapsedRealtime() - wentToBackgroundAt
        if (wentToBackgroundAt > 0 && awayFor > TIMEOUT_MILLIS) {
            isLocked = true
        }
    }
}
