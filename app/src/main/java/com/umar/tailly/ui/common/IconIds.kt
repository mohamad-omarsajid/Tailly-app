package com.umar.tailly.ui.common

import android.content.Context

/**
 * Icon names ("bank", "fork_knife") to drawable ids, looked up once and remembered. Android's lookup by name
 * is slow (it searches the whole resource table) and rows asked for it on every redraw.
 */
object IconIds {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** The id of drawable ic_<name>, or 0 when there is none. */
    fun of(ctx: Context, name: String): Int = cache.getOrPut(name) {
        @Suppress("DiscouragedApi")
        ctx.resources.getIdentifier("ic_$name", "drawable", ctx.packageName)
    }
}
