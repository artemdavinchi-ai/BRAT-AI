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
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class MainActivity : Activity() {

    private var recognizer: SpeechRecognizer? = null

    private lateinit var voiceProfileManager: VoiceProfileManager
    private lateinit var voiceModelRegistry: VoiceModelRegistry
    private lateinit var voiceModelResourceManager: VoiceModelResourceManager
    private lateinit var voiceController: VoiceController
    private lateinit var qwenModelDownloadPanel: QwenModelDownloadPanel
    private lateinit var qwenRuntimeSmokeTestPanel: QwenRuntimeSmokeTestPanel
    private lateinit var bratResourceDiagnosticsPanel: BratResourceDiagnosticsPanel

    private val voiceSetupExecutor = Executors.newSingleThreadExecutor()
    private val voiceSetupCancelled = AtomicBoolean(false)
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
        voiceModelRegistry = PiperVoiceCatalog.createRegistry()
        voiceModelResourceManager = VoiceModelResourceManager(
            registry = voiceModelRegistry,
            storage = FileVoiceModelResourceStorage(File(filesDir, "voice-models")),
            transport = HttpUrlConnectionVoiceModelDownloadTransport(),
            extractor = ApacheCommonsTarBz2Extractor(maxEntries = 4096)
        )
        voiceController = VoiceController(
            profileManager = voiceProfileManager,
            modelRegistry = voiceModelRegistry,
            runtime = SherpaPiperOnnxRuntime(AndroidPiperPhonemizer(applicationContext)),
            playback = AndroidAudioTrackPlayback()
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

        qwenModelDownloadPanel = QwenModelDownloadPanel(
            context = this,
            modelRoot = File(filesDir, "voice-models")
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
            modelRoot = File(filesDir, "voice-models")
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

        startVoiceModelInstallation()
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

                        val previousPhrase = lastPhrase
                        lastPhrase = phrase

                        val conversationResponse =
                            conversationManager.handleReply(phrase)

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
                                val memoryResponse =
                                    MemoryQueryResolver.resolve(
                                        phrase,
                                        longTermMemory,
                                        conversationContext
                                    ) ?: getMemoryResponse(phrase)

                                if (memoryResponse != null) {

                                    status.text = "Вспоминаю наш разговор"

                                    speak(
                                        memoryResponse,
                                        remember = false
                                    )

                                } else {

                                    // Обрабатываем обычную команду.
                                    val command =
                                        CommandDispatcher.dispatch(phrase)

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
        if (remember) {
            conversationMemory.addAssistantMessage(text)
        }
        if (text.isBlank()) return

        val profile = voiceProfileManager.resolveProfile(VOICE_MECHANISM_ID)
        val lookup = voiceModelRegistry.resolveInstalled(profile.id)
        if (lookup !is VoiceModelLookup.Ready) {
            pendingSpeech = text
            status.text = if (profile.id == "leon") {
                "Голос Леон загружается..."
            } else {
                "Голос Амелия загружается..."
            }
            return
        }

        dispatchSpeech(text)
    }

    private fun dispatchSpeech(text: String) {
        runCatching {
            voiceController.speak(text, VOICE_MECHANISM_ID) { update ->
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

    private fun startVoiceModelInstallation() {
        voiceSetupExecutor.execute {
            PiperVoiceCatalog.restoreInstalledModels(
                rootDirectory = File(filesDir, "voice-models"),
                registry = voiceModelRegistry
            )

            runOnUiThread {
                if (!isFinishing && !isDestroyed) tryDispatchPendingSpeech()
            }

            PiperVoiceCatalog.packages.forEach { modelPackage ->
                if (voiceSetupCancelled.get()) return@execute

                val profileId = modelPackage.descriptor.profileId
                val profileName = if (profileId == "leon") "Леон" else "Амелия"
                if (voiceModelRegistry.resolveInstalled(profileId) is VoiceModelLookup.Ready) {
                    return@forEach
                }

                try {
                    voiceModelResourceManager.install(
                        modelPackage = modelPackage,
                        isCancelled = { voiceSetupCancelled.get() },
                        listener = VoiceModelInstallListener { progress ->
                            val message = when (progress.state) {
                                VoiceModelInstallState.DOWNLOADING -> {
                                    val percent = progress.totalBytes
                                        ?.takeIf { it > 0L }
                                        ?.let { (progress.downloadedBytes * 100L / it).toInt() }
                                    "Загрузка голоса $profileName" +
                                        (percent?.let { " — $it%" } ?: "...")
                                }
                                VoiceModelInstallState.VERIFYING -> "Проверяю пакет голоса $profileName..."
                                VoiceModelInstallState.INSTALLING -> "Устанавливаю голос $profileName..."
                                VoiceModelInstallState.READY -> "Голос $profileName готов"
                                VoiceModelInstallState.FAILED -> "Ошибка установки голоса $profileName"
                                VoiceModelInstallState.CANCELLED -> "Загрузка голоса $profileName отменена"
                                VoiceModelInstallState.NOT_INSTALLED -> "Голос $profileName не установлен"
                            }
                            runOnUiThread {
                                if (!isFinishing && !isDestroyed) status.text = message
                            }
                        }
                    )

                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            status.text = "Голос $profileName готов"
                            tryDispatchPendingSpeech()
                        }
                    }
                } catch (error: Throwable) {
                    if (!voiceSetupCancelled.get()) {
                        runOnUiThread {
                            if (!isFinishing && !isDestroyed) {
                                status.text = "Не удалось подготовить голос $profileName: ${error.message}"
                                tryDispatchPendingSpeech()
                            }
                        }
                    }
                }
            }

            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    if (
                        voiceModelRegistry.resolveInstalled("leon") is VoiceModelLookup.Ready &&
                        voiceModelRegistry.resolveInstalled("amelia") is VoiceModelLookup.Ready
                    ) {
                        status.text = "Голоса Леон и Амелия готовы"
                    }
                    tryDispatchPendingSpeech()
                }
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
        voiceSetupCancelled.set(true)
        voiceSetupExecutor.shutdownNow()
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
