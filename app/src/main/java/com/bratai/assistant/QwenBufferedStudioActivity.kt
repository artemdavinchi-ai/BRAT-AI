package com.bratai.assistant

import android.app.Activity
import android.content.ContentValues
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.TextView
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Isolated full-buffer Qwen TTS workbench.
 * One input string -> one native synthesis call -> one complete PCM buffer -> MP3.
 */
class QwenBufferedStudioActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var registry: VoiceModelRegistry
    private lateinit var runtime: Qwen3TtsRuntime
    private lateinit var modelPanel: QwenModelDownloadPanel
    private lateinit var textInput: EditText
    private lateinit var characterSpinner: Spinner
    private var selectedModelId: String = "${Qwen3TtsModelCatalog.MODEL_ID}-sirena"
    private lateinit var statusText: TextView
    private lateinit var synthesizeButton: Button
    private lateinit var cancelButton: Button
    private lateinit var progressBar: ProgressBar

    @Volatile private var activeCancellation: AtomicBoolean? = null
    @Volatile private var destroyed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(12, 14, 18)
        window.navigationBarColor = Color.rgb(12, 14, 18)

        registry = Qwen3TtsModelCatalog.createRegistry()
        runtime = Qwen3TtsRuntime()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(24))
            setBackgroundColor(Color.rgb(12, 14, 18))
        }
        val heading = TextView(this).apply {
            text = "QWEN TTS STUDIO"
            textSize = 23f
            setTextColor(Color.WHITE)
            letterSpacing = 0.08f
        }
        val subtitle = TextView(this).apply {
            text = "Локальный синтез · полный буфер · MP3"
            textSize = 14f
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(5), 0, dp(16))
        }
        val characterLabel = TextView(this).apply {
            text = "ПЕРСОНАЖ"
            textSize = 12f
            setTextColor(Color.rgb(160, 174, 192))
            setPadding(0, dp(8), 0, dp(6))
        }
        characterSpinner = Spinner(this).apply {
            val characters = listOf(
                "Сирена" to "${Qwen3TtsModelCatalog.MODEL_ID}-sirena",
                "Леон" to Qwen3TtsModelCatalog.MODEL_ID,
                "Амелия" to "${Qwen3TtsModelCatalog.MODEL_ID}-amelia"
            )
            adapter = ArrayAdapter(
                this@QwenBufferedStudioActivity,
                android.R.layout.simple_spinner_dropdown_item,
                characters.map { it.first }
            )
            setSelection(0)
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                override fun onItemSelected(
                    parent: android.widget.AdapterView<*>?,
                    view: View?,
                    position: Int,
                    id: Long
                ) {
                    selectedModelId = characters[position].second
                    if (::synthesizeButton.isInitialized) {
                        synthesizeButton.isEnabled =
                            registry.get(selectedModelId)?.installState == VoiceModelInstallState.READY
                    }
                }
            }
        }
        val editorLabel = TextView(this).apply {
            text = "ТЕКСТ ДЛЯ СИНТЕЗА"
            textSize = 12f
            setTextColor(Color.rgb(160, 174, 192))
            setPadding(0, dp(8), 0, dp(8))
        }

        textInput = EditText(this).apply {
            hint = "Вставь сюда текст любой длины…"
            textSize = 16f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            isSingleLine = false
            setHorizontallyScrolling(false)
            minLines = 12
            maxLines = Int.MAX_VALUE
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setBackgroundColor(Color.rgb(27, 31, 39))
        }
        statusText = TextView(this).apply {
            text = "Проверяю локальную модель…"
            textSize = 14f
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(14), 0, dp(8))
        }
        progressBar = ProgressBar(this).apply {
            isIndeterminate = true
            visibility = View.GONE
        }
        synthesizeButton = Button(this).apply {
            text = "СИНТЕЗИРОВАТЬ В MP3"
            isEnabled = false
            setOnClickListener { startBufferedSynthesis() }
        }
        cancelButton = Button(this).apply {
            text = "ОТМЕНИТЬ СИНТЕЗ"
            visibility = View.GONE
            setOnClickListener {
                activeCancellation?.set(true)
                runtime.cancelCurrent()
                statusText.text = "Отменяю синтез…"
                isEnabled = false
            }
        }

        root.addView(heading)
        root.addView(subtitle)
        root.addView(characterLabel)
        root.addView(characterSpinner)
        root.addView(editorLabel)
        root.addView(textInput)
        root.addView(statusText)
        root.addView(progressBar)
        root.addView(synthesizeButton)
        root.addView(cancelButton)

        modelPanel = QwenModelDownloadPanel(
            context = this,
            modelRoot = File(filesDir, "voice-models"),
            registry = registry,
            onModelInstalled = { onModelReady() }
        )
        root.addView(
            modelPanel.view,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(18) }
        )

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(root)
        }
        setContentView(scroll)
    }

    private fun onModelReady() {
        if (destroyed) return
        synthesizeButton.isEnabled =
            registry.get(selectedModelId)?.installState == VoiceModelInstallState.READY
        statusText.text = "Модель установлена на устройстве. Синтез выполняется целиком в памяти."
    }

    private fun startBufferedSynthesis() {
        val text = textInput.text?.toString().orEmpty()
        if (text.isBlank()) {
            statusText.text = "Сначала вставь текст для синтеза."
            return
        }
        val model = registry.get(selectedModelId)
        if (model == null || model.installState != VoiceModelInstallState.READY) {
            statusText.text = "Сначала установи модель Qwen3-TTS."
            return
        }

        val cancellation = AtomicBoolean(false)
        activeCancellation = cancellation
        synthesizeButton.isEnabled = false
        cancelButton.visibility = View.VISIBLE
        cancelButton.isEnabled = true
        progressBar.visibility = View.VISIBLE
        statusText.text = "Синтезирую весь текст одним буфером. Потокового воспроизведения нет."

        worker.execute {
            var temporaryMp3: File? = null
            try {
                runtime.prepare(model)
                val codePoints = text.codePointCount(0, text.length).toLong()
                val tokenBudget = (codePoints * 4L + 128L)
                    .coerceAtLeast(2048L)
                    .coerceAtMost(Int.MAX_VALUE.toLong())
                    .toInt()
                val signal = object : VoiceCancellationSignal {
                    override fun isCancelled(): Boolean = cancellation.get()
                }
                val audio = runtime.synthesizeBuffered(
                    text = text,
                    cancellation = signal,
                    sampling = QwenSamplingParameters(maxNewTokens = tokenBudget)
                )
                check(!cancellation.get()) { "Synthesis cancelled" }

                val encodedFile = File(cacheDir, "qwen-buffered-${System.currentTimeMillis()}.mp3")
                temporaryMp3 = encodedFile
                QwenMp3Encoder.encode(audio.samples, encodedFile, 64)
                check(!cancellation.get()) { "Synthesis cancelled" }
                val savedLocation = saveToDownloads(encodedFile)
                val durationSeconds = audio.samples.size.toDouble() / audio.sampleRate.toDouble()
                val encodedMegabytes = encodedFile.length() / (1024.0 * 1024.0)

                mainHandler.post {
                    if (!destroyed) {
                        statusText.text = String.format(
                            java.util.Locale.US,
                            "Готово: %.1f сек · %.1f МБ\nСохранено в Downloads / BRAT Qwen Studio\n%s",
                            durationSeconds,
                            encodedMegabytes,
                            savedLocation
                        )
                    }
                }
            } catch (error: Throwable) {
                val cancelled = cancellation.get()
                mainHandler.post {
                    if (!destroyed) {
                        statusText.text = if (cancelled) {
                            "Синтез отменён."
                        } else {
                            "Ошибка: ${error.message ?: error.javaClass.simpleName}"
                        }
                    }
                }
            } finally {
                temporaryMp3?.let { runCatching { it.delete() } }
                activeCancellation = null
                mainHandler.post {
                    if (!destroyed) {
                        synthesizeButton.isEnabled =
                            registry.get(selectedModelId)?.installState ==
                                VoiceModelInstallState.READY
                        cancelButton.visibility = View.GONE
                        cancelButton.isEnabled = true
                        progressBar.visibility = View.GONE
                    }
                }
            }
        }
    }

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
            put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                "${Environment.DIRECTORY_DOWNLOADS}/BRAT Qwen Studio"
            )
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("Android could not create the MP3 in Downloads")
        try {
            val output = contentResolver.openOutputStream(uri, "w")
                ?: error("Android could not open the MP3 output stream")
            output.use { stream -> source.inputStream().use { it.copyTo(stream) } }
            val ready = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            contentResolver.update(uri, ready, null, null)
            return uri.toString()
        } catch (error: Throwable) {
            contentResolver.delete(uri, null, null)
            throw error
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        destroyed = true
        activeCancellation?.set(true)
        runtime.cancelCurrent()
        modelPanel.close()
        worker.execute { runCatching { runtime.release() } }
        worker.shutdown()
        super.onDestroy()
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
