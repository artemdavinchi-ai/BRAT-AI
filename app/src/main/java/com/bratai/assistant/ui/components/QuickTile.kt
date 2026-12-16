package com.bratai.assistant.ui.components

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.bratai.assistant.R
import com.bratai.assistant.ui.theme.Dimens
import com.bratai.assistant.ui.theme.Theme

// Ярлык-плитка: иконка, название, вторая строка. Стекло, радиус 16dp.
class QuickTile(
    context: Context,
    iconRes: Int,
    title: String,
    onClick: () -> Unit
) : LinearLayout(context) {

    private val subtitleView = TextView(context)

    init {

        orientation = VERTICAL
        gravity = Gravity.CENTER

        val background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(Dimens.TILE_RADIUS).toFloat()
            setColor(Theme.white(14))
            setStroke(dp(1f), Theme.white(26))
        }

        setBackground(background)
        isClickable = true
        isFocusable = true

        setOnClickListener { onClick() }

        val icon = ImageView(context).apply {
            setImageResource(iconRes)
            setColorFilter(Theme.ACCENT)
            scaleType = ImageView.ScaleType.CENTER
        }

        addView(
            icon,
            LayoutParams(dp(24f), dp(24f))
        )

        val titleView = TextView(context).apply {
            text = title
            textSize = 11.5f
            setTextColor(Theme.TEXT_TILE)
            typeface = android.graphics.Typeface.create(
                android.graphics.Typeface.DEFAULT,
                android.graphics.Typeface.BOLD
            )
            setPadding(0, dp(8f), 0, 0)
        }

        addView(
            titleView,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        )

        subtitleView.apply {
            textSize = 11f
            setTextColor(Theme.TEXT_SECONDARY)
            setPadding(0, dp(2f), 0, 0)
        }

        addView(
            subtitleView,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        )

        minimumHeight = dp(Dimens.TILE_MIN_HEIGHT)
    }

    fun setSubtitle(text: String) {
        subtitleView.text = text
    }

    private fun dp(value: Float): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}
