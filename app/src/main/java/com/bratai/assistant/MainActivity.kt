
package com.bratai.assistant

import android.app.Activity
import android.os.Bundle
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Button
import java.util.Locale
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null

    private lateinit var status: TextView
    private lateinit var result: TextView
    private lateinit var micButton: Button

    private var lastPhrase = ""

    private val requestCode = 100

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        tts = TextToSpeech(this, this)

        window.statusBarColor = Color.rgb(15, 15, 15)
        window.navigationBarColor = Color.rgb(15, 15, 15)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 28, 28, 28)
            setBackgroundColor(Color.rgb(15, 15, 15))
        }

        val title = TextView(this).apply {
            text = "БРАТ AI"
            textSize = 36f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }

        status = TextView(this).apply {
            text = "Готов к работе"
            textSize = 18f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(0, 30, 0, 20)
        }

        result = TextView(this).apply {
            text = "Слушаю твои команды"
            textSize = 17f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 20, 0, 30)
        }

        micButton = Button(this).apply {
            text = "🎙 ГОВОРИТЬ"
            textSize = 18f
            setOnClickListener {
                startListening()
            }
        }

        layout.addView(title)
        layout.addView(status)
        layout.addView(result)
        layout.addView(micButton)

        setContentView(layout)

        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            setupRecognizer()
        } else {
            status.text = "Распознавание недоступно"
        }
    }

    private fun setupRecognizer() {
        recognizer?.setRecognitionListener(object : RecognitionListener {

            override fun onReadyForSpeech(params: Bundle?) {
                status.text = "Слушаю тебя..."
            }

            override fun onBeginningOfSpeech() {}

            override fun onRmsChanged(rmsdB: Float) {}

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                status.text = "Обрабатываю команду..."
            }

            override fun onError(error: Int) {
                status.text = "Не расслышал. Попробуй ещё раз."
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(
                    SpeechRecognizer.RESULTS_RECOGNITION
                )

                val phrase = matches?.firstOrNull()

                if (!phrase.isNullOrBlank()) {
                    result.text = "Ты сказал: $phrase"
                    status.text = "Команда распознана"

                    val previousPhrase = lastPhrase
                    lastPhrase = phrase

                    handleCommand(phrase, previousPhrase)
                } else {
                    status.text = "Не удалось распознать речь"
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {}

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
    }

    private fun startListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                requestCode
            )
            return
        }

        if (recognizer == null) {
            status.text = "Распознавание недоступно"
            return
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }

        try {
            recognizer?.startListening(intent)
        } catch (e: Exception) {
            status.text = "Ошибка запуска микрофона"
        }
    }

    private fun handleCommand(phrase: String, previousPhrase: String) {

        val command = phrase
            .lowercase(Locale("ru", "RU"))
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removePrefix("брат ")
            .removePrefix("брат")
            .trim()

        when {

            command.contains("телег") -> {
                openApp(
                    listOf(
                        "org.telegram.messenger",
                        "org.thunderdog.challegram"
                    ),
                    "Telegram"
                )
            }

            command.contains("spotify") ||
            command.contains("спотиф") ||
            command.contains("споти фай") -> {
                openApp(
                    listOf("com.spotify.music"),
                    "Spotify"
                )
            }

            command.contains("который час") ||
            command.contains("сколько времени") -> {

                val time = LocalTime.now().format(
                    DateTimeFormatter.ofPattern("HH:mm")
                )

                speak("Сейчас $time")
                status.text = "Время: $time"
            }

            command == "повтори" ||
            command == "повтори последнюю фразу" -> {

                if (previousPhrase.isNotBlank()) {
                    speak("Ты сказал: $previousPhrase")
                } else {
                    speak("Пока нечего повторять")
                }
            }

            else -> {
                speak(
                    "Пока я не умею выполнять эту команду. " +
                    "Я услышал: $phrase"
                )
            }
        }
    }

    private fun openApp(packages: List<String>, appName: String) {

        for (packageName in packages) {
            val launchIntent =
                packageManager.getLaunchIntentForPackage(packageName)

            if (launchIntent != null) {
                try {
                    startActivity(launchIntent)
                    status.text = "Открываю $appName"
                    speak("Открываю $appName")
                    return
                } catch (e: Exception) {
                    // Проверяем следующий вариант
                }
            }
        }

        status.text = "$appName не найден"
        speak("$appName не установлен или недоступен")
    }

    private fun speak(text: String) {
        tts?.speak(
            text,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "BRAT_REPLY"
        )
    }

    override fun onInit(statusCode: Int) {
        if (statusCode == TextToSpeech.SUCCESS) {
            val languageResult = tts?.setLanguage(Locale("ru", "RU"))

            if (languageResult == TextToSpeech.LANG_MISSING_DATA ||
                languageResult == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                status.text = "Русский голос недоступен"
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        )

        if (requestCode == this.requestCode &&
            grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) {
            startListening()
        } else {
            status.text = "Нужен доступ к микрофону"
        }
    }

    override fun onDestroy() {
        recognizer?.destroy()
        tts?.shutdown()
        super.onDestroy()
    }
}
