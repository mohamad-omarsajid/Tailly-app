package com.umar.tailly.ui.entry

import android.app.Activity
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import com.umar.tailly.R
import java.lang.ref.WeakReference

/**
 * Builds the next Add entry sheet's views ahead of time, while the app is idle, so tapping + or a Quick add
 * tile only has to show it. Building them on the tap (~45ms, ~85ms the first time on a slow phone) was the
 * biggest part of the delay before the sheet started to slide up.
 *
 * One spare set at a time, built for (and only handed to) the activity that is showing. A spare that is never
 * used costs a little memory and nothing else. The views are fresh, never shown before.
 */
object EntrySheetPrewarm {

    private var spare: View? = null
    private var owner: WeakReference<Activity>? = null
    private var scheduled = false

    /** Builds a spare when the main thread is next idle (does nothing if one is ready or already coming). */
    fun schedule(activity: Activity) {
        if (scheduled || (spare != null && owner?.get() === activity)) return
        scheduled = true
        val ref = WeakReference(activity)
        Looper.myQueue().addIdleHandler {
            scheduled = false
            val a = ref.get()
            if (a != null && !a.isFinishing && !a.isDestroyed) {
                // Same theme as the sheet's own window, and a FrameLayout parent like the sheet's content slot,
                // so the views come out exactly as an inflate on open would make them
                val ctx = android.view.ContextThemeWrapper(a, R.style.Tailly_BottomSheetDialog)
                val v = LayoutInflater.from(ctx).inflate(R.layout.entry_sheet_add, FrameLayout(ctx), false)
                // Measure it once at the screen's width now: text and keypad sizes worked out here are kept,
                // so laying it out when the sheet opens is quicker (measured: 30–37% janky frames → 24%)
                v.measure(
                    View.MeasureSpec.makeMeasureSpec(a.resources.displayMetrics.widthPixels, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                )
                spare = v
                owner = WeakReference(a)
            }
            false // once
        }
    }

    /** The spare views for [activity], or null (then the sheet builds its own as before). */
    fun take(activity: Activity?): View? {
        val v = spare ?: return null
        val ok = activity != null && owner?.get() === activity && v.parent == null
        spare = null
        owner = null
        return if (ok) v else null
    }
}
