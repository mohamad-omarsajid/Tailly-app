package com.umar.tailly.ui.common

import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.interpolator.view.animation.FastOutLinearInInterpolator
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.interpolator.view.animation.LinearOutSlowInInterpolator
import com.umar.tailly.R

/**
 * Small, shared motion helpers. Every one animates only alpha, translation or scale (cheap, done on the
 * GPU with a hardware layer), uses the durations in values/motion.xml, and cancels what it replaces,
 * so fast taps never stack animations or leave a view half-faded.
 */
object Motion {
    val enter = LinearOutSlowInInterpolator()
    val exit = FastOutLinearInInterpolator()
    val move = FastOutSlowInInterpolator()

    fun duration(v: View, id: Int): Long = v.resources.getInteger(id).toLong()

    /**
     * Settings › Animations.
     *   FULL (default): everything. If a phone struggles, LagTip offers Light once (never again).
     *   AUTO: everything on phones that can carry it; LIGHT on low-end phones (found by itself).
     *   LIGHT: no decorative extras (sections rising in, the card fan, counting numbers),
     *   screens still slide. OFF: screens also change without sliding. Taps always respond.
     */
    enum class Mode { AUTO, FULL, LIGHT, OFF }

    var mode = Mode.FULL
        private set

    /** This phone looks low-end: Android's "low RAM" flag, 3 GB RAM or less, or 4 CPU cores or fewer. */
    var lowEnd = false
        private set

    /** Lite: decorative extras are skipped (LIGHT, OFF, or AUTO on a low-end phone). */
    var lite = false
        private set

    /** No screen slides either. */
    var off = false
        private set

    private const val PREFS = "motion"
    private const val KEY_MODE = "mode"

    fun init(ctx: android.content.Context) {
        val am = ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val mem = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        lowEnd = am.isLowRamDevice || mem.totalMem <= 3L * 1024 * 1024 * 1024 || Runtime.getRuntime().availableProcessors() <= 4
        // Read straight away (a tiny file), so the very first screen already moves the right way
        val saved = ctx.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).getString(KEY_MODE, null)
        mode = runCatching { Mode.valueOf(saved ?: Mode.FULL.name) }.getOrDefault(Mode.FULL)
        apply()
    }

    fun setMode(ctx: android.content.Context, m: Mode) {
        ctx.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit().putString(KEY_MODE, m.name).apply()
        mode = m
        apply()
    }

    private fun apply() {
        lite = when (mode) {
            Mode.FULL -> false
            Mode.LIGHT, Mode.OFF -> true
            Mode.AUTO -> lowEnd
        }
        off = mode == Mode.OFF
    }

    /** Decorative motion runs only when the setting allows it and Android's animations are on. */
    val extras: Boolean get() = !lite && android.animation.ValueAnimator.areAnimatorsEnabled()
}

/**
 * The press feedback of buttons (same as animator/press_scale) for views built in code: chips, icon
 * choices, cards. Built in code, not read from the XML file, so making many cards (Home's stack, Cards)
 * doesn't parse a file for each one.
 */
fun View.pressFeedback() {
    val press = resources.getInteger(R.integer.motion_press).toLong()
    val release = resources.getInteger(R.integer.motion_medium).toLong()
    fun scaleTo(value: Float, ms: Long, easing: android.animation.TimeInterpolator) =
        android.animation.ObjectAnimator.ofPropertyValuesHolder(
            null as Any?,
            android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, value),
            android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, value),
        ).apply { duration = ms; interpolator = easing }
    stateListAnimator = android.animation.StateListAnimator().apply {
        addState(intArrayOf(android.R.attr.state_enabled, android.R.attr.state_pressed), scaleTo(0.96f, press, Motion.move))
        addState(intArrayOf(), scaleTo(1f, release, PRESS_RELEASE))
    }
}

/** Release after a press: settles back with a very small overshoot (interpolator/press_release). */
private val PRESS_RELEASE = android.view.animation.OvershootInterpolator(1.4f)

