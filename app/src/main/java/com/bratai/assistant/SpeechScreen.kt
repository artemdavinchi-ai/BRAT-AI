package com.bratai.assistant

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.bratai.assistant.speech.ModelManager
import com.bratai.assistant.speech.RecognitionMode
import com.bratai.assistant.speech.VoiceMode
import com.bratai.assistant.speech.VoskRecognizerEngine
import com.bratai.assistant.ui.components.AccentButton
import com.bratai.assistant.ui.components.RowIcon
import com.bratai.assistant.ui.components.SegmentedControl
import com.bratai.assistant.ui.theme.Theme

// Экран «Голос и распознавание»: режимы распознавания и голоса,
// модель офлайн (скачать/удалить) и проверка офлайна.
class SpeechScreen : Activity() {

    private lateinit var modelManager: ModelManager

    private var voskEngine: VoskRecognizerEngine? = null

    private lateinit var statusView: TextView
    private lateinit var modelButton: AccentButton
    private lateinit var modelSubtitle: TextView
    private lateinit var recognitionSegment: SegmentedControl
    private lateinit var voiceSegment: SegmentedControl

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        modelManager = ModelManager(this)

        window.statusBarColor = Color.rgb(10, 11, 13)
        window.navigationBarColor = Color.rgb(10, 11, 13)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(16f), dp(20f), dp(20f))
            setBackgroundColor(Theme.BG)
        }

        val title = TextView(this).apply {
            text = "Голос и распознавание"
            textSize = 24f
            setTextColor(Theme.TEXT)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(0, dp(6f), 0, dp(14f))
        }

        root.addView(title)

        root.addView(sectionLabel("Распознавание"))

        recognitionSegment = SegmentedControl(this, listOf("Авто", "Облако", "Офлайн")).apply {
            select(currentRecognitionMode().ordinal, notify = false)
            onSelected = { index ->

                val mode = RecognitionMode.entries[index]

                getSharedPreferences("brat_settings", MODE_PRIVATE)
                    .edit()
                    .putInt("recognition_mode", RecognitionMode.toNumber(mode))
                    .apply()

                statusView.text = "Распознавание: " + listOf("авто", "облако", "офлайн")[index]
            }
        }

        root.addView(recognitionSegment)

        root.addView(sectionLabel("Голос", topMargin = 18))

        voiceSegment = SegmentedControl(this, listOf("Системный", "Локальный")).apply {
            select(currentVoiceMode().ordinal, notify = false)
            onSelected = { index ->

                val mode = VoiceMode.entries[index]

                getSharedPreferences("brat_settings", MODE_PRIVATE)
                    .edit()
                    .putInt("voice_mode", VoiceMode.toNumber(mode))
                    .apply()

                statusView.text = "Голос: " + if (index == 0) "системный" else "локальный"
            }
        }

        root.addView(voiceSegment)

        root.addView(sectionLabel("Модель офлайн", topMargin = 18))

        val modelCard = card()
        val modelRow = row()

        modelRow.addView(RowIcon(this, R.drawable.ic_download), rowIconParams())

        modelSubtitle = TextView(this).apply {
            textSize = 13f
            setTextColor(Theme.TEXT_SECONDARY)
        }

        modelSubtitle.setPadding(0, dp(2f), 0, 0)

        val modelTexts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        modelTexts.addView(
            TextView(this).apply {
                text = "Русская модель Vosk"
                textSize = 15f
                setTextColor(Theme.TEXT)
            }
        )
        modelTexts.addView(modelSubtitle)

        modelRow.addView(
            modelTexts,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(14f) }
        )

        modelButton = AccentButton(this, "Скачать").apply {
            onTap = { onModelButton() }
        }

        modelRow.addView(modelButton)
        modelCard.addView(modelRow)
        root.addView(modelCard)

        root.addView(sectionLabel("Проверка", topMargin = 18))

        val checkCard = card()
        val checkRow = row()

        checkRow.addView(RowIcon(this, R.drawable.ic_speaker), rowIconParams())

        checkRow.addView(
            TextView(this).apply {
                text = "Проверить офлайн"
                textSize = 15f
                setTextColor(Theme.TEXT)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(14f) }
        )

        checkRow.addView(
            AccentButton(this, "Проверить").apply {
                onTap = { onCheckOffline() }
            }
        )

        checkCard.addView(checkRow)
        root.addView(checkCard)

        statusView = TextView(this).apply {
            textSize = 13f
            setTextColor(Theme.TEXT_SECONDARY)
            setPadding(0, dp(14f), 0, 0)
        }

        root.addView(statusView)

        val scroll = ScrollView(this).apply {
            addView(root)
            isFillViewport = true
        }

        setContentView(scroll)

        refreshModelRow()
    }

    override fun onResume() {
        super.onResume()
        refreshModelRow()
        recognitionSegment.select(currentRecognitionMode().ordinal, notify = false)
        voiceSegment.select(currentVoiceMode().ordinal, notify = false)
    }

    private fun currentRecognitionMode(): RecognitionMode {
        return RecognitionMode.fromNumber(
            getSharedPreferences("brat_settings", MODE_PRIVATE)
                .getInt("recognition_mode", RecognitionMode.DEFAULT)
        )
    }

    private fun currentVoiceMode(): VoiceMode {
        return VoiceMode.fromNumber(
            getSharedPreferences("brat_settings", MODE_PRIVATE)
                .getInt("voice_mode", VoiceMode.DEFAULT)
        )
    }

    private fun refreshModelRow() {

        if (modelManager.isModelReady()) {

            modelSubtitle.text = "Скачана: " + modelManager.sizeText()
            modelButton.setLabel("Удалить")
        } else {
            modelSubtitle.text = "~" + ModelManager.MODEL_SIZE_BYTES / 1024 / 1024 + " МБ · не скачана"
            modelButton.setLabel("Скачать")
        }
    }

    private fun onModelButton() {

        if (modelManager.isModelReady()) {

            AlertDialog.Builder(this)
                .setTitle("Удалить модель?")
                .setMessage("Офлайн-распознавание перестанет работать, пока не скачаешь заново.")
                .setPositiveButton("Удалить") { _, _ ->

                    modelManager.deleteModel()
                    statusView.text = "Модель удалена"
                    refreshModelRow()
                }
                .setNegativeButton("Отмена", null)
                .show()

            return
        }

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            statusView.text = "Сначала дай доступ к микрофону"
            return
        }

        statusView.text = "Скачиваю..."

        modelManager.download(
            onProgress = { percent ->
                runOnUiThread {
                    statusView.text = "Скачиваю: $percent%"
                }
            },
            onDone = { ok, message ->
                runOnUiThread {
                    statusView.text = message
                    refreshModelRow()
                }
            }
        )
    }

    // Одна фраза через локальный движок, без сети.
    private fun onCheckOffline() {

        if (!modelManager.isModelReady()) {
            statusView.text = "Сначала скачай модель"
            return
        }

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            statusView.text = "Нужен доступ к микрофону"
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                101
            )
            return
        }

        val engine = voskEngine ?: VoskRecognizerEngine(this).also {
            it.loadModel()
            voskEngine = it
        }

        if (!engine.isAvailable()) {
            statusView.text = "Модель не открылась"
            return
        }

        statusView.text = "Скажи что-нибудь (интернет не нужен)"

        engine.startListening(
            onPartial = { partial ->
                runOnUiThread {
                    statusView.text = "Слышу: $partial"
                }
            },
            onFinal = { phrase ->
                runOnUiThread {
                    statusView.text = "Офлайн распознал: $phrase"
                }
            },
            onError = { message ->
                runOnUiThread {
                    statusView.text = "Проверка офлайн: $message"
                }
            }
        )
    }

    override fun onDestroy() {
        voskEngine?.releaseModel()
        voskEngine = null
        super.onDestroy()
    }

    // Общие элементы разметки.

    private fun sectionLabel(text: String, topMargin: Int = 8): TextView {

        return TextView(this).apply {
            this.text = text
            textSize = 13f
            setTextColor(Theme.TEXT_MUTED)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(0, dp(topMargin.toFloat()), 0, dp(8f))
        }
    }

    private fun card(): LinearLayout {

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL

            val background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18f).toFloat()
                setColor(Theme.white(14))
                setStroke(dp(1f), Theme.white(26))
            }

            background?.let { this.background = it }

            setPadding(dp(16f), dp(8f), dp(16f), dp(8f))
        }
    }

    private fun row(): LinearLayout {

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8f), 0, dp(8f))
        }
    }

    private fun rowIconParams(): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(dp(26f), dp(26f))
    }

    private fun dp(value: Float): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}
