package com.bratai.assistant

import android.app.Activity
import android.os.Bundle
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Button
import android.widget.ScrollView
import java.util.Locale
import java.io.File
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID

class MainActivity : Activity() {

    private var recognizer: SpeechRecognizer? = null

    private lateinit var voiceProfileManager: VoiceProfileManager
    private lateinit var voiceModelRegistry: VoiceModelRegistry
    private lateinit var qwenRuntime: Qwen3TtsRuntime
    private lateinit var voiceController: VoiceController
    private lateinit var qwenModelDownloadPanel: QwenModelDownloadPanel
    private lateinit var qwenRuntimeSmokeTestPanel: QwenRuntimeSmokeTestPanel
    private lateinit var bratResourceDiagnosticsPanel: BratResourceDiagnosticsPanel
    private val interactionJournal = VoiceDiagnosticJournal(maxEvents = 5000)
    private lateinit var interactionJournalPanel: CoreInteractionJournalPanel
    private var activeTraceId: String? = null

    private var pendingSpeech: String? = null
    private var currentVoiceProfileId = VoiceProfileCatalog.DEFAULT_PROFILE_ID

    private lateinit var musicController: MusicController

    private val conversationManager = ConversationManager()
    private val conversationContext = ConversationContext()
    private lateinit var conversationMemory: ConversationMemory
    private lateinit var longTermMemory: LongTermMemory

    private lateinit var status: TextView
    private lateinit var result: TextView

    private var lastPhrase = ""

    private val requestCode = 100

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        conversationContext.initialize(this)

        conversationMemory = ConversationMemory(this)
        longTermMemory = LongTermMemory(this)

        voiceProfileManager = VoiceProfileCatalog.createManager().apply {
            assignProfile(VOICE_MECHANISM_ID, VoiceProfileCatalog.DEFAULT_PROFILE_ID)
        }
        voiceModelRegistry = Qwen3TtsModelCatalog.createRegistry()
        qwenRuntime = Qwen3TtsRuntime()
        voiceController = VoiceController(
            profileManager = voiceProfileManager,
            modelRegistry = voiceModelRegistry,
            runtime = qwenRuntime,
            playback = AndroidAudioTrackPlayback(interactionJournal),
            journal = interactionJournal
        )
        musicController = MusicController(this)