/**
 * An eye "blink" after it is tapped: the new icon flips in from edge-on. Uses rotationX, not scale, so it
 * never fights the press animation that is still settling on the same button.
 */
fun View.pop() {
    animate().cancel()
    cameraDistance = 8000 * resources.displayMetrics.density
    rotationX = 90f
    animate().rotationX(0f).setDuration(Motion.duration(this, R.integer.motion_short)).setInterpolator(Motion.enter).start()
}

/**
 * A screen's sections arrive one after another: each visible child fades in and rises 12dp, 35ms after the
 * one before (the first [max] only; the rest just appear). Call once, after the first data is drawn.
 */
fun android.view.ViewGroup.staggerIn(max: Int = 6) {
    if (!Motion.extras) return // lite mode: sections just appear
    val lift = dpF(12f)
    val duration = Motion.duration(this, R.integer.motion_fade_in)
    var n = 0
    for (i in 0 until childCount) {
        val child = getChildAt(i)
        if (child.visibility != View.VISIBLE || n >= max) continue
        child.animate().cancel()
        child.alpha = 0f
        child.translationY = lift
        child.animate().alpha(1f).translationY(0f)
            .setStartDelay(35L * n).setDuration(duration).setInterpolator(Motion.enter)
            .withLayer().start()
        n++
    }
}

/**
 * A money figure counts up to its value (decelerating, under half a second) instead of appearing at once,
 * e.g. when an eye reveals a balance. [format] turns paisa into the text ("100,084"). Only the digits
 * change on each frame. In lite mode, or for 0, it is set straight away.
 */
fun TextView.countUpTo(paisa: Long, format: (Long) -> String) {
    (getTag(R.id.motion_count) as? android.animation.ValueAnimator)?.cancel()
    if (!Motion.extras || paisa == 0L) { text = format(paisa); return }
    val anim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 450
        interpolator = android.view.animation.DecelerateInterpolator(2f)
        addUpdateListener {
            // Whole rupees while counting, the exact value at the end
            val v = if (it.animatedFraction >= 1f) paisa else (paisa * it.animatedFraction).toLong() / 100 * 100
            text = format(v)
        }
    }
    setTag(R.id.motion_count, anim)
    anim.start()
}

/** A bar grows in from its left edge (spending bar, month segments). Once, when first drawn. */
fun View.growIn(delay: Long = 0) {
    if (!Motion.extras) return
    pivotX = 0f
    scaleX = 0f
    animate().scaleX(1f).setStartDelay(delay).setDuration(Motion.duration(this, R.integer.motion_medium) + 150)
        .setInterpolator(Motion.move).withLayer().start()
}

/**
 * Home's card stack fans in from the right edge, back card first, like cards dealt onto a table. Once.
 */
fun android.view.ViewGroup.fanIn() {
    if (!Motion.extras) return
    val shift = dpF(56f)
    for (i in 0 until childCount) {
        val card = getChildAt(i)
        card.translationX = shift
        card.alpha = 0f
        card.animate().translationX(0f).alpha(1f)
            .setStartDelay(60L * i).setDuration(Motion.duration(this, R.integer.motion_medium) + 80)
            .setInterpolator(android.view.animation.OvershootInterpolator(0.8f)).withLayer().start()
    }
}

/** Shows or hides with a short slide up/down and fade, then becomes GONE. [animate] false = instantly. */
fun View.showAnimated(show: Boolean, animate: Boolean = true) {
    val target = if (show) View.VISIBLE else View.GONE
    if (getTag(R.id.motion_target) == target) return
    setTag(R.id.motion_target, target)
    animate().cancel()
    val lift = dpF(16f)
    if (!animate) {
        isVisible = show
        alpha = 1f
        translationY = 0f
        return
    }
    if (show) {
        if (!isVisible) {
            alpha = 0f
            translationY = lift
            isVisible = true
        }
        animate().alpha(1f).translationY(0f)
            .setDuration(Motion.duration(this, R.integer.motion_short)).setInterpolator(Motion.enter)
            .withLayer().start()
    } else {
        if (!isVisible) return
        animate().alpha(0f).translationY(lift)
            .setDuration(Motion.duration(this, R.integer.motion_fade_in)).setInterpolator(Motion.exit)
            .withLayer()
            .withEndAction { isVisible = false; alpha = 1f; translationY = 0f }
            .start()
    }
}

