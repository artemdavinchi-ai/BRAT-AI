package com.bratai.assistant.ui.components

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import com.bratai.assistant.ui.theme.Dimens
import com.bratai.assistant.ui.theme.Theme

// Переключатель 44×26dp: кружок акцентом, заливка вкл — акцент 32%.
class Toggle(context: Context) : View(context) {

    var on: Boolean = false
        private set

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var knobPosition = 0f

    private var animator: ValueAnimator? = null

    var onToggle: ((Boolean) -> Unit)? = null

    private val knobTravel: Float
        get() = (width - dp(Dimens.TOGGLE_KNOB) - dp(4f)).toFloat()

    init {

        isClickable = true

        setOnClickListener {
            setChecked(!on, true)
            onToggle?.invoke(on)
        }
    }

    fun setChecked(value: Boolean, animate: Boolean) {

        if (on == value) {
            return
        }

        on = value

        animator?.cancel()
        animator = null

        val target = if (on) 1f else 0f

        if (!animate) {
            knobPosition = target
            invalidate()
            return
        }

        animator = ValueAnimator.ofFloat(knobPosition, target).apply {
            duration = 160
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { animation ->
                knobPosition = animation.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {

        val radius = height / 2f

        trackPaint.color = if (on) Theme.accent(82) else Theme.white(24)

        canvas.drawRoundRect(
            0f, 0f, width.toFloat(), height.toFloat(),
            radius, radius,
            trackPaint
        )

        val knobX = dp(2f) + knobPosition * knobTravel

        knobPaint.color = if (on) Theme.ACCENT else Theme.TEXT_SECONDARY

        canvas.drawCircle(
            knobX + dp(Dimens.TOGGLE_KNOB) / 2f,
            height / 2f,
            dp(Dimens.TOGGLE_KNOB) / 2f,
            knobPaint
        )
    }

    private fun dp(value: Float): Float {
        return value * resources.displayMetrics.density
    }
}
