package com.bratai.assistant

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Button
import android.widget.EditText
import java.util.Locale
import com.bratai.assistant.action.Action
import com.bratai.assistant.action.AppExecutor
import com.bratai.assistant.action.ClarifyExecutor
import com.bratai.assistant.action.ExecutorRegistry
import com.bratai.assistant.action.MusicExecutor
import com.bratai.assistant.action.RepeatExecutor
import com.bratai.assistant.action.ReadNotificationsExecutor
import com.bratai.assistant.action.SetAlarmExecutor
import com.bratai.assistant.action.SetTimerExecutor
import com.bratai.assistant.action.SummarizeUnreadExecutor
import com.bratai.assistant.action.TimeExecutor
import com.bratai.assistant.action.UnknownExecutor
import com.bratai.assistant.notifications.NotificationStore
import com.bratai.assistant.speech.AndroidRecognizerEngine
import com.bratai.assistant.speech.AndroidTtsEngine
import com.bratai.assistant.speech.EngineSelector
import com.bratai.assistant.speech.LocalTtsEngine
import com.bratai.assistant.speech.ModelManager
import com.bratai.assistant.speech.RecognitionMode
import com.bratai.assistant.speech.VoiceMode
import com.bratai.assistant.speech.VoskRecognizerEngine
import com.bratai.assistant.scenario.ScenarioParser
import com.bratai.assistant.scenario.ScenarioRunner
import com.bratai.assistant.scenario.ScenarioStep
import com.bratai.assistant.wake.WakeMode
import com.bratai.assistant.wake.WakeWordDetector
import com.bratai.assistant.wake.WakeWordService

class MainActivity : Activity() {

    private lateinit var androidEngine: AndroidRecognizerEngine
    private lateinit var voskEngine: VoskRecognizerEngine
    private lateinit var androidTts: AndroidTtsEngine
    private lateinit var localTts: LocalTtsEngine
    private lateinit var modelManager: ModelManager

    private var recognitionMode = RecognitionMode.AUTO
    private var voiceMode = VoiceMode.SYSTEM

    private lateinit var musicController: MusicController
    private lateinit var executorRegistry: ExecutorRegistry
    private lateinit var understandingLog: UnderstandingLog
    private lateinit var scenarioRunner: ScenarioRunner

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
    private var pendingScenario: List<ScenarioStep>? = null
    private var pendingScenarioLogId: Long? = null

    private val requestCode = 100

    private var wakeMode = WakeMode.OFF
    private var continuousListening = false
    private var consecutiveErrors = 0

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private lateinit var wakeButton: Button

