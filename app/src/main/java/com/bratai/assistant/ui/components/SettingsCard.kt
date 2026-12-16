package com.bratai.assistant.ui.components

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.bratai.assistant.R
import com.bratai.assistant.ui.theme.Dimens
import com.bratai.assistant.ui.theme.Theme

// Карточка настроек внизу главного экрана: прослушивание (тумблер),
// распознавание (сегмент из трёх), модель офлайн (кнопка).
class SettingsCard(context: Context) : LinearLayout(context) {

    val listenRow = ToggleRow(
        context,
        R.drawable.ic_clock,
        "Прослушивание",
        "режим: выключено"
    )

    val recognitionRow = RowIcon(context, R.drawable.ic_chat)

    val recognitionTitle = TextView(context)

    val networkView = TextView(context)

    val segment = SegmentedControl(context, listOf("Авто", "Облако", "Офлайн"))

    val modelRow = RowIcon(context, R.drawable.ic_download)

    val modelTitle = TextView(context)

    val modelSubtitle = TextView(context)

    val modelButton = AccentButton(context, "Скачать")

    init {

        orientation = VERTICAL

        val background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(Dimens.CARD_RADIUS).toFloat()
            setColor(Theme.white(14))
            setStroke(dp(1f), Theme.white(26))
        }

        setBackground(background)

        val sidePadding = dp(Dimens.SIDE * 0.9f)

        setPadding(sidePadding, dp(6f), sidePadding, dp(10f))

        // Строка 1: прослушивание.
        listenRow.setPadding(0, dp(10f), 0, dp(10f))

        addView(listenRow)

        addView(
            divider(),
            LayoutParams(LayoutParams.MATCH_PARENT, dp(1f))
        )

        // Строка 2: распознавание.
        val recognitionBlock = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(0, dp(10f), 0, dp(12f))
        }

        recognitionTitle.text = "Распознавание"
        recognitionTitle.textSize = 15.5f
        recognitionTitle.setTextColor(Theme.TEXT)

        networkView.text = NetworkLabelHolder.text
        networkView.textSize = 12.5f
        networkView.setTextColor(Theme.TEXT_SECONDARY)
        networkView.setPadding(0, dp(2f), 0, 0)

        val recognitionTexts = LinearLayout(context).apply {
            orientation = VERTICAL
        }

        recognitionTexts.addView(recognitionTitle)
        recognitionTexts.addView(networkView)

        val recognitionRowBlock = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        recognitionRowBlock.addView(
            recognitionRow,
            LayoutParams(dp(26f), dp(26f))
        )

        val textsParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        textsParams.marginStart = dp(14f)

        recognitionRowBlock.addView(recognitionTexts, textsParams)
        recognitionRowBlock.addView(
            View(context),
            LayoutParams(dp(Dimens.TOGGLE_WIDTH), dp(1f))
        )

        recognitionBlock.addView(recognitionRowBlock)
        recognitionBlock.addView(
            segment,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(10f) }
        )

        addView(recognitionBlock)

        addView(
            divider(),
            LayoutParams(LayoutParams.MATCH_PARENT, dp(1f))
        )

        // Строка 3: модель офлайн.
        val modelBlock = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10f), 0, dp(6f))
        }

        modelTitle.text = "Модель офлайн"
        modelTitle.textSize = 15.5f
        modelTitle.setTextColor(Theme.TEXT)

        modelSubtitle.text = "45 МБ · не скачана"
        modelSubtitle.textSize = 12.5f
        modelSubtitle.setTextColor(Theme.TEXT_SECONDARY)
        modelSubtitle.setPadding(0, dp(2f), 0, 0)

        val modelTexts = LinearLayout(context).apply {
            orientation = VERTICAL
        }

        modelTexts.addView(modelTitle)
        modelTexts.addView(modelSubtitle)

        modelBlock.addView(
            modelRow,
            LayoutParams(dp(26f), dp(26f))
        )
        modelBlock.addView(modelTexts, textsParams)
        modelBlock.addView(modelButton)

        addView(modelBlock)
    }

    private fun divider(): View {

        val line = View(context)

        val background = GradientDrawable().apply {
            setColor(Theme.white(15))
        }

        line.background = background

        // Линия на всю ширину карточки: отступы -16dp по бокам.
        val params = LayoutParams(LayoutParams.MATCH_PARENT, dp(1f))
        params.marginStart = dp(-16f)
        params.marginEnd = dp(-16f)
        params.topMargin = dp(2f)
        params.bottomMargin = dp(2f)

        line.layoutParams = params

        return line
    }

    private fun dp(value: Float): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    private object NetworkLabelHolder {
        var text: String = "качество сети: хорошее"
    }

    fun setNetworkLabel(text: String) {
        NetworkLabelHolder.text = text
        networkView.text = text
    }
}