/**
 * Swaps a TextView's text with a quick cross-fade (e.g. "PKR ••••" ↔ "PKR 4,100" when an eye is tapped).
 * Nothing happens when the text is the same.
 */
fun TextView.setTextFaded(value: CharSequence) {
    if (text.toString() == value.toString()) return
    animate().cancel()
    alpha = 0.15f
    text = value
    animate().alpha(1f).setDuration(Motion.duration(this, R.integer.motion_short)).setInterpolator(Motion.enter).start()
}

/**
 * A short "done" tap felt in the hand (a task ticked, something saved). Uses the phone's own confirm
 * pattern where it has one; nothing happens when the user turned touch feedback off.
 */
fun View.confirmHaptic() {
    performHapticFeedback(
        if (android.os.Build.VERSION.SDK_INT >= 30) android.view.HapticFeedbackConstants.CONFIRM
        else android.view.HapticFeedbackConstants.VIRTUAL_KEY,
    )
}

/**
 * A slow "breathing" glow (scale up a little and dim, then back) for something that is live, like the mic
 * while it listens. Only scale and alpha, so it costs almost nothing per frame. Returns the animator so it
 * can be stopped; null (no animation) in lite mode.
 */
fun View.breathe(): android.animation.Animator? {
    if (!Motion.extras) return null
    return android.animation.ObjectAnimator.ofPropertyValuesHolder(
        this,
        android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.14f),
        android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.14f),
        android.animation.PropertyValuesHolder.ofFloat(View.ALPHA, 1f, 0.6f),
    ).apply {
        duration = 900
        repeatMode = android.animation.ValueAnimator.REVERSE
        repeatCount = android.animation.ValueAnimator.INFINITE
        interpolator = android.view.animation.AccelerateDecelerateInterpolator()
        start()
    }
}

/**
 * A row that was not there before slides up 10dp and fades in (a task or entry just added), so new things
 * arrive instead of popping into place. GPU layer while it runs; nothing in lite mode.
 */
fun View.slideInNew(delay: Long = 0) {
    if (!Motion.extras) return
    alpha = 0f
    translationY = dpF(10f)
    animate().alpha(1f).translationY(0f).setStartDelay(delay)
        .setDuration(Motion.duration(this, R.integer.motion_medium) + 40).setInterpolator(Motion.enter).withLayer().start()
}

/** A small "ready" pop (96% → 100% with a little overshoot): a button that just became usable, a tab icon. */
fun View.readyPop(from: Float = 0.9f) {
    if (!Motion.extras) return
    animate().cancel()
    scaleX = from
    scaleY = from
    animate().scaleX(1f).scaleY(1f).setDuration(Motion.duration(this, R.integer.motion_medium))
        .setInterpolator(android.view.animation.OvershootInterpolator(2.2f)).start()
}

/** Which rows a list showed last time it was built (for [arrive]). */
private class RowsSeen {
    var seen: Set<Any> = emptySet()
    var current: MutableSet<Any> = mutableSetOf()
    var builds = 0
}

/** Call right before a list rebuilds its rows: what it showed last time is remembered for [arrive]. */
fun android.view.ViewGroup.beginRows() {
    val s = getTag(R.id.rows_seen) as? RowsSeen ?: RowsSeen().also { setTag(R.id.rows_seen, it) }
    s.seen = s.current
    s.current = mutableSetOf()
    s.builds++
}

/**
 * Call for each row as the list is rebuilt: a row whose [key] (task or entry id) wasn't there in the previous
 * build slides in. Nothing moves the first time a list is drawn, only things added after.
 */
fun android.view.ViewGroup.arrive(key: Any, row: View) {
    val s = getTag(R.id.rows_seen) as? RowsSeen ?: return
    s.current += key
    if (s.builds > 1 && key !in s.seen) row.slideInNew()
}