    private companion object {
        const val KEY_NOTIFICATION_EXPLAINED = "notification_explained"
        const val KEY_FAVORITE_CONTACTS = "favorite_contacts"
        const val NOTIFICATIONS_PREFS = "brat_notifications"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        conversationContext.initialize(this)

        conversationMemory = ConversationMemory(this)
        longTermMemory = LongTermMemory(SharedPreferencesFactStorage(this))
        understandingLog = UnderstandingLog(SharedPreferencesLogStorage(this))

        modelManager = ModelManager(this)
        androidEngine = AndroidRecognizerEngine(this)
        voskEngine = VoskRecognizerEngine(this)
        androidTts = AndroidTtsEngine(this) { ready ->
            if (!ready) {
                status.text = "Русский голос недоступен"
            }
        }
        localTts = LocalTtsEngine(this) { ready ->
            if (!ready && voiceMode == VoiceMode.LOCAL) {
                status.text = "Локальный голос недоступен, включу системный"
            }
        }
        musicController = MusicController(this)

        recognitionMode = RecognitionMode.fromNumber(
            getSharedPreferences("brat_settings", MODE_PRIVATE)
                .getInt("recognition_mode", RecognitionMode.DEFAULT)
        )
        voiceMode = VoiceMode.fromNumber(
            getSharedPreferences("brat_settings", MODE_PRIVATE)
                .getInt("voice_mode", VoiceMode.DEFAULT)
        )

        executorRegistry = ExecutorRegistry(
            listOf(
                AppExecutor(this),
                MusicExecutor(musicController),
                TimeExecutor(),
                RepeatExecutor { previousPhrase },
                SetAlarmExecutor(this),
                SetTimerExecutor(this),
                ReadNotificationsExecutor(
                    NotificationStore(
                        SharedPreferencesLogStorage(this, NOTIFICATIONS_PREFS)
                    )
                ) { hasNotificationAccess() },
                SummarizeUnreadExecutor(
                    NotificationStore(
                        SharedPreferencesLogStorage(this, NOTIFICATIONS_PREFS)
                    ),
                    { hasNotificationAccess() },
                    { loadFavoriteContacts() }
                ),
                ClarifyExecutor(),
                UnknownExecutor()
            )
        )

        scenarioRunner = ScenarioRunner(executorRegistry)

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

        wakeMode = WakeMode.fromNumber(
            getSharedPreferences("brat_settings", MODE_PRIVATE)
                .getInt("wake_mode", WakeMode.DEFAULT)
        )

        wakeButton = Button(this).apply {
            text = "👂 Прослушивание: " + wakeLabel(wakeMode)
            textSize = 15f
            setOnClickListener { showWakeModeDialog() }
        }

        val notificationsButton = Button(this).apply {
            text = "🔔 Уведомления"
            textSize = 15f
            setOnClickListener { showNotificationExplanation(force = true) }
        }

        val speechButton = Button(this).apply {
            text = "⚙ Голос и распознавание"
            textSize = 15f
            setOnClickListener { showSpeechSettingsDialog() }
        }

        val modelButton = Button(this).apply {
            text = "⬇ Модель офлайн"
            textSize = 15f
            setOnClickListener { showModelDialog() }
        }

        val offlineCheckButton = Button(this).apply {
            text = "🎧 Проверить офлайн"
            textSize = 15f
            setOnClickListener { checkOffline() }
        }

        layout.addView(title)
        layout.addView(status)
        layout.addView(result)
        layout.addView(micButton)
        layout.addView(wakeButton)
        layout.addView(memoryButton)
        layout.addView(journalButton)
        layout.addView(notificationsButton)
        layout.addView(speechButton)
        layout.addView(modelButton)
        layout.addView(offlineCheckButton)
        layout.addView(notThisButton)

        setContentView(layout)

        // Уведомления: объяснение при первом запуске после обновления.
        maybeShowNotificationExplanation()

        // Wake-word: команда, пришедшая из службы, или старт прослушивания.
        intent?.let { extras ->

            val wakeCommand = extras.getStringExtra("wake_command")

            when {
                !wakeCommand.isNullOrBlank() -> {
                    previousPhrase = lastPhrase
                    lastPhrase = wakeCommand
                    handlePhrase(wakeCommand)
                }

                extras.getBooleanExtra("wake_start_listening", false) -> {
                    startListening()
                }
            }
        }

        // Если офлайн-модель уже скачана и режим локальный — подключаем.
        if (modelManager.isModelReady()) {
            voskEngine.loadModel()
        }
    }

    // Приём фразы от любого движка: облачный или локальный.
    private fun onPhraseRecognized(phrase: String) {

        consecutiveErrors = 0

        // В режиме «только на экране» ждем активатор.
        if (wakeMode == WakeMode.SCREEN) {

            when (WakeWordDetector.detect(phrase)) {

                WakeWordDetector.Detection.NONE -> {
                    status.text = "Жду слова «Брат»"
                    scheduleNextListening()
                    return
                }

                WakeWordDetector.Detection.WAKE_ONLY -> {
                    vibrate()
                    status.text = "Слушаю тебя..."
                    scheduleNextListening()
                    return
                }

                WakeWordDetector.Detection.COMMAND -> {
                    vibrate()
                    handleWakeCommand(phrase)
                    return
                }
            }
        }

        conversationMemory.addUserMessage(phrase)

        result.text = "Ты сказал: $phrase"
        status.text = "Команда распознана"

        previousPhrase = lastPhrase
        lastPhrase = phrase

        handlePhrase(phrase)

        if (continuousListening) {
            scheduleNextListening()
        }
    }

