package com.bratai.assistant

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContentValues
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.graphics.Color
import android.os.Debug
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import android.content.IntentFilter
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.Locale
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.Executors
import java.util.concurrent.TimeoutException

/**
 * On-device Qwen diagnostics against the same resident runtime used by VoiceController.
 */
class QwenRuntimeSmokeTestPanel(
    private val context: Context,
    private val modelRoot: File,
    private val registry: VoiceModelRegistry = Qwen3TtsModelCatalog.createRegistry(),
    private val runtime: Qwen3TtsRuntime = Qwen3TtsRuntime(),
    private val beforeRuntimeAction: () -> Unit = {}
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val journal = VoiceDiagnosticJournal(maxEvents = 250000)
    private val playback = AndroidAudioTrackPlayback(journal)

    private val statusText = TextView(context)
    private val metadataText = TextView(context)
    private val metricsText = TextView(context)
    private val logText = TextView(context)
    private lateinit var logScroll: ScrollView
    private val phraseInput = EditText(context)
    private val loadButton = Button(context)
    private val synthesizeButton = Button(context)
    private val releaseButton = Button(context)
    private val copyButton = Button(context)
    private val exportButton = Button(context)
    private val seedModeButton = Button(context)
    private val synthesisModeButton = Button(context)
    private val seedInput = EditText(context)
    private val speakerInput = EditText(context)
    private val cpuThreadsInput = EditText(context)
    private val armKernelButton = Button(context)
    private val testCounterText = TextView(context)
    private var experimentalArmF16F32 = false
    private var fixedSeedMode = true
    private var streamingMode = true
    private var synthesisCount = 0
    private val secureRandom = SecureRandom()

    @Volatile
    private var modelReady = false

    @Volatile
    private var runtimeLoaded = false

    val view: View = buildView()

    init {
        journal.record(
            VoiceDiagnosticLevel.INFO,
            "DIAGNOSTICS",
            "SESSION_STARTED",
            "Qwen runtime smoke-test session started",
            mapOf(
                "sessionId" to journal.sessionId,
                "diagnosticMode" to "ACCUMULATOR_AUDIO_TRACK",
                "sinkType" to "ANDROID_AUDIO_TRACK",
                "audioOutputEnabled" to "true",
                "audioTrackCreated" to "false",
                "journalSchemaVersion" to "4",
                "appPackage" to context.packageName,
                "appVersionName" to runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "" }.getOrDefault("unknown"),
                "appVersionCode" to runCatching { context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toString() }.getOrDefault("unknown"),
                "buildGitSha" to BuildConfig.BRAT_GIT_SHA,
                "buildRunId" to BuildConfig.BRAT_BUILD_RUN,
                "processId" to android.os.Process.myPid().toString(),
                "buildFingerprint" to android.os.Build.FINGERPRINT,
                "buildId" to android.os.Build.ID,
                "buildIncremental" to android.os.Build.VERSION.INCREMENTAL,
                "kernelVersion" to readDiagnosticFile("/proc/version"),
                "bootId" to readDiagnosticFile("/proc/sys/kernel/random/boot_id"),
                "manufacturer" to android.os.Build.MANUFACTURER,
                "model" to android.os.Build.MODEL,
                "device" to android.os.Build.DEVICE,
                "product" to android.os.Build.PRODUCT,
                "hardware" to android.os.Build.HARDWARE,
                "board" to android.os.Build.BOARD,
                "androidRelease" to android.os.Build.VERSION.RELEASE,
                "sdkInt" to android.os.Build.VERSION.SDK_INT.toString(),
                "supportedAbis" to android.os.Build.SUPPORTED_ABIS.joinToString(","),
                "availableProcessors" to Runtime.getRuntime().availableProcessors().toString(),
                "maxHeapBytes" to Runtime.getRuntime().maxMemory().toString(),
                "nativeLibraryDir" to context.applicationInfo.nativeLibraryDir
            )
        )
        recordEnvironmentSnapshot("SESSION_START")
        renderLog()
        setStatus("Проверяю установленную модель…")
        executor.execute {
            val installed = runCatching {
                Qwen3TtsModelCatalog.restoreInstalledModel(modelRoot, registry)
            }.getOrElse { error ->
                recordError("MODEL_RESTORE_FAILED", error)
                false
            }
            modelReady = installed
            record(
                if (installed) VoiceDiagnosticLevel.INFO else VoiceDiagnosticLevel.WARNING,
                "MODEL_RESTORE",
                if (installed) "MODEL_READY" else "MODEL_NOT_READY",
                if (installed) "Оба файла модели найдены; повторная загрузка не требуется."
                else "Установленная пара Qwen не найдена или неполна.",
                mapOf("modelId" to Qwen3TtsModelCatalog.MODEL_ID)
            )
            recordModelArtifactSnapshot()
            onMain {
                setStatus(
                    if (installed) "Модель установлена. Runtime ещё не загружен."
                    else "Модель не готова. Сначала проверь панель установки выше."
                )
                loadButton.isEnabled = installed
                renderLog()
            }
        }
    }

    private fun buildView(): View {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 18, 18, 18)
            setBackgroundColor(Color.rgb(20, 27, 38))
        }
        panel.addView(TextView(context).apply {
            text = "QWEN RUNTIME SMOKE TEST"
            textSize = 12f
            setTextColor(Color.rgb(112, 190, 255))
        })
        panel.addView(TextView(context).apply {
            text = "Нативный синтез · PCM Accumulator · Safety Sensor · AudioTrack"
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(0, 6, 0, 10)
        })
        statusText.textSize = 14f
        statusText.setTextColor(Color.WHITE)
        panel.addView(statusText)

        metadataText.textSize = 12f
        metadataText.setTextColor(Color.LTGRAY)
        metadataText.setPadding(0, 8, 0, 4)
        panel.addView(metadataText)

        metricsText.textSize = 12f
        metricsText.setTextColor(Color.LTGRAY)
        metricsText.setPadding(0, 4, 0, 10)
        panel.addView(metricsText)

        phraseInput.setText("Привет! Это проверка локального голоса БРАТ.")
        phraseInput.setTextColor(Color.WHITE)
        phraseInput.setHintTextColor(Color.GRAY)
        phraseInput.setHint("Текст для синтеза")
        panel.addView(phraseInput)

        seedInput.setText("42")
        seedInput.setSingleLine(true)
        seedInput.setTextColor(Color.WHITE)
        seedInput.hint = "Seed"
        panel.addView(seedInput)
        speakerInput.setText("ryan")
        speakerInput.setSingleLine(true)
        speakerInput.setTextColor(Color.WHITE)
        speakerInput.hint = "Speaker из metadata"
        panel.addView(speakerInput)
        cpuThreadsInput.setText("0")
        cpuThreadsInput.setSingleLine(true)
        cpuThreadsInput.inputType = android.text.InputType.TYPE_CLASS_NUMBER
        cpuThreadsInput.setTextColor(Color.WHITE)
        cpuThreadsInput.hint = "CPU threads: 0 = upstream auto, 1..8 = override"
        panel.addView(cpuThreadsInput)
        armKernelButton.text = "ARM F16×F32 kernel: OFF (штатный GGML)"
        armKernelButton.setOnClickListener {
            experimentalArmF16F32 = !experimentalArmF16F32
            armKernelButton.text = if (experimentalArmF16F32)
                "ARM F16×F32 kernel: ON (ЭКСПЕРИМЕНТ)"
            else
                "ARM F16×F32 kernel: OFF (штатный GGML)"
        }
        panel.addView(armKernelButton)
        synthesisModeButton.text = "Режим теста: STREAMING · ACCUMULATOR · AUDIOTRACK"
        synthesisModeButton.isEnabled = false
        synthesisModeButton.visibility = View.GONE
        panel.addView(synthesisModeButton)
        seedModeButton.text = "Seed mode: FIXED"
        seedModeButton.setOnClickListener {
            fixedSeedMode = !fixedSeedMode
            seedModeButton.text = if (fixedSeedMode) "Seed mode: FIXED" else "Seed mode: RANDOM"
            seedInput.isEnabled = fixedSeedMode
        }
        panel.addView(seedModeButton)
        testCounterText.setTextColor(Color.rgb(255, 205, 112))
        testCounterText.textSize = 13f
        testCounterText.text = "Синтезов в сессии: 0/5"
        panel.addView(testCounterText)

        loadButton.text = "Загрузить Qwen в RAM"
        loadButton.isEnabled = false
        loadButton.setOnClickListener {
            beforeRuntimeAction()
            startLoad()
        }
        synthesizeButton.text = "Синтезировать и воспроизвести через AudioTrack"
        synthesizeButton.isEnabled = false
        synthesizeButton.setOnClickListener {
            beforeRuntimeAction()
            startSynthesis()
        }
        releaseButton.text = "Освободить модель из RAM"
        releaseButton.isEnabled = false
        releaseButton.setOnClickListener {
            beforeRuntimeAction()
            startRelease()
        }
        copyButton.text = "Скопировать журнал (короткий)"
        copyButton.setOnClickListener { copyJournal() }
        exportButton.text = "Экспортировать полный журнал в файл"
        exportButton.setOnClickListener { exportJournal() }

        listOf(loadButton, synthesizeButton, releaseButton, copyButton, exportButton).forEach {
            panel.addView(it)
        }

        panel.addView(TextView(context).apply {
            text = "ЖУРНАЛ СОБЫТИЙ"
            textSize = 12f
            setTextColor(Color.rgb(112, 190, 255))
            setPadding(0, 14, 0, 6)
        })
        logText.textSize = 10f
        logText.typeface = android.graphics.Typeface.MONOSPACE
        logText.setTextColor(Color.rgb(220, 226, 235))
        logText.setBackgroundColor(Color.rgb(11, 15, 22))
        logText.setPadding(10, 10, 10, 10)
        logScroll = ScrollView(context).apply {
            isFillViewport = true
            isSmoothScrollingEnabled = true
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(logText)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(320)
            )
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN,
                    android.view.MotionEvent.ACTION_MOVE ->
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                    android.view.MotionEvent.ACTION_UP,
                    android.view.MotionEvent.ACTION_CANCEL ->
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                }
                false
            }
        }
        panel.addView(logScroll)
        return panel
    }

    private fun startLoad() {
        if (!modelReady || runtimeLoaded) return
        loadButton.isEnabled = false
        setStatus("Загружаю модель в нативный runtime…")
        val requestedCpuThreads = cpuThreadsInput.text?.toString()?.toIntOrNull() ?: 0
        if (requestedCpuThreads !in 0..8) {
            loadButton.isEnabled = true
            Toast.makeText(context, "CPU threads: 0 (auto) или от 1 до 8", Toast.LENGTH_LONG).show()
            return
        }
        synthesisCount = 0
        testCounterText.text = "Синтезов в сессии: 0/5"
        record(VoiceDiagnosticLevel.INFO, "QWEN_RUNTIME", "LOAD_STARTED", "Начата загрузка модели.", mapOf("requestedCpuThreads" to requestedCpuThreads.toString()))
        executor.execute {
            val before = memorySnapshot()
            val started = System.nanoTime()
            try {
                val model = registry.get(Qwen3TtsModelCatalog.MODEL_ID)
                    ?: error("Qwen model descriptor is missing from registry")
                val configuredModel = model.copy(
                    runtimeConfiguration = (model.runtimeConfiguration as Qwen3TtsRuntimeConfiguration)
                        .copy(cpuThreads = requestedCpuThreads)
                )
                runtime.prepare(configuredModel)
                val durationMs = (System.nanoTime() - started) / 1_000_000L
                val metadata = runtime.diagnosticsMetadata()
                    ?: error("Runtime loaded but did not expose checkpoint metadata")
                runtimeLoaded = true
                val after = memorySnapshot()
                record(
                    VoiceDiagnosticLevel.INFO,
                    "QWEN_RUNTIME",
                    "LOAD_COMPLETED",
                    "Нативная модель загружена и прошла проверку metadata.",
                    mapOf(
                        "durationMs" to durationMs.toString(),
                        "modelType" to metadata.modelType,
                        "requestedCpuThreads" to requestedCpuThreads.toString(),
                        "languages" to metadata.languages.joinToString(","),
                        "speakers" to metadata.speakers.joinToString(",")
                    )
                )
                recordMemory("MEMORY_AFTER_LOAD", before, after)
                recordEnvironmentSnapshot("AFTER_MODEL_LOAD")
                onMain {
                    metadataText.text = "Тип: ${metadata.modelType}\nCPU threads: ${if (requestedCpuThreads == 0) "upstream auto" else requestedCpuThreads}\nЯзыки: ${metadata.languages.joinToString()}\nСпикеры: ${metadata.speakers.joinToString()}"
                    metricsText.text = "Холодная загрузка: ${durationMs} мс\n${formatMemory(after)}"
                    setStatus("Qwen загружен в RAM. Можно запускать тестовый синтез.")
                    synthesizeButton.isEnabled = synthesisCount < 5
                    releaseButton.isEnabled = true
                    renderLog()
                }
            } catch (error: Throwable) {
                runtimeLoaded = false
                recordError("LOAD_FAILED", error)
                onMain {
                    setStatus("Не удалось загрузить Qwen: ${error.message}")
                    loadButton.isEnabled = modelReady
                    renderLog()
                }
            }
        }
    }

    private fun startSynthesis() {
        if (!runtimeLoaded) return
        if (synthesisCount >= 5) {
            Toast.makeText(context, "Пять тестов выполнено. Перезапусти приложение для новой чистой сессии.", Toast.LENGTH_LONG).show()
            return
        }
        val phrase = phraseInput.text?.toString().orEmpty()
        if (phrase.isBlank()) {
            Toast.makeText(context, "Введи текст для синтеза", Toast.LENGTH_SHORT).show()
            return
        }
        val speaker = speakerInput.text?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
        val availableSpeakers = runtime.diagnosticsMetadata()?.speakers.orEmpty()
        if (speaker !in availableSpeakers) {
            Toast.makeText(context, "Нет такого speaker. Доступны: ${availableSpeakers.joinToString()}", Toast.LENGTH_LONG).show()
            return
        }
        val seed = if (fixedSeedMode) seedInput.text?.toString()?.toLongOrNull() else (secureRandom.nextLong() and Long.MAX_VALUE)
        if (seed == null || seed < 0L) {
            Toast.makeText(context, "Укажи корректный seed (0 или больше)", Toast.LENGTH_SHORT).show()
            return
        }
        val sampling = QwenSamplingParameters(seed = seed).boundedForDiagnosticText(phrase)
        // This is an end-to-end playback test: allow synthesis and AudioTrack draining
        // to complete instead of applying the shorter capture-only smoke-test timeout.
        val maxDurationMs = 90_000L
        val selectedSeedMode = if (fixedSeedMode) "fixed" else "random"
        synthesisCount++
        val testNumber = synthesisCount
        onMain { testCounterText.text = "Синтезов в сессии: $testNumber/5" + if (testNumber >= 5) " · ПЕРЕЗАПУСТИ ПРИЛОЖЕНИЕ" else "" }
        synthesizeButton.isEnabled = false
        setStatus("Выполняется нативный синтез…")
        val inputAttributes = linkedMapOf(
            "testNumber" to testNumber.toString(), "text" to phrase,
            "textLength" to phrase.length.toString(), "language" to "russian",
            "modelId" to Qwen3TtsModelCatalog.MODEL_ID, "speaker" to speaker,
            "instruction" to "null", "seedMode" to selectedSeedMode,
            "seed" to seed.toString(), "temperature" to sampling.temperature.toString(),
            "topK" to sampling.topK.toString(), "topP" to sampling.topP.toString(),
            "repetitionPenalty" to sampling.repetitionPenalty.toString(),
            "subtalkerTemperature" to sampling.subtalkerTemperature.toString(),
            "subtalkerTopK" to sampling.subtalkerTopK.toString(),
            "subtalkerTopP" to sampling.subtalkerTopP.toString(),
            "maxNewTokens" to sampling.maxNewTokens.toString(),
            "maxDurationMs" to maxDurationMs.toString()
        )
        val selectedStreamingMode = streamingMode
        val selectedExperimentalArmF16F32 = experimentalArmF16F32
        synthesisModeButton.isEnabled = false
        record(VoiceDiagnosticLevel.INFO, "QWEN_SYNTHESIS", "SYNTHESIS_STARTED", "Начат тестовый синтез #$testNumber.", inputAttributes + mapOf("mode" to if (selectedStreamingMode) "streaming" else "buffered", "experimentalArmF16F32" to selectedExperimentalArmF16F32.toString()))
        executor.execute {
            if (selectedStreamingMode) {
                runStreamingDiagnostic(phrase, speaker, sampling, testNumber, seed, selectedSeedMode, selectedExperimentalArmF16F32)
                return@execute
            }
            val before = memorySnapshot()
            val started = System.nanoTime()
            try {
                val audio = runtime.synthesizeDiagnostic(phrase, object : VoiceCancellationSignal {
                    override fun isCancelled() = false
                }, sampling, speaker)
                val durationMs = (System.nanoTime() - started) / 1_000_000L
                val sampleRate = audio.sampleRate
                val sampleCount = audio.samples.size
                val pcmBytes = sampleCount * 4L
                val audioDurationMs = sampleCount * 1000L / sampleRate
                val rtf = if (audioDurationMs > 0L) durationMs.toDouble() / audioDurationMs else 0.0
                val after = memorySnapshot()
                record(
                    VoiceDiagnosticLevel.INFO,
                    "QWEN_SYNTHESIS",
                    "SYNTHESIS_COMPLETED",
                    "Получен непустой PCM буфер.",
                    mapOf(
                        "durationMs" to durationMs.toString(),
                        "sampleRate" to sampleRate.toString(),
                        "samples" to sampleCount.toString(),
                        "audioDurationMs" to audioDurationMs.toString(),
                        "rtf" to String.format(Locale.US, "%.3f", rtf),
                        "pcmBytes" to pcmBytes.toString(),
                        "testNumber" to testNumber.toString(), "speaker" to speaker,
                        "seed" to seed.toString(), "seedMode" to selectedSeedMode,
                        "text" to phrase, "language" to "russian", "modelId" to Qwen3TtsModelCatalog.MODEL_ID,
                        "temperature" to sampling.temperature.toString(), "topK" to sampling.topK.toString(),
                        "topP" to sampling.topP.toString(), "repetitionPenalty" to sampling.repetitionPenalty.toString(),
                        "subtalkerTemperature" to sampling.subtalkerTemperature.toString(),
                        "subtalkerTopK" to sampling.subtalkerTopK.toString(), "subtalkerTopP" to sampling.subtalkerTopP.toString(),
                        "maxNewTokens" to sampling.maxNewTokens.toString()
                    )
                )
                recordMemory("MEMORY_AFTER_SYNTHESIS", before, after)
                onMain {
                    metricsText.text = "Синтез: ${durationMs} мс · аудио: ${audioDurationMs} мс\nRTF: ${String.format(Locale.US, "%.3f", rtf)} · PCM: ${formatBytes(pcmBytes)}\nЧастота: ${sampleRate} Гц\n${formatMemory(after)}"
                    setStatus("Синтез завершён. Сохраняю PCM без воспроизведения…")
                    renderLog()
                }
                playback.play(
                    audio = audio,
                    onCompleted = {
                        record(VoiceDiagnosticLevel.INFO, "AUDIO_PLAYBACK", "PLAYBACK_COMPLETED", "Воспроизведение PCM завершено.")
                        // AudioTrackPlayback releases its native track immediately after this callback.
                        // Delay the sample so the playback worker can finish its finally block first.
                        mainHandler.postDelayed({
                            enqueueDiagnostic {
                                val afterPlayback = memorySnapshot()
                                recordMemory("MEMORY_AFTER_PLAYBACK", after, afterPlayback)
                                onMain {
                                    metricsText.text = "Синтез: ${durationMs} мс · аудио: ${audioDurationMs} мс\n" +
                                        "RTF: ${String.format(Locale.US, "%.3f", rtf)} · PCM: ${formatBytes(pcmBytes)}\n" +
                                        "После воспроизведения:\n${formatMemory(afterPlayback)}"
                                    setStatus("Синтез завершён; PCM сохранён без воспроизведения.")
                                    synthesizeButton.isEnabled = synthesisCount < 5
                                    synthesisModeButton.isEnabled = true
                                    renderLog()
                                }
                            }
                        }, 150L)
                    },
                    onError = { playbackError ->
                        recordError("PLAYBACK_FAILED", playbackError, "AUDIO_PLAYBACK")
                        mainHandler.postDelayed({
                            enqueueDiagnostic {
                                val afterPlayback = memorySnapshot()
                                recordMemory("MEMORY_AFTER_PLAYBACK_ERROR", after, afterPlayback)
                                onMain {
                                    setStatus("Ошибка воспроизведения: ${playbackError.message}")
                                    synthesizeButton.isEnabled = synthesisCount < 5
                                    synthesisModeButton.isEnabled = true
                                    renderLog()
                                }
                            }
                        }, 150L)
                    }
                )
            } catch (error: Throwable) {
                onMain { synthesisModeButton.isEnabled = true }
                val event = if (error is TimeoutException) "SYNTHESIS_TIMEOUT" else "SYNTHESIS_FAILED"
                recordError(event, error, "QWEN_SYNTHESIS", inputAttributes)
                onMain {
                    setStatus(if (error is TimeoutException) "Синтез остановлен по тайм-ауту." else "Ошибка синтеза: ${error.message}")
                    synthesizeButton.isEnabled = synthesisCount < 5
                    synthesisModeButton.isEnabled = true
                    renderLog()
                }
            }
        }
    }

    private fun runStreamingDiagnostic(
        phrase: String,
        speaker: String,
        sampling: QwenSamplingParameters,
        testNumber: Int,
        seed: Long,
        seedMode: String,
        experimentalArmF16F32: Boolean
    ) {
        val before = memorySnapshot()
        val started = System.nanoTime()
        recordEnvironmentSnapshot("SYNTHESIS_START", testNumber)
        var stream: VoiceAudioStream? = null
        var chunkIndex = 0
        val telemetryRunning = AtomicBoolean(false)
        var telemetryThread: Thread? = null
        var playbackDrainPending = false
        try {
            val activeStream = playback.beginStream(
                sampleRate = Qwen3TtsRuntime.OUTPUT_SAMPLE_RATE,
                traceId = journal.sessionId,
                onPlaybackStarted = {
                    record(VoiceDiagnosticLevel.INFO, "AUDIO_TRACK", "TEST_PLAYBACK_ACTUALLY_STARTED",
                        "Playback head продвинулся: AudioTrack начал обрабатывать PCM.")
                },
                onCompleted = {
                    telemetryRunning.set(false)
                    telemetryThread?.interrupt()
                    recordEnvironmentSnapshot("STREAM_PLAYBACK_COMPLETED", testNumber)
                    record(VoiceDiagnosticLevel.INFO, "AUDIO_PLAYBACK", "STREAM_PLAYBACK_COMPLETED", "Потоковое воспроизведение PCM завершено.")
                    enqueueDiagnostic {
                        val afterPlayback = memorySnapshot()
                        recordMemory("MEMORY_AFTER_STREAM_PLAYBACK", before, afterPlayback)
                        onMain {
                            metricsText.append("\nПосле воспроизведения:\n${formatMemory(afterPlayback)}")
                            setStatus("Потоковый синтез и воспроизведение AudioTrack завершены.")
                            synthesizeButton.isEnabled = synthesisCount < 5
                            synthesisModeButton.isEnabled = true
                            renderLog()
                        }
                    }
                },
                onError = { error ->
                    telemetryRunning.set(false)
                    telemetryThread?.interrupt()
                    recordEnvironmentSnapshot("STREAM_PLAYBACK_ERROR", testNumber)
                    recordError("STREAM_PLAYBACK_FAILED", error, "AUDIO_PLAYBACK")
                    onMain {
                        setStatus("Ошибка потокового воспроизведения: ${error.message}")
                        synthesizeButton.isEnabled = synthesisCount < 5
                        synthesisModeButton.isEnabled = true
                        renderLog()
                    }
                }
            )
            stream = activeStream
            telemetryRunning.set(true)
            telemetryThread = Thread({
                var sampleIndex = 0
                while (telemetryRunning.get() && System.nanoTime() - started < 180_000_000_000L) {
                    try { Thread.sleep(1000L) } catch (_: InterruptedException) { break }
                    if (!telemetryRunning.get()) break
                    sampleIndex++
                    recordEnvironmentSnapshot("SYNTHESIS_AND_PLAYBACK_SAMPLE", testNumber, sampleIndex)
                }
                if (telemetryRunning.get()) {
                    telemetryRunning.set(false)
                    journal.record(VoiceDiagnosticLevel.WARNING, "DEVICE_TELEMETRY", "TELEMETRY_MAX_DURATION_REACHED",
                        "Сэмплирование остановлено по защитному лимиту 180 секунд.", mapOf("testNumber" to testNumber.toString()))
                }
            }, "BRAT-QwenTelemetry").apply { isDaemon = true; start() }
            var previousChunkAtNs = started
            val stats = runtime.synthesizeDiagnosticStreaming(
                phrase,
                object : VoiceCancellationSignal { override fun isCancelled() = false },
                sampling,
                speaker,
                maxDurationMsOverride = 90_000L,
                experimentalArmF16F32 = experimentalArmF16F32
            ) { chunk ->
                val producedAtNs = System.nanoTime()
                val index = ++chunkIndex
                val sincePreviousMs = (producedAtNs - previousChunkAtNs) / 1_000_000L
                val sinceStartMs = (producedAtNs - started) / 1_000_000L
                previousChunkAtNs = producedAtNs
                record(VoiceDiagnosticLevel.DEBUG, "QWEN_CHUNK", "PCM_CHUNK_PRODUCED",
                    "Qwen выдал очередной PCM-чанк", mapOf(
                        "chunkIndex" to index.toString(), "samples" to chunk.size.toString(),
                        "audioDurationMs" to (chunk.size * 1000L / Qwen3TtsRuntime.OUTPUT_SAMPLE_RATE).toString(),
                        "sincePreviousChunkMs" to sincePreviousMs.toString(),
                        "sinceSynthesisStartMs" to sinceStartMs.toString(),
                        "producerThread" to Thread.currentThread().name
                    ))
                val handoffStartedNs = System.nanoTime()
                record(VoiceDiagnosticLevel.DEBUG, "PCM_ACCUMULATOR", "PCM_ACCUMULATOR_HANDOFF_STARTED",
                    "Передача PCM-блока в независимый аккумулятор.",
                    mapOf("chunkIndex" to index.toString(), "sinkType" to "ANDROID_AUDIO_TRACK",
                        "audioOutputEnabled" to "true", "producerThread" to Thread.currentThread().name))
                val accepted = activeStream.write(chunk)
                val handoffDurationMs = (System.nanoTime() - handoffStartedNs) / 1_000_000L
                record(if (accepted) VoiceDiagnosticLevel.DEBUG else VoiceDiagnosticLevel.ERROR,
                    "PCM_ACCUMULATOR", "PCM_ACCUMULATOR_HANDOFF_COMPLETED", "Аккумулятор завершил приём PCM-блока.",
                    mapOf("chunkIndex" to index.toString(), "accepted" to accepted.toString(),
                        "sinkType" to "ANDROID_AUDIO_TRACK", "audioOutputEnabled" to "true",
                        "producerThread" to Thread.currentThread().name,
                        "handoffDurationMs" to handoffDurationMs.toString()))
                accepted
            }
            stats.profilerLines.forEachIndexed { index, line ->
                record(VoiceDiagnosticLevel.INFO, "QWEN_PROFILER", "NATIVE_PERF_LINE",
                    "Строка внутреннего профилировщика Qwen",
                    mapOf("lineIndex" to index.toString(), "raw" to line))
            }
            record(VoiceDiagnosticLevel.INFO, "QWEN_SYNTHESIS", "SYNTHESIS_FINISH_REQUESTED",
                "Qwen вернул управление; отправлен маркер завершения в Accumulator.",
                mapOf("chunksProduced" to chunkIndex.toString(), "sinkType" to "ANDROID_AUDIO_TRACK"))
            playbackDrainPending = true
            activeStream.finish()
            val durationMs = (System.nanoTime() - started) / 1_000_000L
            val audioDurationMs = stats.sampleCount * 1000L / Qwen3TtsRuntime.OUTPUT_SAMPLE_RATE
            val rtf = if (audioDurationMs > 0L) durationMs.toDouble() / audioDurationMs else 0.0
            val pcmBytes = stats.sampleCount * 4L
            val after = memorySnapshot()
            record(
                VoiceDiagnosticLevel.INFO,
                "QWEN_SYNTHESIS",
                "STREAM_SYNTHESIS_COMPLETED",
                "Потоковый синтез завершён; PCM передан в Accumulator и AudioTrack.",
                mapOf(
                    "durationMs" to durationMs.toString(),
                    "firstChunkMs" to stats.firstChunkMs.toString(),
                    "nativeDurationMs" to stats.nativeDurationMs.toString(),
                    "chunkCount" to stats.chunkCount.toString(),
                    "sampleCount" to stats.sampleCount.toString(),
                    "sampleRate" to Qwen3TtsRuntime.OUTPUT_SAMPLE_RATE.toString(),
                    "sinkType" to "ANDROID_AUDIO_TRACK",
                    "audioOutputEnabled" to "true",
                    "audioTrackCreated" to "true",
                    "audioDurationMs" to audioDurationMs.toString(),
                    "rtf" to String.format(Locale.US, "%.3f", rtf),
                    "pcmBytes" to pcmBytes.toString(),
                    "producerThread" to Thread.currentThread().name,
                    "testNumber" to testNumber.toString(),
                    "speaker" to speaker,
                    "seed" to seed.toString(),
                    "seedMode" to seedMode,
                    "experimentalArmF16F32" to experimentalArmF16F32.toString(),
                    "text" to phrase,
                    "maxNewTokens" to sampling.maxNewTokens.toString()
                )
            )
            recordMemory("MEMORY_AFTER_STREAM_SYNTHESIS", before, after)
            recordEnvironmentSnapshot("SYNTHESIS_NATIVE_RETURN", testNumber)
            onMain {
                metricsText.text = "Потоковый синтез: ${durationMs} мс · аудио: ${audioDurationMs} мс\n" +
                    "Первый PCM: ${stats.firstChunkMs} мс · чанков: ${stats.chunkCount}\n" +
                    "RTF: ${String.format(Locale.US, "%.3f", rtf)} · PCM: ${formatBytes(pcmBytes)}\n" +
                    "Частота: ${Qwen3TtsRuntime.OUTPUT_SAMPLE_RATE} Гц\n${formatMemory(after)}"
                setStatus("Синтез завершён; ожидание полного воспроизведения AudioTrack.")
                synthesisModeButton.isEnabled = true
                renderLog()
            }
        } catch (error: Throwable) {
            record(VoiceDiagnosticLevel.ERROR, "QWEN_SYNTHESIS", "STREAM_SYNTHESIS_ABORTED",
                "Потоковый синтез прерван до штатного завершения.",
                mapOf("chunksProduced" to chunkIndex.toString(),
                    "elapsedMs" to ((System.nanoTime() - started) / 1_000_000L).toString(),
                    "exception" to error.javaClass.name,
                    "errorMessage" to (error.message ?: ""),
                    "sinkType" to "ANDROID_AUDIO_TRACK",
                    "streamCancellationRequested" to "true"))
            stream?.cancel()
            val event = if (error is TimeoutException) "STREAM_SYNTHESIS_TIMEOUT" else "STREAM_SYNTHESIS_FAILED"
            recordError(event, error, "QWEN_SYNTHESIS")
            recordEnvironmentSnapshot("SYNTHESIS_ERROR", testNumber)
            onMain {
                setStatus("Ошибка потокового синтеза: ${error.message}")
                synthesizeButton.isEnabled = synthesisCount < 5
                synthesisModeButton.isEnabled = true
                renderLog()
            }
        } finally {
            if (!playbackDrainPending) {
                telemetryRunning.set(false)
                telemetryThread?.interrupt()
                runCatching { telemetryThread?.join(1500L) }
            }
        }
    }

    private fun startRelease() {
        if (!runtimeLoaded) return
        releaseButton.isEnabled = false
        synthesizeButton.isEnabled = false
        record(VoiceDiagnosticLevel.INFO, "QWEN_RUNTIME", "RELEASE_STARTED", "Запрошено освобождение нативной модели.")
        executor.execute {
            runCatching { playback.stop() }
            val beforeRelease = memorySnapshot()
            recordMemory("MEMORY_BEFORE_RELEASE", emptyMap(), beforeRelease)
            val started = System.nanoTime()
            try {
                runtime.release()
                runtimeLoaded = false
                val durationMs = (System.nanoTime() - started) / 1_000_000L
                val afterRelease = memorySnapshot()
                record(
                    VoiceDiagnosticLevel.INFO,
                    "QWEN_RUNTIME",
                    "RELEASE_COMPLETED",
                    "Нативный handle освобождён.",
                    mapOf("durationMs" to durationMs.toString())
                )
                recordMemory("MEMORY_AFTER_RELEASE", beforeRelease, afterRelease)
                onMain {
                    metadataText.text = "Нативный runtime освобождён."
                    metricsText.text = formatMemory(afterRelease)
                    setStatus("Модель выгружена из runtime.")
                    loadButton.isEnabled = modelReady
                    synthesizeButton.isEnabled = false
                    releaseButton.isEnabled = false
                    renderLog()
                }
            } catch (error: Throwable) {
                recordError("RELEASE_FAILED", error)
                onMain {
                    setStatus("Ошибка освобождения: ${error.message}")
                    releaseButton.isEnabled = true
                    renderLog()
                }
            }
        }
    }

    private fun enqueueDiagnostic(action: () -> Unit) {
        if (executor.isShutdown) return
        runCatching { executor.execute(action) }
    }


    private fun readDiagnosticFile(path: String): String =
        runCatching { File(path).readText().trim().take(4096) }.getOrDefault("unavailable")

    private fun recordEnvironmentSnapshot(stage: String, testNumber: Int? = null, sampleIndex: Int? = null) {
        val attributes = linkedMapOf<String, String>(
            "stage" to stage,
            "elapsedRealtimeMs" to SystemClock.elapsedRealtime().toString(),
            "uptimeMs" to SystemClock.uptimeMillis().toString(),
            "loadAverage" to readDiagnosticFile("/proc/loadavg"),
            "processStatus" to readDiagnosticFile("/proc/self/status")
                .lineSequence()
                .filter { it.startsWith("VmRSS:") || it.startsWith("VmHWM:") || it.startsWith("VmSize:") || it.startsWith("Threads:") || it.startsWith("voluntary_ctxt_switches:") || it.startsWith("nonvoluntary_ctxt_switches:") }
                .joinToString(";"),
            "processStat" to readDiagnosticFile("/proc/self/stat"),
            "systemCpuStat" to readDiagnosticFile("/proc/stat").lineSequence().firstOrNull().orEmpty(),
            "cpuOnline" to readDiagnosticFile("/sys/devices/system/cpu/online"),
            "cpuGovernorPolicy0" to readDiagnosticFile("/sys/devices/system/cpu/cpufreq/policy0/scaling_governor"),
            "cpuFreqPolicy0KHz" to readDiagnosticFile("/sys/devices/system/cpu/cpufreq/policy0/scaling_cur_freq"),
            "cpuMinPolicy0KHz" to readDiagnosticFile("/sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq"),
            "cpuMaxPolicy0KHz" to readDiagnosticFile("/sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq"),
            "thermalStatus" to runCatching {
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    (context.getSystemService(Context.POWER_SERVICE) as PowerManager).currentThermalStatus.toString()
                } else "unsupported"
            }.getOrDefault("unavailable")
        )
        for (cpu in 0..7) {
            attributes["cpu${cpu}FreqKHz"] =
                readDiagnosticFile("/sys/devices/system/cpu/cpu${cpu}/cpufreq/scaling_cur_freq")
        }
        val battery = runCatching {
            context.registerReceiver(null, IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        if (battery != null) {
            attributes["batteryLevel"] = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1).toString()
            attributes["batteryScale"] = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1).toString()
            attributes["batteryTemperatureTenthsC"] = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1).toString()
            attributes["batteryVoltageMv"] = battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1).toString()
            attributes["batteryHealth"] = battery.getIntExtra(BatteryManager.EXTRA_HEALTH, -1).toString()
            attributes["batteryStatus"] = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1).toString()
            attributes["batteryPlugged"] = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1).toString()
        }
        testNumber?.let { attributes["testNumber"] = it.toString() }
        sampleIndex?.let { attributes["sampleIndex"] = it.toString() }
        journal.record(VoiceDiagnosticLevel.INFO, "DEVICE_TELEMETRY", "ENVIRONMENT_SNAPSHOT",
            "Снимок системной нагрузки, частот CPU, thermal и батареи.", attributes)
    }

    private fun recordModelArtifactSnapshot() {
        val descriptor = registry.get(Qwen3TtsModelCatalog.MODEL_ID)
        val root = descriptor?.modelLocation?.let(::File)
        val config = descriptor?.runtimeConfiguration as? Qwen3TtsRuntimeConfiguration
        val expected = Qwen3TtsModelCatalog.packageDefinition.artifacts.associateBy { it.fileName }
        val attributes = linkedMapOf<String, String>(
            "modelId" to Qwen3TtsModelCatalog.MODEL_ID,
            "modelVersion" to Qwen3TtsModelCatalog.MODEL_VERSION,
            "modelLocation" to (root?.absolutePath ?: "unavailable"),
            "modelPackageChecksum" to (descriptor?.checksumSha256 ?: "unavailable")
        )
        listOfNotNull(config?.talkerModelFile, config?.codecModelFile).forEach { fileName ->
            val file = root?.let { File(it, fileName) }
            val key = fileName.replace('.', '_')
            attributes["${key}_exists"] = (file?.isFile == true).toString()
            attributes["${key}_bytes"] = (file?.length() ?: -1L).toString()
            attributes["${key}_lastModifiedMs"] = (file?.lastModified() ?: 0L).toString()
            attributes["${key}_expectedSha256"] = expected[fileName]?.sha256 ?: "unavailable"
        }
        journal.record(VoiceDiagnosticLevel.INFO, "MODEL_ARTIFACTS", "MODEL_FILES_SNAPSHOT",
            "Идентификаторы и размеры установленной пары модели; SHA указаны как контрольные значения установщика, не пересчитаны в этой сессии.", attributes)
    }

    private fun memorySnapshot(): Map<String, Long> {
        val javaRuntime = Runtime.getRuntime()
        val native = Debug.getNativeHeapAllocatedSize()
        val memoryInfo = Debug.MemoryInfo()
        Debug.getMemoryInfo(memoryInfo)
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val systemMemory = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(systemMemory)
        return mapOf(
            "javaUsedBytes" to (javaRuntime.totalMemory() - javaRuntime.freeMemory()),
            "javaMaxBytes" to javaRuntime.maxMemory(),
            "nativeHeapBytes" to native,
            "processPssBytes" to (memoryInfo.totalPss.toLong() * 1024L),
            "systemAvailableBytes" to systemMemory.availMem,
            "systemTotalBytes" to systemMemory.totalMem,
            "processCpuTimeMs" to android.os.Process.getElapsedCpuTime(),
            "threadCpuTimeNs" to Debug.threadCpuTimeNanos(),
            "elapsedRealtimeMs" to SystemClock.elapsedRealtime()
        )
    }

    private fun recordMemory(
        event: String,
        before: Map<String, Long>,
        after: Map<String, Long>
    ) {
        val attributes = linkedMapOf<String, String>()
        after.forEach { (key, value) ->
            attributes[key] = value.toString()
            before[key]?.let { attributes["${key}Before"] = it.toString() }
            before[key]?.let { attributes["${key}Delta"] = (value - it).toString() }
        }
        record(VoiceDiagnosticLevel.INFO, "DEVICE_MEMORY", event, "Снимок памяти процесса и системы.", attributes)
    }

    private fun formatMemory(values: Map<String, Long>): String =
        "Java heap: ${formatBytes(values["javaUsedBytes"] ?: 0L)} / ${formatBytes(values["javaMaxBytes"] ?: 0L)}\n" +
            "Native heap: ${formatBytes(values["nativeHeapBytes"] ?: 0L)} · PSS: ${formatBytes(values["processPssBytes"] ?: 0L)}\n" +
            "Свободно в системе: ${formatBytes(values["systemAvailableBytes"] ?: 0L)} / ${formatBytes(values["systemTotalBytes"] ?: 0L)}"

    private fun formatBytes(bytes: Long): String =
        String.format(Locale.US, "%.1f MiB", bytes / (1024.0 * 1024.0))

    private fun recordError(event: String, error: Throwable, component: String = "QWEN_RUNTIME", attributes: Map<String, String> = emptyMap()) {
        record(
            VoiceDiagnosticLevel.ERROR,
            component,
            event,
            error.message ?: error.javaClass.simpleName,
            attributes + mapOf("exception" to error.javaClass.name, "errorMessage" to (error.message ?: ""))
        )
    }

    private fun record(
        level: VoiceDiagnosticLevel,
        component: String,
        event: String,
        message: String,
        attributes: Map<String, String> = emptyMap()
    ) {
        journal.record(level, component, event, message, attributes)
        renderLog()
    }

    private fun renderLog() {
        onMain {
            val text = journal.snapshot().takeLast(80).joinToString("\n\n") { item ->
                val attributes = item.attributes.entries.joinToString("  ") { (key, value) -> "$key=$value" }
                String.format(
                    Locale.US,
                    "+%06dms  %-7s  %-16s  %s\n%s",
                    item.elapsedMs,
                    item.level.name,
                    item.event,
                    item.message,
                    attributes
                )
            }
            val wasAtBottom = logScroll.height == 0 ||
                logScroll.scrollY + logScroll.height >= logText.height - dp(24)
            logText.text = text
            if (wasAtBottom) {
                logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
            }
        }
    }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    private fun exportJournal() {
        exportButton.isEnabled = false
        setStatus("Сохраняю полный JSONL-журнал…")
        executor.execute {
            val fileName = "brat-qwen-${journal.sessionId}.jsonl"
            try {
                val jsonl = journal.toJsonLines()
                val savedLocation: String
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                        put(MediaStore.Downloads.MIME_TYPE, "application/x-ndjson")
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/BRAT")
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri: Uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: error("Android не создал файл в Downloads")
                    try {
                        resolver.openOutputStream(uri, "w")?.bufferedWriter(Charsets.UTF_8)?.use {
                            it.write(jsonl)
                            it.newLine()
                        } ?: error("Не удалось открыть файл журнала")
                        values.clear()
                        values.put(MediaStore.Downloads.IS_PENDING, 0)
                        resolver.update(uri, values, null, null)
                    } catch (error: Throwable) {
                        resolver.delete(uri, null, null)
                        throw error
                    }
                    savedLocation = "Загрузки/BRAT/$fileName"
                } else {
                    val directory = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
                        ?: error("Внешнее хранилище приложения недоступно")
                    val target = File(directory, fileName)
                    target.writeText(jsonl + "\n", Charsets.UTF_8)
                    savedLocation = target.absolutePath
                }
                onMain {
                    exportButton.isEnabled = true
                    setStatus("Полный журнал сохранён: $savedLocation")
                    Toast.makeText(context, "Журнал сохранён: $fileName", Toast.LENGTH_LONG).show()
                    renderLog()
                }
            } catch (error: Throwable) {
                onMain {
                    exportButton.isEnabled = true
                    setStatus("Не удалось экспортировать журнал: ${error.message}")
                    Toast.makeText(context, "Ошибка экспорта: ${error.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
    private fun copyJournal() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("BRAT Voice diagnostics", journal.toJsonLines()))
        Toast.makeText(context, "JSONL-журнал скопирован в буфер обмена", Toast.LENGTH_SHORT).show()
    }

    private fun setStatus(value: String) {
        onMain { statusText.text = value }
    }

    private fun onMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action()
        else mainHandler.post(action)
    }

    fun close() {
        runtime.cancelCurrent()
        executor.execute {
            runCatching { playback.release() }
            runCatching { runtime.release() }
            record(VoiceDiagnosticLevel.INFO, "DIAGNOSTICS", "SESSION_CLOSED", "Qwen diagnostic panel closed.")
        }
        executor.shutdown()
    }
}
