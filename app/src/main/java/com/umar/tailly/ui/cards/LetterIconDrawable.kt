package com.umar.tailly.ui.cards

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import androidx.core.content.res.ResourcesCompat
import com.umar.tailly.R

/**
 * An account icon made of letters the person typed ("J" for JazzCash, "HB" for HBL), drawn like the other
 * icons: one colour (follows the ImageView's tint), centred, bold. 1 letter is big; 2 are a little smaller.
 */
class LetterIconDrawable(ctx: Context, text: String) : Drawable() {

    private val letters = text.trim().take(2).uppercase()
    private val size = (24 * ctx.resources.displayMetrics.density).toInt()
    private var tint: ColorStateList? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = runCatching { ResourcesCompat.getFont(ctx, R.font.geist_semibold) }.getOrNull()
        color = 0xFFFFFFFF.toInt()
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty || letters.isEmpty()) return
        paint.textSize = b.height() * if (letters.length == 1) 0.9f else 0.7f
        // Two letters that are too wide for the box shrink to fit
        val width = paint.measureText(letters)
        if (width > b.width() * 1.05f) paint.textSize *= b.width() * 1.05f / width
        val fm = paint.fontMetrics
        val baseline = b.exactCenterY() - (fm.ascent + fm.descent) / 2f
        canvas.drawText(letters, b.exactCenterX(), baseline, paint)
    }

    override fun setTintList(tint: ColorStateList?) {
        this.tint = tint
        applyTint()
    }

    override fun isStateful() = tint?.isStateful == true

    override fun onStateChange(state: IntArray): Boolean {
        val before = paint.color
        applyTint()
        return before != paint.color
    }

    private fun applyTint() {
        tint?.let { paint.color = it.getColorForState(state, it.defaultColor) }
        invalidateSelf()
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size
}