        window.statusBarColor = Color.rgb(15, 15, 15)
        window.navigationBarColor = Color.rgb(15, 15, 15)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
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
                activeTraceId = UUID.randomUUID().toString()
                trace("UI", "MIC_BUTTON_TAPPED", "Пользователь запустил голосовой ввод")
                startListening()
            }
        }

        val voiceButton = Button(this).apply {
            text = "ГОЛОС: LEON"
            textSize = 16f
            setOnClickListener {
                currentVoiceProfileId = if (currentVoiceProfileId == "leon") "amelia" else "leon"
                voiceProfileManager.assignProfile(VOICE_MECHANISM_ID, currentVoiceProfileId)
                text = if (currentVoiceProfileId == "leon") "ГОЛОС: LEON" else "ГОЛОС: AMELIA"
                status.text = if (currentVoiceProfileId == "leon") {
                    "Выбран голос Леон"
                } else {
                    "Выбран голос Амелия"
                }
                tryDispatchPendingSpeech()
            }
        }

        layout.addView(title)
        layout.addView(status)
        layout.addView(result)
        layout.addView(micButton)
        layout.addView(voiceButton)

        interactionJournalPanel = CoreInteractionJournalPanel(this, interactionJournal)
        layout.addView(interactionJournalPanel.view)

        qwenModelDownloadPanel = QwenModelDownloadPanel(
            context = this,
            modelRoot = File(filesDir, "voice-models"),
            registry = voiceModelRegistry,
            onModelInstalled = { tryDispatchPendingSpeech() }
        )
        layout.addView(
            qwenModelDownloadPanel.view,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 24 }
        )

        qwenRuntimeSmokeTestPanel = QwenRuntimeSmokeTestPanel(
            context = this,
            modelRoot = File(filesDir, "voice-models"),
            registry = voiceModelRegistry,
            runtime = qwenRuntime,
            beforeRuntimeAction = { voiceController.stop() }
        )
        layout.addView(
            qwenRuntimeSmokeTestPanel.view,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 24 }
        )

        bratResourceDiagnosticsPanel = BratResourceDiagnosticsPanel(this)
        layout.addView(
            bratResourceDiagnosticsPanel.view,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 24 }
        )

        val scrollView = ScrollView(this).apply {
            isFillViewport = true
            addView(layout)
        }
        setContentView(scrollView)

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
                    trace("SPEECH_RECOGNIZER", "LISTENING_READY", "Распознаватель готов принимать речь")
                    status.text = "Слушаю тебя..."
                }

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {}

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    trace("SPEECH_RECOGNIZER", "INPUT_ENDED", "Пользователь закончил говорить")
                    status.text = "Обрабатываю команду..."
                }

                override fun onError(error: Int) {
                    trace("SPEECH_RECOGNIZER", "RECOGNITION_ERROR", "Ошибка распознавания", mapOf("errorCode" to error.toString()), VoiceDiagnosticLevel.ERROR)
                    status.text = "Не расслышал. Попробуй ещё раз."
                }

                override fun onResults(results: Bundle?) {

                    val matches = results?.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION
                    )

                    val phrase = matches?.firstOrNull()

                    if (!phrase.isNullOrBlank()) {

                        trace("SPEECH_RECOGNIZER", "TRANSCRIPT_READY", "Речь преобразована в текст", mapOf("text" to phrase, "textLength" to phrase.length.toString()))
                        conversationMemory.addUserMessage(phrase)

                        result.text = "Ты сказал: $phrase"
                        status.text = "Команда распознана"

                        val previousPhrase = lastPhrase
                        lastPhrase = phrase

                        trace("CORE", "CONVERSATION_ROUTING_STARTED", "Передача распознанной фразы в обработчик диалога")
                        val conversationResponse =
                            conversationManager.handleReply(phrase)
                        trace("CORE", "CONVERSATION_ROUTING_COMPLETED", "Обработчик диалога завершил проверку", mapOf("resultType" to (conversationResponse?.javaClass?.simpleName ?: "NO_MATCH")))

                        if (conversationResponse != null) {

                            when (conversationResponse) {

                                is ConversationResponse.Resolved -> {
                                    executeCommand(
                                        conversationResponse.command,
                                        previousPhrase
                                    )
                                }

                                is ConversationResponse.AskAgain -> {
                                    status.text = "Жду уточнения"
                                    speak(conversationResponse.question)
                                }

                                ConversationResponse.Cancelled -> {
                                    status.text = "Диалог отменён"
                                    speak("Хорошо, отменяю")
                                }
                            }

                        } else {

                            // Сначала проверяем, есть ли новый факт.
                            trace("MEMORY", "FACT_EXTRACTION_STARTED", "Проверка входящей фразы на новый факт")
                            val extractedFact = MemoryFactExtractor.extract(
                                phrase,
                                conversationContext
                            )
                            trace("MEMORY", "FACT_EXTRACTION_COMPLETED", "Проверка нового факта завершена", mapOf("factFound" to (extractedFact != null).toString()))

                            if (extractedFact != null) {

                                val factsToRemember =
                                    listOf(extractedFact) + extractedFact.additionalFacts

                                factsToRemember.forEach { fact ->
                                    longTermMemory.remember(
                                        key = fact.key,
                                        label = fact.label,
                                        value = fact.value
                                    )
                                }

                                status.text = "Сохранил в долгосрочную память"

                                val rememberedDetails =
                                    factsToRemember.joinToString(". ") { fact ->
                                        "${fact.label}: ${fact.value}"
                                    }

                                speak("Запомнил. $rememberedDetails")

                            } else {

                                // Проверяем запрос к истории разговоров.
                                trace("MEMORY", "MEMORY_QUERY_STARTED", "Поиск ответа в долговременной памяти и контексте")
                                val memoryResponse =
                                    MemoryQueryResolver.resolve(
                                        phrase,
                                        longTermMemory,
                                        conversationContext
                                    ) ?: getMemoryResponse(phrase)
                                trace("MEMORY", "MEMORY_QUERY_COMPLETED", "Поиск по памяти завершён", mapOf("responseFound" to (memoryResponse != null).toString(), "responseLength" to (memoryResponse?.length ?: 0).toString()))

                                if (memoryResponse != null) {

                                    status.text = "Вспоминаю наш разговор"

                                    speak(
                                        memoryResponse,
                                        remember = false
                                    )

                                } else {

                                    // Обрабатываем обычную команду.
                                    trace("DISPATCH", "COMMAND_DISPATCH_STARTED", "Передача фразы диспетчеру команд")
                                    val command =
                                        CommandDispatcher.dispatch(phrase)
                                    trace("DISPATCH", "COMMAND_DISPATCH_COMPLETED", "Диспетчер выбрал команду", mapOf("commandType" to command.javaClass.simpleName))

                                    if (command is AssistantCommand.Clarify) {
                                        conversationManager.startMusicClarification()
                                    }

                                    executeCommand(
                                        command,
                                        previousPhrase
                                    )
                                }
                            }
                        }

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

    private fun executeCommand(
        command: AssistantCommand,
        previousPhrase: String
    ) {
        trace("CORE", "COMMAND_EXECUTION_STARTED", "Ядро начало выполнение выбранной команды", mapOf("commandType" to command.javaClass.simpleName))

        when (command) {

            is AssistantCommand.OpenApp -> {
                openApp(
                    command.packages,
                    command.appName
                )
            }

            is AssistantCommand.MusicControl -> {

                when (command.action) {

                    MusicAction.PLAY,
                    MusicAction.RESUME -> {
                        musicController.play()
                        status.text = "Команда отправлена: воспроизведение"
                        speak("Отправляю команду воспроизведения")
                    }

                    MusicAction.PAUSE -> {
                        musicController.pause()
                        status.text = "Команда отправлена: пауза"
                        speak("Отправляю команду паузы")
                    }

                    MusicAction.STOP -> {
                        musicController.stop()
                        status.text = "Музыка остановлена"
                        speak("Хорошо, выключаю музыку")
                    }

                    MusicAction.NEXT -> {
                        musicController.next()
                        status.text = "Команда отправлена: следующий трек"
                        speak("Переключаю на следующий трек")
                    }

                    MusicAction.PREVIOUS -> {
                        musicController.previous()
                        status.text = "Команда отправлена: предыдущий трек"
                        speak("Переключаю на предыдущий трек")
                    }
                }
            }

            AssistantCommand.ListenToMusic -> {

                musicController.play()

                status.text = "Запускаю воспроизведение"

                speak("Давай послушаем музыку")
            }

            is AssistantCommand.Clarify -> {

                status.text = "Нужно уточнение"

                speak(command.question)
            }

            AssistantCommand.TellTime -> {

                val time = LocalTime.now().format(
                    DateTimeFormatter.ofPattern("HH:mm")
                )

                status.text = "Время: $time"
                speak("Сейчас $time")
            }

            AssistantCommand.RepeatPrevious -> {

                if (previousPhrase.isNotBlank()) {
                    speak("Ты сказал: $previousPhrase")
                } else {
                    speak("Пока нечего повторять")
                }
            }

            is AssistantCommand.Unknown -> {

                speak(
                    "Пока я не умею выполнять эту команду. " +
                    "Я услышал: ${command.original}"
                )
            }
        }
    }

    private fun openApp(
        packages: List<String>,
        appName: String
    ) {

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
                    // Проверяем следующий вариант.
                }
            }
        }

        status.text = "$appName не найден"
        speak("$appName не установлен или недоступен")
    }

    private fun speak(
        text: String,
        remember: Boolean = true
    ) {
        trace("CORE", "RESPONSE_TEXT_READY", "Ядро сформировало готовый текст для аудиоканала", mapOf("text" to text, "textLength" to text.length.toString()))
        if (remember) {
            conversationMemory.addAssistantMessage(text)
        }
        if (text.isBlank()) return

        trace("AUDIO_CHANNEL", "VOICE_DISPATCH_CHECK_STARTED", "Проверка профиля и доступности голосовой модели")
        val profile = voiceProfileManager.resolveProfile(VOICE_MECHANISM_ID)
        val lookup = voiceModelRegistry.resolveInstalled(profile.id)
        trace("AUDIO_CHANNEL", "VOICE_PROFILE_RESOLVED", "Выбран голосовой профиль", mapOf("profileId" to profile.id, "modelReady" to (lookup is VoiceModelLookup.Ready).toString()))
        if (lookup !is VoiceModelLookup.Ready) {
            pendingSpeech = text
            status.text = if (lookup == VoiceModelLookup.NotInstalled ||
                lookup == VoiceModelLookup.NotRegistered
            ) {
                "Модель Qwen не установлена — нажми «Скачать модель»"
            } else {
                "Подготавливаю голос Qwen..."
            }
            return
        }

        trace("AUDIO_CHANNEL", "VOICE_TEXT_DISPATCHED", "Готовый текст передан в VoiceController", mapOf("textLength" to text.length.toString()))
        dispatchSpeech(text)
    }

    private fun dispatchSpeech(text: String) {
        runCatching {
            trace("AUDIO_CHANNEL", "VOICE_CONTROLLER_SUBMIT", "Запрос передан контроллеру голосового канала", mapOf("textLength" to text.length.toString()))
            voiceController.speak(text, VOICE_MECHANISM_ID, traceId = activeTraceId) { update ->
                trace("VOICE_CONTROLLER", "REQUEST_STATE_${update.state.name}", "Изменилось состояние голосового запроса", mapOf("requestId" to update.requestId.toString(), "profileId" to (update.profileId ?: ""), "modelId" to (update.modelId ?: ""), "failure" to (update.failure?.name ?: ""), "detail" to (update.detail ?: "")), if (update.state == VoiceRequestState.FAILED) VoiceDiagnosticLevel.ERROR else VoiceDiagnosticLevel.INFO)
                if (update.state == VoiceRequestState.FAILED) {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            status.text = "Не удалось озвучить ответ: ${update.detail ?: update.failure}"
                        }
                    }
                }
            }
        }.onFailure { error ->
            status.text = "Ошибка голосовой системы: ${error.message}"
        }
    }

    private fun tryDispatchPendingSpeech() {
        val text = pendingSpeech ?: return
        val profile = voiceProfileManager.resolveProfile(VOICE_MECHANISM_ID)
        if (voiceModelRegistry.resolveInstalled(profile.id) is VoiceModelLookup.Ready) {
            pendingSpeech = null
            dispatchSpeech(text)
        }
    }

    private fun trace(component: String, event: String, message: String, attributes: Map<String, String> = emptyMap(), level: VoiceDiagnosticLevel = VoiceDiagnosticLevel.INFO) {
        val traceId = activeTraceId ?: "unlinked"
        interactionJournal.record(level, component, event, message, attributes + ("traceId" to traceId))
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
        if (::qwenModelDownloadPanel.isInitialized) {
            qwenModelDownloadPanel.close()
        }
        if (::qwenRuntimeSmokeTestPanel.isInitialized) {
            qwenRuntimeSmokeTestPanel.close()
        }
        if (::bratResourceDiagnosticsPanel.isInitialized) {
            bratResourceDiagnosticsPanel.close()
        }
        if (::voiceController.isInitialized) {
            voiceController.close()
        }
        recognizer?.destroy()
        super.onDestroy()
    }

    companion object {
        private const val VOICE_MECHANISM_ID = "assistant"
    }
}
