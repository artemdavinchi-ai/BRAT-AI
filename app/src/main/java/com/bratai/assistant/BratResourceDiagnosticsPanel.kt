package com.bratai.assistant

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * On-device diagnostic for the cost of BRAT resource telemetry.
 * The finite benchmark runs only after an explicit button press, off the UI thread.
 */
class BratResourceDiagnosticsPanel(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val running = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private val monitor = BratAndroidResourceMonitor(context.applicationContext)
    private val benchmark = BratResourceSamplingBenchmark(monitor)

    private val statusText = TextView(context)
    private val resultText = TextView(context)
    private val runButton = Button(context)
    private val copyButton = Button(context)
    @Volatile private var lastReport: BratResourceSamplingReport? = null

    val view: View = buildView()

    private fun buildView(): View {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 18, 18, 18)
            setBackgroundColor(Color.rgb(25, 32, 29))
        }
        panel.addView(TextView(context).apply {
            text = "BRAT RESOURCE DIAGNOSTICS"
            textSize = 12f
            setTextColor(Color.rgb(130, 220, 170))
        })
        panel.addView(TextView(context).apply {
            text = "Стоимость телеметрии · 3 прогрева + 25 замеров · без фонового опроса"
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(0, 6, 0, 10)
        })
        statusText.text = "Замер ещё не запускался."
        statusText.textSize = 13f
        statusText.setTextColor(Color.WHITE)
        panel.addView(statusText)

        resultText.text = "Нажми кнопку, чтобы измерить PSS, Java Heap, Native Heap и системную память."
        resultText.textSize = 12f
        resultText.typeface = android.graphics.Typeface.MONOSPACE
        resultText.setTextColor(Color.LTGRAY)
        resultText.setPadding(0, 10, 0, 10)
        panel.addView(resultText)

        runButton.text = "Запустить замер телеметрии"
        runButton.setOnClickListener { runBenchmark() }
        copyButton.text = "Скопировать результат"
        copyButton.isEnabled = false
        copyButton.setOnClickListener { copyReport() }
        panel.addView(runButton)
        panel.addView(copyButton)
        return panel
    }

    private fun runBenchmark() {
        if (closed.get() || !running.compareAndSet(false, true)) return
        runButton.isEnabled = false
        copyButton.isEnabled = false
        statusText.text = "Собираю 25 снимков…"
        resultText.text = "Не закрывай приложение до завершения замера."
        executor.execute {
            val report = runCatching { benchmark.run(warmupCount = 3, sampleCount = 25) }
            report.onSuccess { value ->
                lastReport = value
                onMain {
                    if (!closed.get()) {
                        statusText.text =
                            "Готово: ${value.successfulSamples}/${value.requestedSamples} успешных замеров, ошибок: ${value.failedSamples}."
                        resultText.text = formatReport(value)
                        copyButton.isEnabled = true
                    }
                }
            }.onFailure { error ->
                onMain {
                    if (!closed.get()) {
                        statusText.text = "Ошибка замера: ${error.message ?: error.javaClass.simpleName}"
                    }
                }
            }
            running.set(false)
            onMain {
                if (!closed.get()) runButton.isEnabled = true
            }
        }
    }

    private fun formatReport(report: BratResourceSamplingReport): String {
        val wall = report.wallClockDuration
        val internal = report.reportedCaptureDuration
        return buildString {
            appendLine("WALL-CLOCK: ${formatStats(wall)}")
            appendLine("MONITOR:    ${formatStats(internal)}")
            appendLine("PSS Δ:      ${formatDelta(report.processPssDeltaBytes)}")
            appendLine("NATIVE Δ:   ${formatDelta(report.nativeHeapDeltaBytes)}")
            appendLine("JAVA Δ:     ${formatDelta(report.javaHeapDeltaBytes)}")
            appendLine("WARMUP ERR: ${report.warmupFailures}")
            appendLine()
            append("Метрики — разница между первым и последним успешным снимком; это наблюдаемое изменение, не чистая оценка аллокаций мониторинга.")
        }
    }

    private fun formatStats(stats: BratDurationStatistics?): String {
        if (stats == null) return "нет данных"
        return "min ${formatMs(stats.minimumNanos)} · p50 ${formatMs(stats.medianNanos)} · " +
            "p95 ${formatMs(stats.p95Nanos)} · max ${formatMs(stats.maximumNanos)} · " +
            "avg ${formatMs(stats.meanNanos.toLong())}"
    }

    private fun formatDelta(bytes: Long?): String =
        bytes?.let { String.format(Locale.US, "%+.2f MiB", it / (1024.0 * 1024.0)) } ?: "нет данных"

    private fun formatMs(nanos: Long): String =
        String.format(Locale.US, "%.3f ms", nanos / 1_000_000.0)

    private fun copyReport() {
        val report = lastReport ?: return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("BRAT resource diagnostics", formatReport(report)))
        Toast.makeText(context, "Результат замера скопирован", Toast.LENGTH_SHORT).show()
    }

    private fun onMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action()
        else mainHandler.post(action)
    }

    fun close() {
        closed.set(true)
        executor.shutdownNow()
    }
}
