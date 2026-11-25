package com.umar.tailly.ui.common

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatTextView

/**
 * A TextView turned a quarter left, so it reads from bottom to top.
 * Used for the account name strip on AccountCard, the part that peeks out of the Home card stack.
 *
 * android:rotation would only rotate the drawing, not the space the view takes up.
 * Here we measure with width and height swapped, then rotate the canvas when drawing,
 * so the layout around it sees the real (tall and narrow) size.
 *
 * It also trims the space above the first line the way Figma does for a line height smaller
 * than the font (card names use 0.85): see [figmaLeadingTrim].
 */
class VerticalTextView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : AppCompatTextView(context, attrs) {

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Lay the text out as if the view were lying on its side...
        super.onMeasure(heightMeasureSpec, widthMeasureSpec)
        // ...then report the size standing up, minus the trimmed space.
        val trim = (2 * figmaLeadingTrim(lineHeight)).toInt()
        setMeasuredDimension((measuredHeight - trim).coerceAtLeast(0), measuredWidth)
    }

    override fun onDraw(canvas: Canvas) {
        val textLayout = layout ?: return
        paint.color = currentTextColor
        paint.drawableState = drawableState
        canvas.save()
        canvas.translate(0f, height.toFloat())
        canvas.rotate(-90f)
        canvas.translate(compoundPaddingLeft.toFloat(), extendedPaddingTop - figmaLeadingTrim(lineHeight))
        textLayout.draw(canvas)
        canvas.restore()
    }
}
