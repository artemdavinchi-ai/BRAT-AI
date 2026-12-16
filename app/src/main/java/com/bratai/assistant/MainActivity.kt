package com.bratai.assistant

import android.app.Activity
import android.app.AlertDialog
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
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Button
import android.widget.EditText
import java.util.Locale
import com.bratai.assistant.action.AppExecutor
import com.bratai.assistant.action.ClarifyExecutor
import com.bratai.assistant.action.ExecutorRegistry
import com.bratai.assistant.action.MusicExecutor
import com.bratai.assistant.action.RepeatExecutor
import com.bratai.assistant.action.TimeExecutor
import com.bratai.assistant.action.UnknownExecutor

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null

    private lateinit var musicController: MusicController
    private lateinit var executorRegistry: ExecutorRegistry
    private lateinit var understandingLog: UnderstandingLog

    private val conversationManager = ConversationManager()
    private val conversationContext = ConversationContext()
    private lateinit var conversationMemory: ConversationMemory
    private lateinit var longTermMemory: LongTermMemory

    private lateinit var status: TextView
    private lateinit var result: TextView
    private lateinit var notThisButton: Button

    private var lastPhrase = ""
    private var previousPhrase = ""
    private var currentLogId: Long? = null

    private val requestCode = 100

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        conversationContext.initialize(this)

        conversationMemory = ConversationMemory(this)
        longTermMemory = LongTermMemory(SharedPreferencesFactStorage(this))
        understandingLog = UnderstandingLog(SharedPreferencesLogStorage(this))

        tts = TextToSpeech(this, this)
        musicController = MusicController(this)

        executorRegistry = ExecutorRegistry(
            listOf(
                AppExecutor(this),
                MusicExecutor(musicController),
                TimeExecutor(),
                RepeatExecutor { previousPhrase },
                ClarifyExecutor(),
                UnknownExecutor()
            )
        )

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

        val micButton = Button(this).apply {
            text = "🎙 ГОВОРИТЬ"
            textSize = 18f
            setOnClickListener {
                startListening()
            }
        }

        val memoryButton = Button(this).apply {
            text = "🧠 Память"
            textSize = 15f
            setOnClickListener {
                startActivity(
                    Intent(this@MainActivity, MemoryScreen::class.java)
                )
            }
        }

        val journalButton = Button(this).apply {
            text = "🔍 Журнал"
            textSize = 15f
            setOnClickListener {
                startActivity(
                    Intent(this@MainActivity, UnderstandingLogScreen::class.java)
                )
            }
        }

        notThisButton = Button(this).apply {
            text = "🤔 Не то"
            textSize = 15f
            visibility = View.GONE
            setOnClickListener {
                currentLogId?.let { logId -> showCorrectionDialog(logId) }
            }
        }

        layout.addView(title)
        layout.addView(status)
        layout.addView(result)
        layout.addView(micButton)
        layout.addView(memoryButton)
        layout.addView(journalButton)
        layout.addView(notThisButton)

        setContentView(layout)

        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            setupRecognizer()
        } else {
            status.text = "Распознавание недоступно"
        }
    }

    private fun setupRecognizer() {

        recognizer?.setRecognitionListener(
            object : RecognitionListener {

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

                        conversationMemory.addUserMessage(phrase)

                        result.text = "Ты сказал: $phrase"
                        status.text = "Команда распознана"

                        previousPhrase = lastPhrase
                        lastPhrase = phrase

                        handlePhrase(phrase)

                    } else {
                        status.text = "Не удалось распознать речь"
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {}

                override fun onEvent(eventType: Int, params: Bundle?) {}
            }
        )
    }

    // Проверяем, спрашивает ли пользователь о прошлых разговорах.
    // Основной конвейер обработки фразы: диалог уточнений, факты,
    // запросы к памяти, обычные команды. Вызывается и для поправок «Не то».
    private fun handlePhrase(phrase: String) {

        notThisButton.visibility = View.GONE

        val conversationResponse = conversationManager.handleReply(phrase)

        if (conversationResponse != null) {

            when (conversationResponse) {

                is ConversationResponse.Resolved -> {
                    executeLogged(
                        phrase = phrase,
                        resolved = "Диалог (уточнение)",
                        confidence = "MEDIUM",
                        command = conversationResponse.command
                    )
                }

                is ConversationResponse.AskAgain -> {
                    val logId = understandingLog.add(phrase, "Диалог (уточнение)", "MEDIUM")
                    status.text = "Жду уточнения"
                    speak(conversationResponse.question)
                    showNotThis(logId)
                }

                ConversationResponse.Cancelled -> {
                    val logId = understandingLog.add(phrase, "Диалог (отмена)", "HIGH")
                    status.text = "Диалог отменён"
                    speak("Хорошо, отменяю")
                    showNotThis(logId)
                }
            }

            return
        }

        // Сначала проверяем, есть ли новый факт.
        val extractedFact = MemoryFactExtractor.extract(
            phrase,
            conversationContext
        )

        if (extractedFact != null) {

            val factsToRemember =
                listOf(extractedFact) + extractedFact.additionalFacts

            factsToRemember.forEach { fact ->
                longTermMemory.remember(
                    key = fact.key,
                    label = fact.label,
                    value = fact.value,
                    source = phrase
                )
            }

            val logId = understandingLog.add(phrase, "Запоминание факта", "HIGH")

            status.text = "Сохранил в долгосрочную память"

            val rememberedDetails =
                factsToRemember.joinToString(". ") { fact ->
                    "${fact.label}: ${fact.value}"
                }

            speak("Запомнил. $rememberedDetails")

            showNotThis(logId)

            return
        }

        // Проверяем запрос к истории разговоров.
        val memoryResponse =
            MemoryQueryResolver.resolve(
                phrase,
                longTermMemory,
                conversationContext
            ) ?: getMemoryResponse(phrase)

        if (memoryResponse != null) {

            val logId = understandingLog.add(phrase, "Запрос к памяти", "HIGH")

            status.text = "Вспоминаю наш разговор"

            speak(
                memoryResponse,
                remember = false
            )

            showNotThis(logId)

            return
        }

        // Обычная команда: разбор с деталями для журнала понимания.
        val dispatched = CommandDispatcher.dispatchDetailed(phrase)

        if (dispatched.command is AssistantCommand.Clarify) {
            conversationManager.startMusicClarification()
        }

        executeLogged(
            phrase,
            dispatched.resolved,
            dispatched.confidence.name,
            dispatched.command
        )
    }

    // Выполнение через реестр с записью в журнал понимания.
    private fun executeLogged(
        phrase: String,
        resolved: String,
        confidence: String,
        command: AssistantCommand
    ) {

        val logId = understandingLog.add(phrase, resolved, confidence)

        val actionResult = executorRegistry.execute(
            CommandDispatcher.toAction(command)
        )

        understandingLog.update(
            logId,
            if (actionResult.handled) actionResult.executorId else null
        )

        status.text = actionResult.status

        when {
            actionResult.spoken.isNotBlank() -> speak(actionResult.spoken)

            !actionResult.handled ->
                speak("Пока я не умею выполнять эту команду.")
        }

        currentLogId = logId
        notThisButton.visibility = View.VISIBLE
    }

    // Кнопка «Не то» привязывается к последней записи журнала.
    private fun showNotThis(logId: Long) {
        currentLogId = logId
        notThisButton.visibility = View.VISIBLE
    }

    // Диалог поправки: сохраняем в журнал и обрабатываем как обычную фразу.
    private fun showCorrectionDialog(logId: Long) {

        val input = EditText(this).apply {
            hint = "как ты хотел сказать?"
        }

        AlertDialog.Builder(this)
            .setTitle("Не то")
            .setView(input)
            .setPositiveButton("Сказать заново") { _, _ ->

                val correction = input.text.toString().trim()

                if (correction.isNotEmpty()) {

                    understandingLog.setCorrection(logId, correction)

                    // Отменяем текущий ответ, чтобы не задвоить озвучку.
                    tts?.stop()

                    conversationMemory.addUserMessage(correction)
                    result.text = "Ты сказал: $correction"

                    previousPhrase = lastPhrase
                    lastPhrase = correction

                    handlePhrase(correction)
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun getMemoryResponse(phrase: String): String? {

        val text = phrase
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removePrefix("брат ")
            .trim()

        val memoryQuestions = listOf(
            "что мы обсуждали",
            "что обсуждали",
            "о чем мы говорили",
            "о чем мы общались",
            "о чем был разговор",
            "о чем был последний разговор",
            "что было в разговоре",
            "напомни наш разговор",
            "напомни последний разговор",
            "последний разговор"
        )

        val isMemoryQuestion = memoryQuestions.any {
            text.contains(it)
        }

        if (!isMemoryQuestion) {
            return null
        }

        val history = conversationMemory.getRecentHistory()

        // Убираем текущий вопрос из истории.
        val previousHistory =
            if (
                history.lastOrNull()?.role == ConversationRole.USER &&
                history.lastOrNull()?.text == phrase
            ) {
                history.dropLast(1)
            } else {
                history
            }

        if (previousHistory.isEmpty()) {
            return "Мы ещё ничего не обсуждали. Наша история пока пуста."
        }

        val recentEntries = previousHistory.takeLast(6)

        val rememberedMessages = recentEntries.mapNotNull { entry ->

            when (entry.role) {

                ConversationRole.USER ->
                    "Ты сказал: ${entry.text}"

                ConversationRole.ASSISTANT ->
                    "Я ответил: ${entry.text}"
            }
        }

        if (rememberedMessages.isEmpty()) {
            return "Пока мне нечего вспомнить."
        }

        return "Вот о чём мы говорили. " +
            rememberedMessages.joinToString(". ")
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

        try {
            recognizer?.startListening(intent)
        } catch (e: Exception) {
            status.text = "Ошибка запуска микрофона"
        }
    }

    private fun speak(
        text: String,
        remember: Boolean = true
    ) {

        if (remember) {
            conversationMemory.addAssistantMessage(text)
        }

        tts?.speak(
            text,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "BRAT_REPLY"
        )
    }

    override fun onInit(statusCode: Int) {

        if (statusCode == TextToSpeech.SUCCESS) {

            val languageResult =
                tts?.setLanguage(Locale("ru", "RU"))

            if (
                languageResult == TextToSpeech.LANG_MISSING_DATA ||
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

        if (
            requestCode == this.requestCode &&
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
