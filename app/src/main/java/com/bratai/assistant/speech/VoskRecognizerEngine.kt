package com.bratai.assistant.speech

import android.content.Context
import com.bratai.assistant.JsonCodec
import org.vosk.Model
import org.vosk.android.RecognitionListener as VoskListener
import org.vosk.android.SpeechService

// Локальный движок распознавания: Vosk с русской моделью из ModelManager.
// Работает без сети; качество ниже облачного — офлайн-режим честно
// говорит «не разобрал», если модель не скачана.
class VoskRecognizerEngine(
    private val context: Context
) : SpeechEngine {

    private var model: Model? = null

    private var speechService: SpeechService? = null

    // Подключаем скачанную модель (вызывается после загрузки/старта).
    fun loadModel(): Boolean {

        if (model != null) {
            return true
        }

        return try {
            model = Model(ModelManagerHelper.modelPath(context))
            true
        } catch (e: Exception) {
            model = null
            false
        }
    }

    fun releaseModel() {

        speechService?.stop()
        speechService = null

        model?.close()
        model = null
    }

    override fun startListening(
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (String) -> Unit
    ) {

        val currentModel = model

        if (currentModel == null) {
            onError("локальная модель не скачана")
            return
        }

        val listener = object : VoskListener {

            override fun onPartialResult(hypothesis: String?) {
                val text = extractText(hypothesis, "partial")
                if (!text.isNullOrBlank()) {
                    onPartial(text)
                }
            }

            override fun onResult(hypothesis: String?) {
                val text = extractText(hypothesis, "text")
                if (text.isNullOrBlank()) {
                    onError("не разобрал, повтори")
                } else {
                    onFinal(text)
                }
            }

            override fun onError(exception: Exception?) {
                onError("ошибка локального распознавания")
            }

            override fun onTimeout() {
                onError("не разобрал, повтори")
            }

            override fun onFinalResult(hypothesis: String?) {
                val text = extractText(hypothesis, "text")
                if (!text.isNullOrBlank()) {
                    onFinal(text)
                }
            }
        }

        try {
            val recognizer = org.vosk.Recognizer(currentModel, 16000.0f)

            speechService = SpeechService(recognizer, 16000.0f)
            speechService?.startListening(listener)
        } catch (e: Exception) {
            speechService = null
            onError("микрофон недоступен локальному движку")
        }
    }

    override fun stop() {

        try {
            speechService?.stop()
        } catch (e: Exception) {
            // Уже остановлен.
        }

        speechService = null
    }

    override fun isAvailable(): Boolean {
        return model != null
    }

    private fun extractText(json: String?, field: String): String? {

        if (json.isNullOrBlank()) return null

        return try {
            val parsed = JsonCodec.parseObject(json)
            (parsed[field] as? String)?.trim()?.ifEmpty { null }
        } catch (e: Exception) {
            null
        }
    }
}

// Мост к ModelManager без утечки Android-контекста в интерфейс.
private object ModelManagerHelper {
    fun modelPath(context: Context): String {
        val manager = ModelManager(context)
        return manager.modelDir().absolutePath
    }
}
