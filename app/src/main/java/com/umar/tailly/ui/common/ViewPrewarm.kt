package com.umar.tailly.ui.common

import android.app.Activity
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import java.lang.ref.WeakReference

/**
 * Builds a screen's views ahead of time, when the app is idle, so opening it later only has to show them.
 * Cards uses it: building its page while a card flies out of Home's stack froze the flight for ~3 frames
 * (measured 120–170ms each on the emulator). One spare per layout, only for the activity that made it.
 */
object ViewPrewarm {

    private class Spare(val view: View, val owner: WeakReference<Activity>)

    private val spares = HashMap<Int, Spare>()
    private val scheduled = HashSet<Int>()

    /** Builds [layout] when the main thread is next idle (nothing if one is ready or already coming). */
    fun schedule(activity: Activity, layout: Int) {
        if (layout in scheduled || spares[layout]?.owner?.get() === activity) return
        scheduled += layout
        val ref = WeakReference(activity)
        Looper.myQueue().addIdleHandler {
            scheduled -= layout
            val a = ref.get()
            if (a != null && !a.isFinishing && !a.isDestroyed) {
                val v = LayoutInflater.from(a).inflate(layout, FrameLayout(a), false)
                spares[layout] = Spare(v, WeakReference(a))
            }
            false // once
        }
    }

    /** The spare views of [layout] for [activity], or null (then the screen inflates its own as usual). */
    fun take(activity: Activity?, layout: Int): View? {
        val s = spares.remove(layout) ?: return null
        return if (activity != null && s.owner.get() === activity && s.view.parent == null) s.view else null
    }
}
