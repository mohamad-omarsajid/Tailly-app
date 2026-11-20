package com.umar.tailly.ui.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.umar.tailly.R

/**
 * The profile picture when the user hasn't picked a photo: their initials ("Sara Ahmed" → "SA") in
 * brand orange on the subtle brand circle, the same look as people's initials elsewhere.
 * (The Figma sample photo only belongs to the debug demo profile, which sets it explicitly.)
 */
object Avatars {

    fun initials(name: String): String {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return when {
            parts.isEmpty() -> "?"
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> (parts[0].take(1) + parts[1].take(1)).uppercase()
        }
    }

    /** A round [sizeDp] badge with the initials of [name]. */
    fun forName(ctx: Context, name: String, sizeDp: Int = 48): Drawable {
        val px = (sizeDp * ctx.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        val key = Key(initials(name), px, ContextCompat.getColor(ctx, R.color.bg_brand_subtle), ContextCompat.getColor(ctx, R.color.text_brand))
        // Same badge as last time (the profile re-emits often): reuse its bitmap. A new Drawable each call,
        // since two views can't share one Drawable's bounds.
        val bmp = synchronized(this) { last?.takeIf { it.first == key }?.second }
            ?: draw(ctx, key).also { synchronized(this) { last = key to it } }
        return BitmapDrawable(ctx.resources, bmp)
    }

    private data class Key(val initials: String, val px: Int, val circleColour: Int, val textColour: Int)

    private var last: Pair<Key, Bitmap>? = null

    private fun draw(ctx: Context, key: Key): Bitmap {
        val px = key.px
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val circle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = key.circleColour }
        canvas.drawCircle(px / 2f, px / 2f, px / 2f, circle)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = key.textColour
            textSize = px * 0.38f
            textAlign = Paint.Align.CENTER
            typeface = runCatching { ResourcesCompat.getFont(ctx, R.font.geist_medium) }.getOrNull()
        }
        val y = px / 2f - (text.descent() + text.ascent()) / 2f
        canvas.drawText(key.initials, px / 2f, y, text)
        return bmp
    }
}
