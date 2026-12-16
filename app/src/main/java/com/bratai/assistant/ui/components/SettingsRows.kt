package com.bratai.assistant.ui.components

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.bratai.assistant.R
import com.bratai.assistant.ui.theme.Dimens
import com.bratai.assistant.ui.theme.Theme

// Строка карточки настроек: иконка + заголовок/подпись + правая часть.
class ToggleRow(
    context: Context,
    iconRes: Int,
    title: String,
    subtitle: String
) : LinearLayout(context) {

    val toggle = Toggle(context)

    private val subtitleView = TextView(context)

    init {

        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL

        val icon = ImageView(context).apply {
            setImageResource(iconRes)
            setColorFilter(Theme.ACCENT)
            scaleType = ImageView.ScaleType.CENTER
        }

        addView(
            icon,
            LayoutParams(dp(26f), dp(26f))
        )

        val texts = LinearLayout(context).apply {
            orientation = VERTICAL
        }

        val titleView = TextView(context).apply {
            this.text = title
            textSize = 15.5f
            setTextColor(Theme.TEXT)
        }

        subtitleView.text = subtitle
        subtitleView.textSize = 12.5f
        subtitleView.setTextColor(Theme.TEXT_SECONDARY)
        subtitleView.setPadding(0, dp(2f), 0, 0)

        texts.addView(titleView)
        texts.addView(subtitleView)

        val textsParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        textsParams.marginStart = dp(14f)

        addView(texts, textsParams)

        toggle.layoutParams = LayoutParams(dp(Dimens.TOGGLE_WIDTH), dp(Dimens.TOGGLE_HEIGHT))

        addView(toggle)
    }

    fun setSubtitle(text: String) {
        subtitleView.text = text
    }

    private fun dp(value: Float): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}

// Кнопка-пилюля внутри карточки: заливка акцент 16%, обводка акцент 40%.
class AccentButton(context: Context, label: String) : TextView(context) {

    var onTap: (() -> Unit)? = null

    init {

        text = label
        textSize = 12.5f
        gravity = Gravity.CENTER
        setTextColor(Theme.TEXT_SEGMENT_ACTIVE)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(dp(16f), dp(8f), dp(16f), dp(8f))
        isClickable = true

        val background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(Dimens.BUTTON_RADIUS).toFloat()
            setColor(Theme.accent(41))
            setStroke(dp(1f), Theme.accent(102))
        }

        setBackground(background)

        setOnClickListener { onTap?.invoke() }
    }

    fun setLabel(value: String) {
        text = value
    }

    private fun dp(value: Float): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}

// Иконка слева в строке.
class RowIcon(context: Context, iconRes: Int) : ImageView(context) {

    init {
        setImageResource(iconRes)
        setColorFilter(Theme.ACCENT)
        scaleType = ImageView.ScaleType.CENTER
    }
}
