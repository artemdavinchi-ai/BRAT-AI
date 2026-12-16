package com.bratai.assistant.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.animation.ValueAnimator
import com.bratai.assistant.R
import com.bratai.assistant.ui.OrbState
import com.bratai.assistant.ui.theme.Dimens
import com.bratai.assistant.ui.theme.Theme

// Сфера статуса: радиальные градиенты, вращающееся кольцо (API 29+),
// центральный круг с микрофоном / точками / эквалайзером.
// Тап = старт/стоп прослушивания (обрабатывает MainActivity).
class StatusOrb(context: Context) : View(context) {

    private var state = OrbState.IDLE

    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val coolPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val rect = RectF()

    private var micDrawable: Drawable? = null

    // Анимации.
    private var ringAnimator: ValueAnimator? = null
    private var pulseAnimator: ValueAnimator? = null
    private var beatAnimator: ValueAnimator? = null

    private var ringAngle = 0f
    private var pulseScale = 1f
    private var beatPhase = 0f

    private var paused = false

    init {

        micDrawable = try {
            context.getDrawable(R.drawable.ic_mic)?.apply {
                setTint(Theme.ORB_MIC)
            }
        } catch (e: Exception) {
            null
        }
    }

    fun setState(value: OrbState) {

        if (state == value) return

        state = value

        restartAnimators()
        invalidate()
    }

    fun pauseAnimations() {
        paused = true
        cancelAnimators()
        invalidate()
    }

    fun resumeAnimations() {

        if (!paused) return

        paused = false
        restartAnimators()
    }

