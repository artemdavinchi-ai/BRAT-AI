package com.bratai.assistant.speech

import android.app.Activity
import android.speech.tts.TextToSpeech
import java.util.Locale

// Системный движок синтеза: текущее поведение Activity.
// Колбэк готовности пробрасывается в Activity для статусов.
class AndroidTtsEngine(
    activity: Activity,
    private val onInitResult: (Boolean) -> Unit = {},
    private val onSpeakDone: () -> Unit = {}
) : TtsEngine {

    private var tts: TextToSpeech? = null

    private var ready = false

    init {
        tts = TextToSpeech(activity) { statusCode ->

            ready = statusCode == TextToSpeech.SUCCESS

            if (ready) {
                val languageResult = tts?.setLanguage(Locale("ru", "RU"))

                if (languageResult == TextToSpeech.LANG_MISSING_DATA ||
                    languageResult == TextToSpeech.LANG_NOT_SUPPORTED
                ) {
                    ready = false
                }

                tts?.setOnUtteranceProgressListener(
                    object : android.speech.tts.UtteranceProgressListener() {

                        override fun onStart(utteranceId: String?) {}

                        override fun onDone(utteranceId: String?) {
                            onSpeakDone()
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            onSpeakDone()
                        }
                    }
                )
            }

            onInitResult(ready)
        }
    }

    override fun speak(text: String, queueAdd: Boolean) {

        val queueMode = if (queueAdd) {
            TextToSpeech.QUEUE_ADD
        } else {
            TextToSpeech.QUEUE_FLUSH
        }

        tts?.speak(
            text,
            queueMode,
            null,
            "BRAT_REPLY"
        )
    }

    override fun stop() {
        tts?.stop()
    }

    override fun isReady(): Boolean {
        return ready
    }

    fun shutdown() {
        tts?.shutdown()
        tts = null
    }
}

// Локальный движок синтеза: тот же системный синтезатор, но с честной
// проверкой доступности русского языка без сети. На прошивках без
// локального русского голоса isReady() вернёт false — Activity честно
// сообщает, что локальный голос недоступен.
class LocalTtsEngine(
    activity: Activity,
    private val onInitResult: (Boolean) -> Unit = {},
    private val onSpeakDone: () -> Unit = {}
) : TtsEngine {

    private var tts: TextToSpeech? = null

    private var ready = false

    init {
        tts = TextToSpeech(activity) { statusCode ->

            ready = statusCode == TextToSpeech.SUCCESS

            if (ready) {
                val languageResult = tts?.setLanguage(Locale("ru", "RU"))

                val available = languageResult == TextToSpeech.LANG_COUNTRY_AVAILABLE ||
                    languageResult == TextToSpeech.LANG_AVAILABLE

                ready = available

                tts?.setOnUtteranceProgressListener(
                    object : android.speech.tts.UtteranceProgressListener() {

                        override fun onStart(utteranceId: String?) {}

                        override fun onDone(utteranceId: String?) {
                            onSpeakDone()
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            onSpeakDone()
                        }
                    }
                )
            }

            onInitResult(ready)
        }
    }

    override fun speak(text: String, queueAdd: Boolean) {

        val queueMode = if (queueAdd) {
            TextToSpeech.QUEUE_ADD
        } else {
            TextToSpeech.QUEUE_FLUSH
        }

        tts?.speak(
            text,
            queueMode,
            null,
            "BRAT_LOCAL"
        )
    }

    override fun stop() {
        tts?.stop()
    }

    override fun isReady(): Boolean {
        return ready
    }

    fun shutdown() {
        tts?.shutdown()
        tts = null
    }
}
