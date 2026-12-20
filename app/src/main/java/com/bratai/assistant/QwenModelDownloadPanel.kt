package com.bratai.assistant

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * On-device Qwen model installer used by the assistant's active speech path.
 */
class QwenModelDownloadPanel(
    context: Context,
    private val modelRoot: File,
    private val registry: VoiceModelRegistry = Qwen3TtsModelCatalog.createRegistry(),
    private val onModelInstalled: () -> Unit = {}
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val cancelled = AtomicBoolean(false)

    private val installer = VoiceModelFilesInstaller(
        registry = registry,
        storage = FileVoiceModelResourceStorage(modelRoot),
        transport = HttpUrlConnectionVoiceModelDownloadTransport()
    )

    private val statusText = TextView(context)
    private val detailText = TextView(context)
    private val progressBar = ProgressBar(
        context,
        null,
        android.R.attr.progressBarStyleHorizontal
    )
    private val downloadButton = Button(context)
    private val cancelButton = Button(context)

    val view: View = buildView(context)

    init {
        showChecking()
        executor.execute {
            val installed = runCatching {
                Qwen3TtsModelCatalog.restoreInstalledModel(modelRoot, registry)
            }.getOrDefault(false)
            appContextMain {
                if (installed) {
                    showInstalled()
                    onModelInstalled()
                } else {
                    showNotInstalled()
                }
            }
        }
    }

    private fun buildView(context: Context): View {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 18, 18, 18)
            setBackgroundColor(Color.rgb(29, 29, 29))
        }

        val sectionTitle = TextView(context).apply {
            text = "ЛОКАЛЬНЫЙ ГОЛОСОВОЙ ДВИЖОК"
            textSize = 12f
            setTextColor(Color.LTGRAY)
        }
        val modelTitle = TextView(context).apply {
            text = "Qwen3-TTS · 0.6B CustomVoice"
            textSize = 19f
            setTextColor(Color.WHITE)
            setPadding(0, 8, 0, 4)
        }
        val modelInfo = TextView(context).apply {
            text = "Pure C · Safetensors · около 2,5 ГБ · Русский"
            textSize = 14f
            setTextColor(Color.LTGRAY)
        }

        statusText.apply {
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(0, 16, 0, 4)
        }
        detailText.apply {
            textSize = 12f
            setTextColor(Color.LTGRAY)
        }
        progressBar.max = 1000
        progressBar.progress = 0
        progressBar.visibility = View.GONE

        downloadButton.text = "Скачать модель"
        downloadButton.isEnabled = false
        downloadButton.setOnClickListener { startInstall() }

        cancelButton.text = "Отменить"
        cancelButton.visibility = View.GONE
        cancelButton.setOnClickListener {
            cancelled.set(true)
            cancelButton.isEnabled = false
            statusText.text = "Отменяю загрузку…"
        }

        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                downloadButton,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            addView(
                cancelButton,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }

        panel.addView(sectionTitle)
        panel.addView(modelTitle)
        panel.addView(modelInfo)
        panel.addView(statusText)
        panel.addView(detailText)
        panel.addView(progressBar)
        panel.addView(actions)
        return panel
    }

    private fun startInstall() {
        if (!downloadButton.isEnabled) return
        cancelled.set(false)
        downloadButton.isEnabled = false
        cancelButton.isEnabled = true
        cancelButton.visibility = View.VISIBLE
        progressBar.visibility = View.VISIBLE
        progressBar.isIndeterminate = true
        progressBar.progress = 0
        statusText.text = "Подготовка загрузки…"
        detailText.text = "11 файлов · проверка SHA-256 весов · закреплённая ревизия"

        executor.execute {
            try {
                installer.install(
                    modelPackage = Qwen3TtsModelCatalog.packageDefinition,
                    isCancelled = { cancelled.get() },
                    listener = VoiceModelInstallListener { progress ->
                        appContextMain { renderProgress(progress) }
                    }
                )
                check(Qwen3TtsModelCatalog.restoreInstalledModel(modelRoot, registry)) {
                    "Installed Qwen model could not be restored into the active voice registry"
                }
                appContextMain {
                    showInstalled()
                    onModelInstalled()
                }
            } catch (error: Throwable) {
                val wasCancelled = cancelled.get()
                appContextMain {
                    progressBar.isIndeterminate = false
                    progressBar.visibility = View.GONE
                    cancelButton.visibility = View.GONE
                    cancelButton.isEnabled = true
                    downloadButton.isEnabled = true
                    downloadButton.text = "Повторить загрузку"
                    statusText.text = if (wasCancelled) {
                        "Загрузка отменена"
                    } else {
                        "Не удалось установить модель"
                    }
                    detailText.text = error.message ?: "Неизвестная ошибка"
                }
            }
        }
    }

    private fun renderProgress(progress: VoiceModelInstallProgress) {
        when (progress.state) {
            VoiceModelInstallState.DOWNLOADING -> {
                statusText.text = "Загружаю модель…"
                detailText.text = buildString {
                    progress.detail?.let { append(it).append(" · ") }
                    append(formatBytes(progress.downloadedBytes))
                    progress.totalBytes?.let { total ->
                        append(" / ").append(formatBytes(total))
                    }
                }
                val total = progress.totalBytes
                if (total != null && total > 0L) {
                    progressBar.isIndeterminate = false
                    progressBar.progress =
                        ((progress.downloadedBytes.coerceAtMost(total) * 1000L) / total).toInt()
                } else {
                    progressBar.isIndeterminate = true
                }
            }
            VoiceModelInstallState.VERIFYING -> {
                statusText.text = "Проверяю контрольные суммы…"
                detailText.text = "SHA-256 для двух больших файлов весов"
                progressBar.isIndeterminate = true
            }
            VoiceModelInstallState.INSTALLING -> {
                statusText.text = "Устанавливаю модель…"
                detailText.text = "Подготавливаю файлы для локального движка"
                progressBar.isIndeterminate = true
            }
            VoiceModelInstallState.READY -> showInstalled()
            VoiceModelInstallState.FAILED -> {
                statusText.text = "Ошибка установки"
                detailText.text = progress.detail.orEmpty()
            }
            VoiceModelInstallState.CANCELLED -> {
                statusText.text = "Загрузка отменена"
                detailText.text = ""
            }
            VoiceModelInstallState.NOT_INSTALLED -> showNotInstalled()
        }
    }

    private fun showChecking() {
        statusText.text = "Проверяю наличие модели…"
        detailText.text = " "
        downloadButton.isEnabled = false
    }

    private fun showNotInstalled() {
        statusText.text = "Модель не установлена"
        detailText.text = "Для установки потребуется около 2,5 ГБ трафика и места."
        progressBar.visibility = View.GONE
        cancelButton.visibility = View.GONE
        downloadButton.text = "Скачать модель"
        downloadButton.isEnabled = true
    }

    private fun showInstalled() {
        statusText.text = "Модель установлена"
        detailText.text = "Все 11 файлов пакета найдены. SHA-256 двух весовых файлов проверены при установке; движок пока не загружен в память."
        progressBar.isIndeterminate = false
        progressBar.progress = 1000
        progressBar.visibility = View.VISIBLE
        cancelButton.visibility = View.GONE
        downloadButton.text = "Модель установлена"
        downloadButton.isEnabled = false
    }

    private fun formatBytes(bytes: Long): String =
        String.format(java.util.Locale.US, "%.1f МБ", bytes / (1024.0 * 1024.0))

    private fun appContextMain(action: () -> Unit) {
        mainHandler.post { action() }
    }

    fun close() {
        cancelled.set(true)
        executor.shutdownNow()
    }
}
