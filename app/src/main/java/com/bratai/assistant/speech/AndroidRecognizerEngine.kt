package com.bratai.assistant.speech

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

// Облачный движок: текущее поведение Activity, перенесённое сюда.
// Один сеанс = один startListening; Activity решает, перезапускать ли цикл.
class AndroidRecognizerEngine(
    private val activity: Activity
) : SpeechEngine {

    private var recognizer: SpeechRecognizer? = null

    override fun startListening(
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (String) -> Unit
    ) {

        val engine = obtainRecognizer()

        if (engine == null) {
            onError("распознавание недоступно")
            return
        }

        val intent = Intent(
            RecognizerIntent.ACTION_RECOGNIZE_SPEECH
        ).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }

        engine.setRecognitionListener(
            object : RecognitionListener {

                override fun onReadyForSpeech(params: Bundle?) {}

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {}

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {
                    onError("ошибка распознавания: $error")
                }

                override fun onResults(results: Bundle?) {

                    val phrase = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()

                    if (phrase.isNullOrBlank()) {
                        onError("речь не распознана")
                    } else {
                        onFinal(phrase)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                    if (!partial.isNullOrBlank()) {
                        onPartial(partial)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            }
        )

        try {
            engine.startListening(intent)
        } catch (e: Exception) {
            onError("ошибка запуска микрофона")
        }
    }

    override fun stop() {
        try {
            recognizer?.stopListening()
        } catch (e: Exception) {
            // Уже остановлен.
        }
    }

    override fun isAvailable(): Boolean {
        return SpeechRecognizer.isRecognitionAvailable(activity)
    }

    fun destroy() {
        recognizer?.destroy()
        recognizer = null
    }

    private fun obtainRecognizer(): SpeechRecognizer? {

        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(activity)
        }

        return recognizer
    }
}
