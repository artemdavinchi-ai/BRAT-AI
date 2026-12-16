package com.bratai.assistant.ui.components

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import com.bratai.assistant.ui.PillFormatter
import com.bratai.assistant.ui.PillState
import com.bratai.assistant.ui.theme.Dimens
import com.bratai.assistant.ui.theme.Theme
import com.bratai.assistant.wake.WakeMode

// Пилюля статуса: стекло, точка с ореолом, текст состояния.
// Точка пульсирует в состоянии LISTENING (1.2 Гц).
class StatusPill(context: Context) : LinearLayout(context) {

    private val dot = DotView(context)

    private val label = TextView(context).apply {
        textSize = 13f
        setTextColor(Theme.TEXT_SECONDARY)
        setPadding(dp(10f), 0, dp(14f), 0)
    }

    private var pulseAnimator: ValueAnimator? = null

    init {

        orientation = HORIZONTAL
        gravity = android.view.Gravity.CENTER_VERTICAL

        val background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(Dimens.PILL_RADIUS).toFloat()
            setColor(Theme.white(14))
            setStroke(dp(1f), Theme.white(26))
        }

        setBackground(background)

        setPadding(dp(12f), dp(9f), dp(16f), dp(9f))

        addView(
            dot,
            LinearLayout.LayoutParams(dp(12f), dp(12f))
        )

        addView(
            label,
            LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT
            )
        )
    }

    fun render(state: PillState, wakeMode: WakeMode) {

        label.text = PillFormatter.text(state, wakeMode)
        label.setTextColor(
            if (state == PillState.READY) {
                Theme.TEXT_SECONDARY
            } else {
                Theme.TEXT
            }
        )

        dot.setColor(PillFormatter.dotColor(state))
        setPulsing(PillFormatter.pulsing(state))
    }

    fun setText(text: String) {
        // Живые обновления статуса из логики — текст без смены точки.
        label.text = text
    }

    private fun setPulsing(pulsing: Boolean) {

        pulseAnimator?.cancel()
        pulseAnimator = null

        if (!pulsing) {
            dot.setPulse(1f)
            return
        }

        // 1.2 Гц = период ~830 мс.
        pulseAnimator = ValueAnimator.ofFloat(1f, 1.6f).apply {
            duration = 415
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { animator ->
                dot.setPulse(animator.animatedValue as Float)
            }
            start()
        }
    }

    private class DotView(context: Context) : View(context) {

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val halo = Paint(Paint.ANTI_ALIAS_FLAG)

        private var color = Theme.SUCCESS
        private var pulse = 1f

        fun setColor(value: Int) {
            color = value
            invalidate()
        }

        fun setPulse(value: Float) {
            pulse = value
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {

            val cx = width / 2f
            val cy = height / 2f

            val haloRadius = (width / 2f) * pulse

            halo.color = color
            halo.alpha = (255 * 0.35f).toInt()

            canvas.drawCircle(cx, cy, haloRadius, halo)

            paint.color = color
            paint.alpha = 255

            canvas.drawCircle(cx, cy, width / 4f, paint)
        }
    }

    private fun dp(value: Float): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}