    override fun onDetachedFromWindow() {
        cancelAnimators()
        super.onDetachedFromWindow()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!paused) {
            restartAnimators()
        }
    }

    override fun onDraw(canvas: Canvas) {

        val size = width.coerceAtMost(height).toFloat()

        if (size <= 0f) return

        val cx = width / 2f
        val cy = height / 2f

        val ballRadius = size / 2f * pulseScale

        // Ореол вокруг сферы: rgba(200,160,106,.30), 70dp разлёт.
        val haloRadius = ballRadius + dp(Dimens.RING_OFFSET_DP + 52f)

        haloPaint.shader = RadialGradient(
            cx, cy, haloRadius,
            intArrayOf(Theme.accent(77), Theme.accent(0)),
            floatArrayOf(0.55f, 1f),
            Shader.TileMode.CLAMP
        )

        canvas.drawCircle(cx, cy, haloRadius, haloPaint)

        // База: тёмный радиальный #1A1C21 → #0D0F12@78%.
        basePaint.shader = RadialGradient(
            cx, cy, ballRadius,
            intArrayOf(Theme.ORB_BASE_IN, Theme.ORB_BASE_OUT),
            floatArrayOf(0f, 0.78f),
            Shader.TileMode.CLAMP
        )

        canvas.drawCircle(cx, cy, ballRadius, basePaint)

        // Главный свет: от (32%, 28%): #FFF0D7 → акцент@34% → #785830@58% → прозрачный@72%.
        val lightX = cx - ballRadius * 0.36f
        val lightY = cy - ballRadius * 0.44f

        highlightPaint.shader = RadialGradient(
            lightX, lightY, ballRadius * 1.25f,
            intArrayOf(
                Theme.ORB_LIGHT,
                Theme.ACCENT,
                Theme.ORB_MID,
                Theme.accent(0)
            ),
            floatArrayOf(0f, 0.34f, 0.58f, 0.72f),
            Shader.TileMode.CLAMP
        )

        canvas.drawCircle(cx, cy, ballRadius, highlightPaint)

        // Холодный блик снизу-справа: rgba(90,140,200,.45) → прозрачный@62%.
        val coolX = cx + ballRadius * 0.36f
        val coolY = cy + ballRadius * 0.48f

        coolPaint.shader = RadialGradient(
            coolX, coolY, ballRadius * 1.1f,
            intArrayOf(Theme.cool(115), Theme.cool(0)),
            floatArrayOf(0f, 0.62f),
            Shader.TileMode.CLAMP
        )

        canvas.drawCircle(cx, cy, ballRadius, coolPaint)

        // Вращающееся кольцо снаружи — только API 29+ (SweepGradient).
        if (Build.VERSION.SDK_INT >= 29 && ringAngle >= 0f) {

            val ringRadius = ballRadius + dp(Dimens.RING_OFFSET_DP)

            rect.set(
                cx - ringRadius, cy - ringRadius,
                cx + ringRadius, cy + ringRadius
            )

            ringPaint.shader = SweepGradient(
                cx, cy,
                intArrayOf(
                    Theme.accent(0),
                    Theme.accent(190),
                    Theme.accent(40),
                    Theme.cool(150),
                    Theme.accent(0)
                ),
                floatArrayOf(0f, 0.25f, 0.45f, 0.7f, 1f)
            )

            ringPaint.strokeWidth = dp(2f)

            canvas.rotate(ringAngle, cx, cy)
            canvas.drawArc(rect, 0f, 359f, false, ringPaint)
            canvas.rotate(-ringAngle, cx, cy)
        }

        // Центральный круг 74dp.
        val centerRadius = dp(Dimens.CENTER_CIRCLE_DP) / 2f

        centerPaint.color = Theme.ORB_CENTER_BG
        canvas.drawCircle(cx, cy, centerRadius, centerPaint)

        centerPaint.style = Paint.Style.STROKE
        centerPaint.strokeWidth = dp(1f)
        centerPaint.color = Theme.ORB_CENTER_STROKE
        canvas.drawCircle(cx, cy, centerRadius, centerPaint)
        centerPaint.style = Paint.Style.FILL

        when (state) {

            OrbState.THINKING -> drawThinkingDots(canvas, cx, cy, centerRadius)

            OrbState.SPEAKING -> drawEqualizer(canvas, cx, cy, centerRadius)

            else -> drawMic(canvas, cx, cy)
        }
    }

    private fun drawMic(canvas: Canvas, cx: Float, cy: Float) {

        val drawable = micDrawable ?: return

        val size = dp(30f)
        val left = (cx - size / 2f).toInt()
        val top = (cy - size / 2f).toInt()

        drawable.setBounds(left, top, left + size.toInt(), top + size.toInt())
        drawable.draw(canvas)
    }


    private fun drawThinkingDots(canvas: Canvas, cx: Float, cy: Float, radius: Float) {

        dotPaint.color = Theme.ORB_MIC

        val offset = radius * 0.42f

        for (i in 0..2) {

            val phase = (beatPhase + i * 0.33f) % 1f

            val alpha = (255 * (0.35f + 0.65f * kotlin.math.sin(phase * Math.PI).toFloat()))
                .toInt().coerceIn(0, 255)

            dotPaint.alpha = alpha

            canvas.drawCircle(
                cx + (i - 1) * offset,
                cy,
                dp(3.2f),
                dotPaint
            )
        }

        dotPaint.alpha = 255
    }

    private fun drawEqualizer(canvas: Canvas, cx: Float, cy: Float, radius: Float) {

        barPaint.color = Theme.ORB_MIC

        val barWidth = dp(3.2f)
        val gap = dp(3.4f)

        val total = 5 * barWidth + 4 * gap

        var x = cx - total / 2f

        for (i in 0..4) {

            val phase = (beatPhase + i * 0.18f) % 1f

            val factor = 0.3f + 0.7f * kotlin.math.abs(
                kotlin.math.sin(phase * Math.PI).toFloat()
            )

            val barHeight = radius * 1.1f * factor

            canvas.drawRoundRect(
                RectF(x, cy - barHeight / 2f, x + barWidth, cy + barHeight / 2f),
                barWidth / 2f, barWidth / 2f,
                barPaint
            )

            x += barWidth + gap
        }
    }

    private fun restartAnimators() {

        cancelAnimators()

        if (paused) return

        // Кольцо: IDLE 18 с, LISTENING 6 с, THINKING 3 с, SPEAKING 6 с.
        val ringPeriod = when (state) {

            OrbState.LISTENING -> 6000L
            OrbState.THINKING -> 3000L
            OrbState.SPEAKING -> 6000L
            OrbState.IDLE -> 18000L
        }

        ringAnimator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = ringPeriod
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { animator ->
                ringAngle = animator.animatedValue as Float
                invalidate()
            }
            start()
        }

        // Пульсация масштаба в LISTENING: 1.0 ↔ 1.04.
        if (state == OrbState.LISTENING) {

            pulseAnimator = ValueAnimator.ofFloat(1f, 1.04f).apply {
                duration = 700
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener { animator ->
                    pulseScale = animator.animatedValue as Float
                }
                start()
            }
        } else {
            pulseScale = 1f
        }

        // Бит для точек и эквалайзера.
        if (state == OrbState.THINKING || state == OrbState.SPEAKING) {

            beatAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1100
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { animator ->
                    beatPhase = animator.animatedValue as Float
                }
                start()
            }
        }
    }

    private fun cancelAnimators() {

        ringAnimator?.cancel()
        ringAnimator = null

        pulseAnimator?.cancel()
        pulseAnimator = null

        beatAnimator?.cancel()
        beatAnimator = null
    }

    private fun dp(value: Float): Float {
        return value * resources.displayMetrics.density
    }
}
