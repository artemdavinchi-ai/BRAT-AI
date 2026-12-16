package com.bratai.assistant.ui.components

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.bratai.assistant.ui.theme.Dimens
import com.bratai.assistant.ui.theme.Theme

// Сегмент из трёх вариантов: активный — заливка акцентом 18%,
// текст #F0DCC0 полужирный.
class SegmentedControl(
    context: Context,
    private val labels: List<String>
) : LinearLayout(context) {

    private val segmentViews = ArrayList<TextView>()

    var selected = 0
        private set

    var onSelected: ((Int) -> Unit)? = null

    init {

        orientation = HORIZONTAL

        val container = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(Dimens.BUTTON_RADIUS + 3f).toFloat()
            setColor(Theme.white(12))
        }

        setBackground(container)
        setPadding(dp(3f), dp(3f), dp(3f), dp(3f))

        labels.forEachIndexed { index, label ->

            val segment = TextView(context).apply {
                text = label
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(0, dp(8f), 0, dp(8f))

                val params = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)

                if (index > 0) {
                    params.marginStart = dp(3f)
                }

                layoutParams = params

                setOnClickListener { select(index, true) }
            }

            segmentViews.add(segment)
            addView(segment)
        }

        render()
    }

    fun select(index: Int, notify: Boolean) {

        if (index !in labels.indices) return

        selected = index
        render()

        if (notify) {
            onSelected?.invoke(index)
        }
    }

    private fun render() {

        segmentViews.forEachIndexed { index, segment ->

            if (index == selected) {

                val active = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(Dimens.BUTTON_RADIUS).toFloat()
                    setColor(Theme.accent(46))
                }

                segment.background = active
                segment.setTextColor(Theme.TEXT_SEGMENT_ACTIVE)
                segment.typeface = Typeface.create(
                    Typeface.DEFAULT,
                    Typeface.BOLD
                )
            } else {

                segment.background = null
                segment.setTextColor(Theme.TEXT_SECONDARY)
                segment.typeface = Typeface.create(
                    Typeface.DEFAULT,
                    Typeface.NORMAL
                )
            }
        }
    }

    private fun dp(value: Float): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}
