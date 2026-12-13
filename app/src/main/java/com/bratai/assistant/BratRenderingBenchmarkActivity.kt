package com.bratai.assistant

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.bratai.assistant.graphics.benchmark.BenchmarkCapabilityProbe
import com.bratai.assistant.graphics.benchmark.BenchmarkConfig
import com.bratai.assistant.graphics.benchmark.BenchmarkJsonEncoder
import com.bratai.assistant.graphics.benchmark.BenchmarkRunner
import com.bratai.assistant.graphics.benchmark.BenchmarkScenario
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.sin

/**
 * Isolated engineering screen for BRAT Rendering Benchmark.
 * This Activity does not initialize or mutate the production ORB runtime.
 */
class BratRenderingBenchmarkActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "BRAT-Benchmark").apply { isDaemon = true }
    }
    private lateinit var report: TextView
    private lateinit var runButton: Button
    private var latestReport: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(5, 9, 20)
        window.navigationBarColor = Color.rgb(5, 9, 20)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 20, 24, 24)
            setBackgroundColor(Color.rgb(5, 9, 20))
        }
        val title = TextView(this).apply {
            text = "BRAT RENDERING BENCHMARK"
            textSize = 18f
            setTextColor(Color.rgb(120, 225, 245))
            gravity = Gravity.CENTER_VERTICAL
        }
        val subtitle = TextView(this).apply {
            text = "DEVICE CAPABILITIES • CPU BASELINE • EXPERIMENTAL BACKENDS"
            textSize = 10f
            setTextColor(Color.rgb(150, 175, 195))
            setPadding(0, 8, 0, 18)
        }
        runButton = Button(this).apply {
            text = "RUN CAPABILITY PROBE + CPU BASELINE"
            setOnClickListener { runBenchmark() }
        }
        val copyButton = Button(this).apply {
            text = "COPY REPORT"
            setOnClickListener {
                if (latestReport.isNotBlank()) {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("BRAT Benchmark report", latestReport))
                    appendStatus("\nReport copied to clipboard.")
                }
            }
        }
        report = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.rgb(205, 220, 232))
            setTextIsSelectable(true)
            setPadding(0, 16, 0, 24)
        }
        root.addView(title)
        root.addView(subtitle)
        root.addView(runButton)
        root.addView(copyButton)
        val scroll = ScrollView(this).apply { addView(report) }
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        setContentView(root)
        report.text = "Ready. Run the capability probe to inspect the actual device EGL/GLES context, Android Vulkan feature declarations, thermal status, and a repeatable CPU workload."
        runBenchmark()
    }

    private fun runBenchmark() {
        runButton.isEnabled = false
        report.text = "Inspecting graphics capabilities and running CPU baseline…"
        worker.execute {
            val capability = BenchmarkCapabilityProbe.inspect(this)
            val vertexCount = 24_513
            val positions = FloatArray(vertexCount * 3)
            val runner = BenchmarkRunner()
            val result = runner.run(
                BenchmarkConfig(
                    scenarioId = "cpu.surface-transform.${vertexCount}-vertices.v1",
                    warmupMillis = 500,
                    measurementMillis = 1_000,
                    repetitions = 3,
                    maxSamplesPerRepetition = 20_000
                ),
                BenchmarkScenario { iteration ->
                    val phase = iteration.toFloat() * 0.0007f
                    var index = 0
                    while (index < positions.size) {
                        val value = sin(index.toFloat() * 0.001f + phase)
                        positions[index] = value
                        positions[index + 1] = value * 0.5f
                        positions[index + 2] = -value
                        index += 3
                    }
                }
            )
            val enrichedResult = result.copy(notes = listOf(
                "device=${capability.manufacturer} ${capability.model} (${capability.device})",
                "android=${capability.androidRelease}; sdk=${capability.sdkInt}",
                "gles=${capability.gles.version}; renderer=${capability.gles.renderer}",
                "glesComputeDeclared=${capability.gles.supportsComputeShaders}",
                "vulkanVersion=${capability.vulkan.decodedVersion}",
                "vulkanComputeFeatureDeclared=${capability.vulkan.computeFeaturePresent}",
                "thermal=${capability.thermal.statusLabel}",
                "CPU workload only; GPU execution time was not measured."
            ))
            val json = BenchmarkJsonEncoder.encode(enrichedResult)
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val outputDirectory = File(filesDir, "benchmarks").apply { mkdirs() }
            val outputFile = File(outputDirectory, "brat-benchmark-$stamp.json")
            outputFile.writeText(json)
            val text = buildString {
                appendLine("DEVICE")
                appendLine("${capability.manufacturer} ${capability.model} (${capability.device})")
                appendLine("Android ${capability.androidRelease} / API ${capability.sdkInt}")
                appendLine("ABIs: ${capability.supportedAbis.joinToString()}")
                appendLine()
                appendLine("OPENGL ES")
                val gl = capability.gles
                appendLine("Available: ${gl.available}")
                appendLine("Version: ${gl.version ?: "unavailable"} (${gl.major ?: "?"}.${gl.minor ?: "?"})")
                appendLine("GPU: ${gl.renderer ?: "unavailable"}")
                appendLine("Vendor: ${gl.vendor ?: "unavailable"}")
                appendLine("Compute shaders: ${gl.supportsComputeShaders}")
                gl.error?.let { appendLine("Error: $it") }
                appendLine()
                appendLine("VULKAN DECLARATION")
                appendLine("Feature present: ${capability.vulkan.featurePresent}")
                appendLine("Hardware level: ${capability.vulkan.hardwareLevel ?: "unavailable"}")
                appendLine("Version: ${capability.vulkan.decodedVersion ?: "unavailable"}")
                appendLine("Compute feature declared: ${capability.vulkan.computeFeaturePresent}")
                appendLine("Compute feature level: ${capability.vulkan.computeFeatureLevel ?: "unavailable"}")
                appendLine(capability.vulkan.note)
                appendLine()
                appendLine("THERMAL")
                appendLine("Status: ${capability.thermal.statusLabel} (${capability.thermal.status ?: "unavailable"})")
                appendLine()
                appendLine("CPU BASELINE")
                result.repetitions.forEach { repetition ->
                    val stats = repetition.statistics
                    appendLine("Run ${repetition.index + 1}: n=${stats.sampleCount}, median=${stats.medianNanos / 1_000.0} µs, p95=${stats.p95Nanos / 1_000.0} µs, p99=${stats.p99Nanos / 1_000.0} µs")
                }
                appendLine()
                appendLine("JSON: ${outputFile.absolutePath}")
                appendLine("GPU execution time is NOT measured by this CPU baseline.")
            }
            runOnUiThread {
                latestReport = text + "\n\n" + json
                report.text = text
                runButton.isEnabled = true
            }
        }
    }

    private fun appendStatus(message: String) {
        report.append(message)
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }
}
