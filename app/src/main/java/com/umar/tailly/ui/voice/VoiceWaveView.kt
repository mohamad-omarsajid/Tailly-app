package com.umar.tailly.ui.voice

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import com.umar.tailly.R
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * _VoiceSheet/Wave (Figma 132:4794): a liquid-glass drop over three weaving glow lines
 * (white core, orange glow, orange halo). Drawn in code because the Figma export uses blur and
 * glass filters a VectorDrawable can't hold. Nominal size 300 × 96dp.
 *
 * [level] 0..1 comes from SpeechRecognizer.onRmsChanged; [listening] = false draws the idle
 * (almost flat) state used by "couldn't hear".
 */
class VoiceWaveView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val dp = resources.displayMetrics.density
    private val brand = ContextCompat.getColor(context, R.color.bg_brand)
    private val core = ContextCompat.getColor(context, R.color.text_primary)

    /** Voice loudness, 0..1. Smoothed while drawing. */
    var level: Float = 0f
        set(value) { field = value.coerceIn(0f, 1f) }

    var listening: Boolean = false
        set(value) {
            field = value
            if (value) animator.start() else { animator.cancel(); shown = 0f; invalidate() }
        }

    private var shown = 0f
    private var phase = 0f

    private val animator = ValueAnimator.ofFloat(0f, (2 * PI).toFloat()).apply {
        duration = 2400
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            shown += (level - shown) * 0.18f
            invalidate()
        }
    }

    private fun stroke(width: Float, color: Int, blur: Float = 0f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = width * dp
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
        if (blur > 0) maskFilter = BlurMaskFilter(blur * dp, BlurMaskFilter.Blur.NORMAL)
    }

    private val halo = stroke(8f, brand, blur = 10f)
    private val glowA = stroke(2.5f, brand)
    private val glowB = stroke(1.5f, brand)
    private val corePaint = stroke(1.2f, core)

    private val dropGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = withAlpha(brand, 0.4f)
        maskFilter = BlurMaskFilter(24 * dp, BlurMaskFilter.Blur.OUTER)
    }
    private val dropFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(Color.WHITE, 0.06f) }
    private val dropInnerOrange = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = withAlpha(brand, 0.4f)
        maskFilter = BlurMaskFilter(16 * dp, BlurMaskFilter.Blur.NORMAL)
    }
    private val dropInnerWhite = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = withAlpha(Color.WHITE, 0.4f)
        maskFilter = BlurMaskFilter(6 * dp, BlurMaskFilter.Blur.NORMAL)
    }
    private val dropRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1 * dp
        color = withAlpha(Color.WHITE, 0.35f)
    }

    private val path = Path()
    private val oval = RectF()
    /** Scratch copy of [oval] for the inner shadows (onDraw must not allocate). */
    private val shifted = RectF()
    private val clip = Path()
    private val inner = Path()

    init {
        // BlurMaskFilter needs software drawing
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = resolveSize((300 * dp).toInt(), widthMeasureSpec)
        val h = resolveSize((96 * dp).toInt(), heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    /**
     * One line: amplitude fades to the ends (Gaussian envelope), like the Figma frames.
     * Idle keeps a 2dp ripple so the line isn't dead flat.
     */
    private fun line(amp: Float, freq: Float, offset: Float, shift: Float) {
        path.reset()
        val w = width.toFloat()
        val cy = height / 2f + shift * dp
        val steps = 60
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val env = exp(-((t - 0.5f) / 0.27f).let { it * it })
            val y = cy + amp * dp * env * sin(2 * PI.toFloat() * freq * t + phase + offset)
            val x = t * w
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val idleAmp = 2f
        val amp = if (listening) 4f + 8f * shown else idleAmp

        line(amp, 1.6f, 0f, 1.5f); canvas.drawPath(path, halo)
        canvas.drawPath(path, glowA)
        line(amp * 0.85f, 1.9f, PI.toFloat() * 0.8f, -1.5f); canvas.drawPath(path, glowB)
        line(amp * 1.05f, 1.75f, PI.toFloat() * 1.15f, -1.0f); canvas.drawPath(path, corePaint)

        // The glass drop: 64 × 62 centred
        val cx = width / 2f
        val cy = height / 2f
        oval.set(cx - 32 * dp, cy - 31 * dp, cx + 32 * dp, cy + 31 * dp)
        canvas.drawOval(oval, dropGlow)
        canvas.drawOval(oval, dropFill)

        clip.reset(); clip.addOval(oval, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clip)
        // Inner orange glow at the bottom edge (shadow offset up 8)
        shifted.set(oval); shifted.offset(0f, -8 * dp)
        inner.reset(); inner.addOval(shifted, Path.Direction.CW)
        inner.fillType = Path.FillType.INVERSE_WINDING
        canvas.drawPath(inner, dropInnerOrange)
        // White highlight on the top-left inner edge (offset 5, 6)
        shifted.set(oval); shifted.offset(5 * dp, 6 * dp)
        inner.reset(); inner.addOval(shifted, Path.Direction.CW)
        inner.fillType = Path.FillType.INVERSE_WINDING
        canvas.drawPath(inner, dropInnerWhite)
        canvas.restore()

        oval.inset(0.5f * dp, 0.5f * dp)
        canvas.drawOval(oval, dropRim)
    }

    private fun withAlpha(color: Int, alpha: Float) =
        Color.argb((alpha * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color))
}
