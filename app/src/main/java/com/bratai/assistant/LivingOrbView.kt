package com.bratai.assistant

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.sin

internal class LivingOrbView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    private val palette = GlassPalette.load(context)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xF2F4FBFF.toInt()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        style = Paint.Style.FILL
    }
    private var phase = 0f
    private var audio = 0f
    private var mode = Mode.IDLE
    private enum class Mode { IDLE, LISTENING, THINKING, SPEAKING, ERROR }

    private val motion = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 7200L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }

    init {
        setLayerType(View.LAYER_TYPE_HARDWARE, null)
        motion.start()
        contentDescription = "Живое энергетическое ядро БРАТА"
    }

    fun setMode(value: String) {
        mode = when (value) {
            "listening" -> Mode.LISTENING
            "thinking" -> Mode.THINKING
            "speaking" -> Mode.SPEAKING
            "error" -> Mode.ERROR
            else -> Mode.IDLE
        }
        invalidate()
    }

    fun setAudioLevel(level: Float) {
        audio = ((level + 2f) / 12f).coerceIn(0f, 1f)
        if (mode == Mode.LISTENING) invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w / 2f
        val cy = h / 2f
        val base = minOf(w, h) * 0.39f
        val energy = when (mode) {
            Mode.LISTENING -> 1f + audio * 0.22f
            Mode.THINKING -> 1.10f
            Mode.SPEAKING -> 1.05f
            Mode.ERROR -> 0.92f
            Mode.IDLE -> 0.96f + 0.04f * sin(phase * Math.PI * 2).toFloat()
        }
        val r = base * energy

        // Soft volumetric aura.
        paint.shader = RadialGradient(cx, cy, r * 1.65f,
            intArrayOf(0x0055DDE0, palette.membrane, 0x0055DDE0),
            floatArrayOf(0f, 0.58f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r * 1.65f, paint)

        // Liquid, slightly offset inner light.
        val driftX = sin(phase * Math.PI * 2).toFloat() * r * 0.22f
        val driftY = cos(phase * Math.PI * 2 * 0.73).toFloat() * r * 0.18f
        paint.shader = RadialGradient(cx - r * 0.28f + driftX, cy - r * 0.34f + driftY,
            r * 1.45f, intArrayOf(palette.light, palette.core, palette.deep),
            floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r, paint)

        // Translucent fluid membranes: organic, non-mechanical contours.
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * 0.025f
        paint.color = palette.membrane
        for (layer in 0..2) {
            val path = Path()
            val rr = r * (0.78f + layer * 0.105f)
            for (i in 0..96) {
                val a = i * Math.PI * 2 / 96.0
                val wave = 1f + 0.035f * sin(a * 3.0 + phase * 6.28 + layer).toFloat()
                    + 0.018f * cos(a * 5.0 - phase * 5.1).toFloat()
                val x = cx + cos(a).toFloat() * rr * wave
                val y = cy + sin(a).toFloat() * rr * wave
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            paint.alpha = 85 - layer * 18
            canvas.drawPath(path, paint)
        }

        // Sparse holographic dust with deterministic paths.
        paint.style = Paint.Style.FILL
        for (i in 0 until 24) {
            val t = phase * Math.PI * 2 + i * 2.399
            val orbit = r * (1.12f + (i % 5) * 0.105f)
            val x = cx + cos(t).toFloat() * orbit
            val y = cy + sin(t * (0.72 + (i % 3) * 0.08)).toFloat() * orbit * 0.72f
            paint.color = palette.particle
            paint.alpha = (65 + 90 * (0.5 + 0.5 * sin(t * 1.7))).toInt().coerceIn(30, 155)
            canvas.drawCircle(x, y, if (i % 4 == 0) 2.2f else 1.2f, paint)
        }

        // Specular highlight gives the core a glass-like volume.
        paint.shader = RadialGradient(cx - r * 0.34f, cy - r * 0.4f, r * 0.72f,
            intArrayOf(0x99FFFFFF.toInt(), 0x22FFFFFF, 0x00FFFFFF),
            null, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r, paint)
        paint.shader = null
        paint.alpha = 255
        paint.style = Paint.Style.FILL

        // The monogram belongs to the orb itself, not to a TextView layered on top.
        glyphPaint.textSize = minOf(w, h) * 0.46f
        val metrics = glyphPaint.fontMetrics
        val baseline = cy - (metrics.ascent + metrics.descent) / 2f
        glyphPaint.setShadowLayer(r * 0.075f, 0f, 0f, palette.accent)
        canvas.drawText("Б", cx, baseline, glyphPaint)
        glyphPaint.clearShadowLayer()
    }

    override fun onDetachedFromWindow() {
        motion.cancel()
        super.onDetachedFromWindow()
    }
}