    private fun onErrorReceived(message: String) {

        if (continuousListening) {

            consecutiveErrors++

            if (consecutiveErrors >= WakeWordService.MAX_CONSECUTIVE_ERRORS) {
                continuousListening = false
                status.text = "Прослушивание остановлено после ошибок"
                return
            }

            status.text = "Не расслышал. Слушаю дальше..."
            scheduleNextListening()
            return
        }

        status.text = "Не расслышал. Попробуй ещё раз."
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

                is ConversationResponse.ConfirmationAnswer -> {
                    handleConfirmationAnswer(conversationResponse.confirmed)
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

        // Сценарий из нескольких действий: пускаем через раннер.
        val steps = ScenarioParser.parse(phrase)

        if (steps.size > 1) {

            val logId = understandingLog.add(
                phrase,
                "Сценарий (${steps.size} шага)",
                "HIGH"
            )

            currentLogId = logId

            val outcome = scenarioRunner.run(
                steps,
                askConfirmation = { step, remaining ->
                    askScenarioConfirmation(step, remaining, logId)
                },
                report = { text -> speak(text, queueAdd = true) }
            )

            val executedIds = outcome.results
                .mapNotNull { it.executorId }
                .joinToString(",")

            understandingLog.update(
                logId,
                if (outcome.paused) "ожидает подтверждения" else executedIds
            )

            if (!outcome.paused) {
                showNotThis(logId)
            }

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

    // Проверка доступа к уведомлениям: сервис должен быть включён системно.
    private fun hasNotificationAccess(): Boolean {

        val enabled = android.provider.Settings.Secure.getString(
            contentResolver,
            "enabled_notification_listeners"
        ) ?: return false

        return enabled.contains(packageName)
    }

    // Объяснение «зачем нужен доступ к уведомлениям» при первом запуске.
    private fun maybeShowNotificationExplanation() {

        if (hasNotificationAccess()) {
            return
        }

        val preferences = getSharedPreferences("brat_settings", MODE_PRIVATE)

        if (preferences.getBoolean(KEY_NOTIFICATION_EXPLAINED, false)) {
            return
        }

        preferences.edit()
            .putBoolean(KEY_NOTIFICATION_EXPLAINED, true)
            .apply()

        showNotificationExplanation(force = false)
    }

    private fun showNotificationExplanation(force: Boolean) {

        if (!force && hasNotificationAccess()) {
            return
        }

        AlertDialog.Builder(this)
            .setTitle("Доступ к уведомлениям")
            .setMessage(
                "BRAT нужен доступ к уведомлениям, чтобы отвечать на вопрос " +
                "«что мне пришло» и «что важного». Всё читается на телефоне, " +
                "ничего не отправляется наружу. Без доступа приложение работает как раньше."
            )
            .setPositiveButton("Дать доступ") { _, _ ->
                startActivity(
                    Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                )
            }
            .setNegativeButton("Позже", null)
            .show()
    }

    // Контакты «избранного» для важности уведомлений: имена через запятую.
    private fun loadFavoriteContacts(): List<String> {

        val raw = getSharedPreferences("brat_settings", MODE_PRIVATE)
            .getString(KEY_FAVORITE_CONTACTS, "") ?: ""

        return raw.split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
    }

    // Вопрос подтверждения перед действием без отмены.
    private fun askScenarioConfirmation(
        step: ScenarioStep,
        remaining: List<ScenarioStep>,
        logId: Long
    ) {

        pendingScenario = remaining
        pendingScenarioLogId = logId

        val question = when (val action = step.action) {

            is Action.SetAlarm ->
                "Поставить будильник на %02d:%02d?".format(
                    action.hour,
                    action.minute
                )

            is Action.SetTimer ->
                "Запустить таймер?"

            else -> "Подтверждаешь?"
        }

        conversationManager.startConfirmation(question)

        status.text = "Жду подтверждения"

        speak(question)
    }

    // Ответ «да/нет» на подтверждение: продолжаем цепочку или отменяем.
    private fun handleConfirmationAnswer(confirmed: Boolean) {

        val remaining = pendingScenario
        val logId = pendingScenarioLogId

        pendingScenario = null
        pendingScenarioLogId = null

        if (!confirmed || remaining == null || remaining.isEmpty()) {

            status.text = "Отменил"
            speak("Хорошо, не ставлю")

            logId?.let { id -> showNotThis(id) }

            return
        }

        val outcome = scenarioRunner.run(
            remaining,
            confirmedFirst = true,
            askConfirmation = { step, stillRemaining ->
                askScenarioConfirmation(
                    step,
                    stillRemaining,
                    logId ?: -1L
                )
            },
            report = { text -> speak(text, queueAdd = true) }
        )

        logId?.let { id ->

            val executedIds = outcome.results
                .mapNotNull { it.executorId }
                .joinToString(",")

            understandingLog.update(
                id,
                if (outcome.paused) "ожидает подтверждения" else executedIds
            )

            if (!outcome.paused) {
                showNotThis(id)
            }
        }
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
                    androidTts.stop()
                    localTts.stop()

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

        val selection = EngineSelector.select(
            recognitionMode,
            networkAvailable(),
            offlineReady()
        )

        when (selection) {

            is EngineSelector.Selection.Error -> {
                status.text = selection.message.replaceFirstChar { it.uppercase() }
                return
            }

            EngineSelector.Selection.Offline -> {
                voskEngine.startListening(
                    onPartial = { },
                    onFinal = { phrase -> runOnUiThread { onPhraseRecognized(phrase) } },
                    onError = { message -> runOnUiThread { onErrorReceived(message) } }
                )
            }

            EngineSelector.Selection.Cloud -> {
                androidEngine.startListening(
                    onPartial = { },
                    onFinal = { phrase -> runOnUiThread { onPhraseRecognized(phrase) } },
                    onError = { message -> runOnUiThread { onErrorReceived(message) } }
                )
            }
        }

        status.text = "Слушаю тебя..."
    }

    private fun networkAvailable(): Boolean {

        return try {
            val manager = getSystemService(android.net.ConnectivityManager::class.java)

            val network = manager.activeNetwork ?: return false

            val capabilities = manager.getNetworkCapabilities(network) ?: return false

            capabilities.hasCapability(
                android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET
            )
        } catch (e: Exception) {
            false
        }
    }

    private fun offlineReady(): Boolean {

        return if (modelManager.isModelReady()) {
            voskEngine.loadModel()
        } else {
            false
        }
    }

    // Цикл «только на экране»: перезапуск распознавания с паузой.
    private fun scheduleNextListening() {
        mainHandler.postDelayed({ startListening() }, 400)
    }

    private fun vibrate() {

        @Suppress("DEPRECATION")
        val vibrator = getSystemService(VIBRATOR_SERVICE) as android.os.Vibrator

        vibrator.vibrate(
            android.os.VibrationEffect.createOneShot(
                120,
                android.os.VibrationEffect.DEFAULT_AMPLITUDE
            )
        )
    }

    // Команда с активатором: убираем «брат» и ведём как обычную фразу.
    private fun handleWakeCommand(phrase: String) {

        val command = WakeWordDetector.stripActivator(phrase)

        result.text = "Ты сказал: $phrase"
        status.text = "Команда распознана"

        previousPhrase = lastPhrase
        lastPhrase = command

        conversationMemory.addUserMessage(command)

        handlePhrase(command)

        if (continuousListening) {
            scheduleNextListening()
        }
    }

    // Настройка прослушивания: три состояния.
    private fun showWakeModeDialog() {

        val labels = arrayOf(
            wakeLabel(WakeMode.OFF),
            wakeLabel(WakeMode.SCREEN),
            wakeLabel(WakeMode.ALWAYS)
        )

        AlertDialog.Builder(this)
            .setTitle("Прослушивание")
            .setSingleChoiceItems(
                labels,
                wakeMode.ordinal
            ) { dialog, which ->

                applyWakeMode(WakeMode.entries[which])

                dialog.dismiss()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun wakeLabel(mode: WakeMode): String {

        return when (mode) {
            WakeMode.OFF -> "Выключено"
            WakeMode.SCREEN -> "Только на экране"
            WakeMode.ALWAYS -> "Постоянно"
        }
    }

    private fun applyWakeMode(mode: WakeMode) {

        wakeMode = mode

        getSharedPreferences("brat_settings", MODE_PRIVATE)
            .edit()
            .putInt("wake_mode", WakeMode.toNumber(mode))
            .apply()

        wakeButton.text = "👂 Прослушивание: " + wakeLabel(mode)

        when (mode) {

            WakeMode.OFF -> {
                continuousListening = false
                stopService(Intent(this, WakeWordService::class.java))
                status.text = "Готов к работе"
            }

            WakeMode.SCREEN -> {
                continuousListening = false
                stopService(Intent(this, WakeWordService::class.java))

                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED
                ) {
                    continuousListening = true
                    consecutiveErrors = 0
                    startListening()
                    status.text = "Слушаю, пока приложение на экране"
                } else {
                    status.text = "Нужен доступ к микрофону"
                }
            }

            WakeMode.ALWAYS -> {
                continuousListening = false

                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED
                ) {
                    startForegroundService(
                        Intent(this, WakeWordService::class.java).apply {
                            action = WakeWordService.ACTION_START
                        }
                    )
                    status.text = "БРАТ слушает в фоне"
                } else {
                    status.text = "Нужен доступ к микрофону"
                }
            }
        }
    }

    private fun speak(
        text: String,
        remember: Boolean = true,
        queueAdd: Boolean = false
    ) {

        if (remember) {
            conversationMemory.addAssistantMessage(text)
        }

        val engine = if (voiceMode == VoiceMode.LOCAL) localTts else androidTts

        if (engine.isReady()) {
            engine.speak(text, queueAdd)
        } else if (androidTts.isReady()) {
            androidTts.speak(text, queueAdd)
        } else {
            status.text = "Голос недоступен"
        }
    }

    // Настройка: «Распознавание: авто/облако/офлайн» и «Голос».
    private fun showSpeechSettingsDialog() {

        val recognitionLabels = arrayOf("Авто", "Облако", "Офлайн")
        val voiceLabels = arrayOf("Системный", "Локальный")

        AlertDialog.Builder(this)
            .setTitle("Распознавание")
            .setSingleChoiceItems(
                recognitionLabels,
                recognitionMode.ordinal
            ) { dialog, which ->

                recognitionMode = RecognitionMode.entries[which]

                getSharedPreferences("brat_settings", MODE_PRIVATE)
                    .edit()
                    .putInt("recognition_mode", RecognitionMode.toNumber(recognitionMode))
                    .apply()

                dialog.dismiss()

                AlertDialog.Builder(this)
                    .setTitle("Голос")
                    .setSingleChoiceItems(
                        voiceLabels,
                        voiceMode.ordinal
                    ) { second, voiceWhich ->

                        voiceMode = VoiceMode.entries[voiceWhich]

                        getSharedPreferences("brat_settings", MODE_PRIVATE)
                            .edit()
                            .putInt("voice_mode", VoiceMode.toNumber(voiceMode))
                            .apply()

                        second.dismiss()

                        status.text = "Распознавание: " +
                            recognitionLabels[recognitionMode.ordinal].lowercase() +
                            ", голос: " +
                            voiceLabels[voiceMode.ordinal].lowercase()
                    }
                    .setNegativeButton("Готово", null)
                    .show()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // Модель офлайна: скачать с прогрессом или удалить.
    private fun showModelDialog() {

        if (modelManager.isModelReady()) {

            AlertDialog.Builder(this)
                .setTitle("Офлайн-модель")
                .setMessage(
                    "Модель скачана: " + modelManager.sizeText() + ". " +
                    "Удалить, чтобы освободить место?"
                )
                .setPositiveButton("Удалить") { _, _ ->

                    modelManager.deleteModel()
                    voskEngine.releaseModel()
                    status.text = "Модель удалена"
                }
                .setNegativeButton("Оставить", null)
                .show()

            return
        }

        status.text = "Скачиваю модель (~" +
            ModelManager.MODEL_SIZE_BYTES / 1024 / 1024 + " МБ)..."

        modelManager.download(
            onProgress = { percent ->
                runOnUiThread {
                    status.text = "Скачиваю модель: $percent%"
                }
            },
            onDone = { ok, message ->
                runOnUiThread {
                    if (ok) {
                        voskEngine.loadModel()
                    }
                    status.text = message
                }
            }
        )
    }

    // Проверка офлайн: одна фраза через локальный движок.
    private fun checkOffline() {

        if (!offlineReady()) {
            status.text = "Локальная модель не скачана"
            return
        }

        status.text = "Проверка офлайн: скажи что-нибудь"

        voskEngine.startListening(
            onPartial = { partial ->
                runOnUiThread {
                    result.text = "Слышу: $partial"
                }
            },
            onFinal = { phrase ->
                runOnUiThread {
                    result.text = "Офлайн распознал: $phrase"
                    status.text = "Проверка офлайн пройдена"
                }
            },
            onError = { message ->
                runOnUiThread {
                    status.text = "Проверка офлайн: $message"
                }
            }
        )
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
        androidEngine.destroy()
        voskEngine.releaseModel()
        androidTts.shutdown()
        localTts.shutdown()
        super.onDestroy()
    }
}
