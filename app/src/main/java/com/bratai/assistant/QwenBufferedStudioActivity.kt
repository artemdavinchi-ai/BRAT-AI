package com.bratai.assistant

import android.app.Activity
import android.content.ContentValues
import android.graphics.Color
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Standalone local Qwen TTS studio.
 * Synthesis stays buffered; generated MP3s remain private until the user exports one.
 */
class QwenBufferedStudioActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val timerHandler = Handler(Looper.getMainLooper())
    private val items = mutableListOf<StudioItem>()
    private val characterIds = listOf(
        "${Qwen3TtsModelCatalog.MODEL_ID}-sirena",
        Qwen3TtsModelCatalog.MODEL_ID,
        "${Qwen3TtsModelCatalog.MODEL_ID}-amelia"
    )
    private val characterNames = listOf("Сирена", "Леон", "Амелия")
    private val preferences by lazy { getSharedPreferences("qwen_studio", MODE_PRIVATE) }
    private val itemDirectory by lazy { File(filesDir, "qwen-studio/items").apply { mkdirs() } }

    private lateinit var registry: VoiceModelRegistry
    private lateinit var runtime: Qwen3TtsRuntime
    private lateinit var modelPanel: QwenModelDownloadPanel
    private lateinit var textInput: EditText
    private lateinit var characterSpinner: Spinner
    private lateinit var statusText: TextView
    private lateinit var elapsedText: TextView
    private lateinit var etaText: TextView
    private lateinit var pcmText: TextView
    private lateinit var synthesizeButton: Button
    private lateinit var cancelButton: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var settingsPanel: LinearLayout
    private lateinit var historyPanel: LinearLayout
    private lateinit var instructionInput: EditText
    private lateinit var seedInput: EditText
    private lateinit var temperatureInput: EditText
    private lateinit var topKInput: EditText
    private lateinit var topPInput: EditText
    private lateinit var repetitionInput: EditText
    private lateinit var subTemperatureInput: EditText
    private lateinit var subTopKInput: EditText
    private lateinit var subTopPInput: EditText
    private lateinit var maxTokensInput: EditText

    private var selectedModelId: String = characterIds[0]
    private var mediaPlayer: MediaPlayer? = null
    @Volatile private var activeCancellation: AtomicBoolean? = null
    @Volatile private var destroyed = false
    @Volatile private var synthesisStartedAt = 0L
    @Volatile private var synthesisCodePoints = 0
    @Volatile private var activeVoiceId = ""
    private var activeText = ""

    private val clockTick = object : Runnable {
        override fun run() {
            if (activeCancellation != null && synthesisStartedAt > 0L && !destroyed) {
                val elapsed = (System.currentTimeMillis() - synthesisStartedAt).coerceAtLeast(0L) / 1000.0
                elapsedText.text = "Прошло: ${formatTime(elapsed)}"
                val rate = preferences.getFloat("seconds_per_char_$activeVoiceId", 0f)
                etaText.text = if (rate > 0f && synthesisCodePoints > 0) {
                    val total = rate * synthesisCodePoints
                    "Осталось примерно: ${formatTime((total - elapsed).coerceAtLeast(0.0))}"
                } else {
                    "Осталось: калибровка по первому прогону"
                }
                timerHandler.postDelayed(this, 1000L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(12, 14, 18)
        window.navigationBarColor = Color.rgb(12, 14, 18)
        registry = Qwen3TtsModelCatalog.createRegistry()
        runtime = Qwen3TtsRuntime()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(28))
            setBackgroundColor(Color.rgb(12, 14, 18))
        }
        root.addView(label("QWEN TTS STUDIO", 23f, Color.WHITE))
        root.addView(label("Локальная студия · буферный синтез · без автосохранения", 13f, Color.LTGRAY))

        root.addView(section("ПЕРСОНАЖ"))
        characterSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@QwenBufferedStudioActivity,
                android.R.layout.simple_spinner_dropdown_item, characterNames)
            setSelection(0)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    saveCurrentSettings()
                    selectedModelId = characterIds[position]
                    loadSettings()
                    updateSynthesizeAvailability()
                }
            }
        }
        root.addView(characterSpinner)

        root.addView(section("ПОДАЧА ГОЛОСА"))
        settingsPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundColor(Color.rgb(24, 28, 36))
        }
        settingsPanel.addView(label("ПРОФЕССИОНАЛЬНАЯ РЕКЛАМНАЯ ОЗВУЧКА", 14f, Color.WHITE))
        settingsPanel.addView(label(
            "Уверенная студийная подача, чистая дикция, естественная выразительность и акценты на преимуществах продукта. Без монотонного чтения и наигранного восторга.",
            12f, Color.LTGRAY
        ))
        instructionInput = settingField("Как должен звучать персонаж", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE)
        instructionInput.minLines = 4
        instructionInput.maxLines = 7
        settingsPanel.addView(label("МАНЕРА ИСПОЛНЕНИЯ", 11f, Color.rgb(125, 170, 220)))
        settingsPanel.addView(instructionInput)
        settingsPanel.addView(actionButton("↻ Вернуть профиль «Рекламный диктор»") {
            instructionInput.setText(AD_VOICE_INSTRUCTION)
            saveCurrentSettings()
        })
        val advancedToggle = Button(this).apply { text = "Дополнительные параметры движка  ▾"; textSize = 12f }
        val advancedPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(8), 0, 0)
        }
        advancedPanel.addView(label("Эти параметры меняют способ генерации, а не сам текст. Для обычной рекламной озвучки можно оставить значения по умолчанию.", 11f, Color.LTGRAY))
        seedInput = settingField("Seed: -1 — новый случайный вариант", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED)
        temperatureInput = settingField("Разнообразие речи (Temperature)", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        topKInput = settingField("Число вариантов-кандидатов (Top-K)", InputType.TYPE_CLASS_NUMBER)
        topPInput = settingField("Порог вероятности (Top-P)", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        repetitionInput = settingField("Защита от повторов (Repetition penalty)", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        subTemperatureInput = settingField("Разнообразие звучания аудио", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        subTopKInput = settingField("Аудио: число вариантов (Top-K)", InputType.TYPE_CLASS_NUMBER)
        subTopPInput = settingField("Аудио: порог вероятности (Top-P)", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        maxTokensInput = settingField("Максимальная длина генерации (токены)", InputType.TYPE_CLASS_NUMBER)
        listOf(seedInput, temperatureInput, topKInput, topPInput, repetitionInput,
            subTemperatureInput, subTopKInput, subTopPInput, maxTokensInput).forEach { field ->
            advancedPanel.addView(field)
            advancedPanel.addView(label(when (field) {
                seedInput -> "−1 — случайный seed; фиксированное число помогает повторить вариант."
                temperatureInput -> "Ниже — стабильнее, выше — больше вариативности. По умолчанию 0.9."
                topKInput -> "Сколько вероятных продолжений рассматривает модель. По умолчанию 50."
                topPInput -> "Ограничивает выбор наиболее вероятными вариантами. По умолчанию 1.0."
                repetitionInput -> "Снижает вероятность повторов. По умолчанию 1.05."
                subTemperatureInput -> "Вариативность аудиотокенов. По умолчанию 0.9."
                subTopKInput -> "Кандидаты при генерации аудио. По умолчанию 50."
                subTopPInput -> "Порог вероятности аудиотокенов. По умолчанию 1.0."
                else -> "Лимит токенов, не символов текста. По умолчанию 2048."
            }, 10f, Color.GRAY))
        }
        advancedToggle.setOnClickListener {
            val expanded = advancedPanel.visibility != View.VISIBLE
            advancedPanel.visibility = if (expanded) View.VISIBLE else View.GONE
            advancedToggle.text = if (expanded) "Дополнительные параметры движка  ▴" else "Дополнительные параметры движка  ▾"
        }
        settingsPanel.addView(advancedToggle)
        settingsPanel.addView(advancedPanel)
        root.addView(settingsPanel)
        loadSettings()

        root.addView(section("ТЕКСТ ДЛЯ СИНТЕЗА"))
        textInput = EditText(this).apply {
            hint = "Вставь текст. Можно делать несколько вариантов подряд."
            textSize = 16f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            isSingleLine = false
            setHorizontallyScrolling(false)
            minLines = 10
            maxLines = Int.MAX_VALUE
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setBackgroundColor(Color.rgb(27, 31, 39))
        }
        root.addView(textInput)

        statusText = label("Проверяю локальную модель…", 14f, Color.LTGRAY)
        elapsedText = label("Прошло: —", 13f, Color.LTGRAY)
        etaText = label("Осталось: —", 13f, Color.LTGRAY)
        pcmText = label("PCM: после синтеза появятся характеристики буфера", 12f, Color.rgb(160, 174, 192))
        progressBar = ProgressBar(this).apply { isIndeterminate = true; visibility = View.GONE }
        synthesizeButton = Button(this).apply {
            text = "СИНТЕЗИРОВАТЬ"
            isEnabled = false
            setOnClickListener { startBufferedSynthesis() }
        }
        cancelButton = Button(this).apply {
            text = "ОТМЕНИТЬ"
            visibility = View.GONE
            setOnClickListener {
                activeCancellation?.set(true)
                runtime.cancelCurrent()
                statusText.text = "Отменяю синтез…"
                isEnabled = false
            }
        }
        root.addView(statusText)
        root.addView(elapsedText)
        root.addView(etaText)
        root.addView(pcmText)
        root.addView(progressBar)
        root.addView(synthesizeButton)
        root.addView(cancelButton)

        root.addView(section("ГОТОВЫЕ ПРОГОНЫ"))
        root.addView(label("Файлы хранятся внутри приложения. В Downloads попадут только после нажатия «Сохранить MP3».", 12f, Color.LTGRAY))
        historyPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        root.addView(historyPanel)
        loadHistory()

        modelPanel = QwenModelDownloadPanel(
            context = this,
            modelRoot = File(filesDir, "voice-models"),
            registry = registry,
            onModelInstalled = { onModelReady() }
        )
        root.addView(modelPanel.view, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(18) })

        setContentView(ScrollView(this).apply { isFillViewport = true; addView(root) })
    }

    private fun settingField(hintText: String, type: Int): EditText =
        EditText(this).apply {
            hint = hintText
            textSize = 13f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            inputType = type
            setSingleLine((type and InputType.TYPE_TEXT_FLAG_MULTI_LINE) == 0)
            setPadding(dp(10), dp(5), dp(10), dp(5))
        }

    private val AD_VOICE_INSTRUCTION = "Профессиональная рекламная озвучка для коммерческого ролика. Говори как опытный студийный диктор: уверенно, естественно и выразительно, с чистой артикуляцией, чётким произношением окончаний и стабильным темпом. Передавай смысл фраз, делай естественные смысловые паузы, мягко выделяй название продукта, его ключевые свойства и преимущества. Интонация живая и убедительная, с контролируемой динамикой и приятной энергией. Не читай монотонно, но и не переигрывай: без искусственного восторга, театральности, чрезмерной напористости и роботизированных ударений. Сохраняй единый стиль профессиональной студийной записи на протяжении всего текста."

    private fun loadSettings() {
        val p = preferences
        instructionInput.setText(p.getString("instruction_$selectedModelId", AD_VOICE_INSTRUCTION))
        seedInput.setText(p.getString("seed_$selectedModelId", "-1"))
        temperatureInput.setText(p.getString("temperature_$selectedModelId", "0.9"))
        topKInput.setText(p.getString("topk_$selectedModelId", "50"))
        topPInput.setText(p.getString("topp_$selectedModelId", "1.0"))
        repetitionInput.setText(p.getString("repetition_$selectedModelId", "1.05"))
        subTemperatureInput.setText(p.getString("subtemp_$selectedModelId", "0.9"))
        subTopKInput.setText(p.getString("subtopk_$selectedModelId", "50"))
        subTopPInput.setText(p.getString("subtopp_$selectedModelId", "1.0"))
        maxTokensInput.setText(p.getString("maxtokens_$selectedModelId", "2048"))
    }

    private fun saveCurrentSettings() {
        if (!::instructionInput.isInitialized) return
        preferences.edit()
            .putString("instruction_$selectedModelId", instructionInput.text.toString())
            .putString("seed_$selectedModelId", seedInput.text.toString())
            .putString("temperature_$selectedModelId", temperatureInput.text.toString())
            .putString("topk_$selectedModelId", topKInput.text.toString())
            .putString("topp_$selectedModelId", topPInput.text.toString())
            .putString("repetition_$selectedModelId", repetitionInput.text.toString())
            .putString("subtemp_$selectedModelId", subTemperatureInput.text.toString())
            .putString("subtopk_$selectedModelId", subTopKInput.text.toString())
            .putString("subtopp_$selectedModelId", subTopPInput.text.toString())
            .putString("maxtokens_$selectedModelId", maxTokensInput.text.toString())
            .apply()
    }

    private fun samplingFromSettings(): QwenSamplingParameters {
        fun floatValue(field: EditText, fallback: Float): Float =
            field.text.toString().trim().replace(',', '.').toFloatOrNull() ?: fallback
        fun intValue(field: EditText, fallback: Int): Int =
            field.text.toString().trim().toIntOrNull() ?: fallback
        val seed = seedInput.text.toString().trim().toLongOrNull() ?: -1L
        return QwenSamplingParameters(
            seed = seed,
            temperature = floatValue(temperatureInput, 0.9f),
            topK = intValue(topKInput, 50),
            topP = floatValue(topPInput, 1f),
            repetitionPenalty = floatValue(repetitionInput, 1.05f),
            subtalkerTemperature = floatValue(subTemperatureInput, 0.9f),
            subtalkerTopK = intValue(subTopKInput, 50),
            subtalkerTopP = floatValue(subTopPInput, 1f),
            maxNewTokens = intValue(maxTokensInput, 2048)
        )
    }

    private fun onModelReady() {
        if (destroyed) return
        updateSynthesizeAvailability()
        statusText.text = "Модель установлена. Выбранный персонаж готов к синтезу."
    }

    private fun updateSynthesizeAvailability() {
        if (!::synthesizeButton.isInitialized || activeCancellation != null) return
        synthesizeButton.isEnabled =
            registry.get(selectedModelId)?.installState == VoiceModelInstallState.READY
    }

    private fun startBufferedSynthesis() {
        val text = textInput.text?.toString().orEmpty()
        if (text.isBlank()) {
            statusText.text = "Сначала добавь текст."
            return
        }
        val modelTemplate = registry.get(selectedModelId)
        if (modelTemplate == null || modelTemplate.installState != VoiceModelInstallState.READY) {
            statusText.text = "Сначала установи модель Qwen3-TTS."
            return
        }
        val sampling = try { samplingFromSettings() } catch (error: Throwable) {
            statusText.text = "Проверь параметры синтеза: ${error.message}"
            return
        }
        val voiceIdForRun = selectedModelId
        val voiceNameForRun = characterNames[characterIds.indexOf(voiceIdForRun).coerceAtLeast(0)]
        val codePointsForRun = text.codePointCount(0, text.length)
        saveCurrentSettings()
        val configuration = modelTemplate.runtimeConfiguration as Qwen3TtsRuntimeConfiguration
        val model = modelTemplate.copy(runtimeConfiguration = configuration.copy(
            instruction = instructionInput.text.toString().trim().ifBlank { null }
        ))
        val cancellation = AtomicBoolean(false)
        activeCancellation = cancellation
        activeText = text
        activeVoiceId = selectedModelId
        synthesisCodePoints = text.codePointCount(0, text.length)
        synthesisStartedAt = System.currentTimeMillis()
        synthesizeButton.isEnabled = false
        cancelButton.visibility = View.VISIBLE
        cancelButton.isEnabled = true
        progressBar.visibility = View.VISIBLE
        statusText.text = "Синтезирую целиком в буфер PCM…"
        elapsedText.text = "Прошло: 0 сек"
        etaText.text = "Осталось: рассчитываю"
        pcmText.text = "PCM: движок готовит буфер…"
        timerHandler.removeCallbacks(clockTick)
        timerHandler.post(clockTick)

        worker.execute {
            try {
                runtime.prepare(model)
                val signal = object : VoiceCancellationSignal {
                    override fun isCancelled(): Boolean = cancellation.get()
                }
                val audio = runtime.synthesizeBuffered(text, signal, sampling)
                check(!cancellation.get()) { "Synthesis cancelled" }
                val samples = audio.samples
                val pcmBytes = samples.size.toLong() * 4L
                var sumSquares = 0.0
                var peak = 0f
                for (sample in samples) {
                    val absolute = kotlin.math.abs(sample)
                    if (absolute > peak) peak = absolute
                    sumSquares += sample.toDouble() * sample.toDouble()
                }
                val rms = if (samples.isEmpty()) 0.0 else sqrt(sumSquares / samples.size)
                val duration = samples.size.toDouble() / audio.sampleRate.toDouble()
                val encoded = File(itemDirectory, "${UUID.randomUUID()}.mp3")
                QwenMp3Encoder.encode(samples, encoded, 64)
                check(!cancellation.get()) { "Synthesis cancelled" }
                val elapsedSeconds = (System.currentTimeMillis() - synthesisStartedAt).coerceAtLeast(1L) / 1000.0
                val oldRate = preferences.getFloat("seconds_per_char_$voiceIdForRun", 0f)
                val measuredRate = (elapsedSeconds / codePointsForRun.coerceAtLeast(1)).toFloat()
                val nextRate = if (oldRate > 0f) oldRate * 0.65f + measuredRate * 0.35f else measuredRate
                preferences.edit().putFloat("seconds_per_char_$voiceIdForRun", nextRate).apply()

                val item = StudioItem(
                    id = encoded.nameWithoutExtension,
                    voiceId = voiceIdForRun,
                    voiceName = voiceNameForRun,
                    text = text,
                    fileName = encoded.name,
                    createdAt = System.currentTimeMillis(),
                    durationSeconds = duration,
                    sampleRate = audio.sampleRate,
                    sampleCount = samples.size.toLong(),
                    pcmBytes = pcmBytes,
                    mp3Bytes = encoded.length(),
                    rms = rms,
                    peak = peak,
                    settings = samplingSummary(sampling, model)
                )
                mainHandler.post {
                    if (!destroyed) {
                        items.add(0, item)
                        persistHistory()
                        renderHistory()
                        statusText.text = "Готово. Прогон добавлен в список — файл пока не экспортирован."
                        elapsedText.text = "Время синтеза: ${formatTime(elapsedSeconds)}"
                        etaText.text = "Осталось: 0 сек"
                        pcmText.text = pcmSummary(item)
                    }
                }
            } catch (error: Throwable) {
                val wasCancelled = cancellation.get()
                mainHandler.post {
                    if (!destroyed) statusText.text = if (wasCancelled) "Синтез отменён." else
                        "Ошибка синтеза: ${error.message ?: error.javaClass.simpleName}"
                }
            } finally {
                activeCancellation = null
                synthesisStartedAt = 0L
                timerHandler.removeCallbacks(clockTick)
                mainHandler.post {
                    if (!destroyed) {
                        characterSpinner.isEnabled = true
                        updateSynthesizeAvailability()
                        cancelButton.visibility = View.GONE
                        cancelButton.isEnabled = true
                        progressBar.visibility = View.GONE
                    }
                }
            }
        }
    }

    private fun samplingSummary(s: QwenSamplingParameters, model: VoiceModelDescriptor): String {
        val config = model.runtimeConfiguration as Qwen3TtsRuntimeConfiguration
        return "instruction=${config.instruction.orEmpty()} · seed=${s.seed} · temp=${s.temperature} · topK=${s.topK} · topP=${s.topP} · repetition=${s.repetitionPenalty} · audioTemp=${s.subtalkerTemperature} · audioTopK=${s.subtalkerTopK} · audioTopP=${s.subtalkerTopP} · maxTokens=${s.maxNewTokens}"
    }

    private fun pcmSummary(item: StudioItem): String =
        String.format(Locale.US,
            "PCM · %d Hz · %,d samples · %.2f сек · %.1f МБ буфер · RMS %.4f · peak %.4f",
            item.sampleRate, item.sampleCount, item.durationSeconds,
            item.pcmBytes / (1024.0 * 1024.0), item.rms, item.peak)

    private fun loadHistory() {
        items.clear()
        val json = preferences.getString("history", "[]") ?: "[]"
        runCatching {
            val array = JSONArray(json)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val item = StudioItem.fromJson(obj)
                if (File(itemDirectory, item.fileName).isFile) items.add(item)
            }
        }
        renderHistory()
    }

    private fun persistHistory() {
        val array = JSONArray()
        items.forEach { array.put(it.toJson()) }
        preferences.edit().putString("history", array.toString()).apply()
    }

    private fun renderHistory() {
        if (!::historyPanel.isInitialized) return
        historyPanel.removeAllViews()
        if (items.isEmpty()) {
            historyPanel.addView(label("Пока нет готовых прогонов.", 13f, Color.LTGRAY))
            return
        }
        items.forEach { item ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                setBackgroundColor(Color.rgb(24, 28, 36))
            }
            card.addView(label("${item.voiceName} · ${formatDate(item.createdAt)}", 14f, Color.WHITE))
            card.addView(label("${formatTime(item.durationSeconds)} · MP3 ${formatBytes(item.mp3Bytes)}", 12f, Color.LTGRAY))
            card.addView(label(item.text, 13f, Color.WHITE))
            card.addView(label(pcmSummary(item), 11f, Color.rgb(160, 174, 192)))
            card.addView(label("Настройки: ${item.settings}", 10f, Color.GRAY))
            val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            actions.addView(actionButton("▶ Слушать") { playItem(item) }, weightedParams())
            actions.addView(actionButton("↓ Сохранить MP3") { exportItem(item) }, weightedParams())
            actions.addView(actionButton("Удалить") { deleteItem(item) }, weightedParams())
            card.addView(actions)
            val wrapper = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(10)); addView(card) }
            historyPanel.addView(wrapper)
        }
    }

    private fun playItem(item: StudioItem) {
        val file = File(itemDirectory, item.fileName)
        if (!file.isFile) {
            statusText.text = "Файл прогона не найден."
            return
        }
        stopPlayback()
        try {
            mediaPlayer = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener { stopPlayback() }
                setOnErrorListener { _, _, _ -> stopPlayback(); statusText.text = "Не удалось воспроизвести аудио."; true }
                prepare()
                start()
            }
            statusText.text = "Воспроизведение: ${item.voiceName}"
        } catch (error: Throwable) {
            stopPlayback()
            statusText.text = "Ошибка воспроизведения: ${error.message}"
        }
    }

    private fun stopPlayback() {
        runCatching { mediaPlayer?.stop() }
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
    }

    private fun exportItem(item: StudioItem) {
        val file = File(itemDirectory, item.fileName)
        if (!file.isFile) {
            statusText.text = "Файл прогона не найден."
            return
        }
        worker.execute {
            try {
                val location = saveToDownloads(file)
                mainHandler.post { if (!destroyed) statusText.text = "MP3 сохранён: $location" }
            } catch (error: Throwable) {
                mainHandler.post { if (!destroyed) statusText.text = "Не удалось сохранить MP3: ${error.message}" }
            }
        }
    }

    private fun deleteItem(item: StudioItem) {
        if (mediaPlayer != null) stopPlayback()
        File(itemDirectory, item.fileName).delete()
        items.removeAll { it.id == item.id }
        persistHistory()
        renderHistory()
        statusText.text = "Прогон удалён из списка и памяти приложения."
    }

    private fun actionButton(title: String, action: () -> Unit): Button =
        Button(this).apply { text = title; textSize = 10f; setOnClickListener { action() } }

    private fun weightedParams() = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

    private fun saveToDownloads(source: File): String {
        val name = "Qwen-${System.currentTimeMillis()}.mp3"
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val directory = getExternalFilesDir(Environment.DIRECTORY_MUSIC)
                ?: error("External music directory is unavailable")
            val destination = File(directory, name)
            source.copyTo(destination, overwrite = true)
            return destination.absolutePath
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/mpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/BRAT Qwen Studio")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("Android could not create the MP3 in Downloads")
        try {
            val output = contentResolver.openOutputStream(uri, "w")
                ?: error("Android could not open the MP3 output stream")
            output.use { stream -> source.inputStream().use { it.copyTo(stream) } }
            contentResolver.update(uri, ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }, null, null)
            return uri.toString()
        } catch (error: Throwable) {
            contentResolver.delete(uri, null, null)
            throw error
        }
    }

    private fun section(value: String) = label(value, 12f, Color.rgb(125, 170, 220)).apply {
        setPadding(0, dp(18), 0, dp(8))
    }

    private fun label(value: String, size: Float, color: Int) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun formatTime(seconds: Double): String {
        val total = seconds.toLong().coerceAtLeast(0L)
        return if (total >= 3600) String.format(Locale.US, "%d:%02d:%02d", total / 3600, total % 3600 / 60, total % 60)
        else String.format(Locale.US, "%d:%02d", total / 60, total % 60)
    }

    private fun formatDate(epoch: Long): String =
        java.text.SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(java.util.Date(epoch))

    private fun formatBytes(bytes: Long): String =
        String.format(Locale.US, "%.1f МБ", bytes / (1024.0 * 1024.0))

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        destroyed = true
        timerHandler.removeCallbacksAndMessages(null)
        activeCancellation?.set(true)
        runtime.cancelCurrent()
        stopPlayback()
        modelPanel.close()
        worker.execute { runCatching { runtime.release() } }
        worker.shutdown()
        super.onDestroy()
    }

    private data class StudioItem(
        val id: String,
        val voiceId: String,
        val voiceName: String,
        val text: String,
        val fileName: String,
        val createdAt: Long,
        val durationSeconds: Double,
        val sampleRate: Int,
        val sampleCount: Long,
        val pcmBytes: Long,
        val mp3Bytes: Long,
        val rms: Double,
        val peak: Float,
        val settings: String
    ) {
        fun toJson() = JSONObject().apply {
            put("id", id); put("voiceId", voiceId); put("voiceName", voiceName); put("text", text)
            put("fileName", fileName); put("createdAt", createdAt); put("durationSeconds", durationSeconds)
            put("sampleRate", sampleRate); put("sampleCount", sampleCount); put("pcmBytes", pcmBytes)
            put("mp3Bytes", mp3Bytes); put("rms", rms); put("peak", peak.toDouble()); put("settings", settings)
        }

        companion object {
            fun fromJson(o: JSONObject) = StudioItem(
                id = o.getString("id"), voiceId = o.getString("voiceId"), voiceName = o.getString("voiceName"),
                text = o.getString("text"), fileName = o.getString("fileName"), createdAt = o.getLong("createdAt"),
                durationSeconds = o.getDouble("durationSeconds"), sampleRate = o.getInt("sampleRate"),
                sampleCount = o.getLong("sampleCount"), pcmBytes = o.getLong("pcmBytes"), mp3Bytes = o.getLong("mp3Bytes"),
                rms = o.getDouble("rms"), peak = o.getDouble("peak").toFloat(), settings = o.optString("settings")
            )
        }
    }
}

internal object QwenMp3Encoder {
    private val bridge = QwenNativeBridge()

    fun encode(samples: FloatArray, destination: File, bitrateKbps: Int) {
        System.loadLibrary("brat_qwen")
        check(bridge.nativeEncodeMp3(samples, destination.absolutePath, bitrateKbps)) {
            "Native MP3 encoder did not produce an output file"
        }
        check(destination.isFile && destination.length() > 128L) {
            "MP3 encoder produced an invalid or empty file"
        }
    }
}
