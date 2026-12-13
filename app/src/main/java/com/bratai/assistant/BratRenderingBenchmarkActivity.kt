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
import com.bratai.assistant.graphics.benchmark.BenchmarkRunResult
import com.bratai.assistant.graphics.benchmark.BenchmarkRunner
import com.bratai.assistant.graphics.benchmark.BenchmarkScenario
import com.bratai.assistant.graphics.benchmark.GlesComputeBenchmark
import com.bratai.assistant.graphics.benchmark.VulkanNativeProbe
import com.bratai.assistant.graphics.benchmark.VulkanComputeBenchmark
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.sin

/** Isolated engineering screen. It does not initialize or mutate the ORB runtime. */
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
            text = "CPU REFERENCE • GLES 3.1 COMPUTE • VULKAN COMPUTE"
            textSize = 10f
            setTextColor(Color.rgb(150, 175, 195))
            setPadding(0, 8, 0, 18)
        }
        runButton = Button(this).apply {
            text = "RUN ALL BACKEND COMPARISON"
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
        root.addView(ScrollView(this).apply { addView(report) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        report.text = "Ready. The test compares the same 24,513-value transform on CPU, GLES 3.1 compute and Vulkan compute. GPU backend timings include command submission and completion waits; they are not presented as GPU-only timers."
        runBenchmark()
    }

    private fun runBenchmark() {
        runButton.isEnabled = false
        report.text = "Inspecting device and running CPU, GLES and Vulkan compute workloads…"
        worker.execute {
            val capability = BenchmarkCapabilityProbe.inspect(this)
            val valueCount = 24_513
            val values = FloatArray(valueCount) { index -> (index % 97) / 97.0f }
            val cpuConfig = BenchmarkConfig(
                scenarioId = "cpu.compute.sin-transform.$valueCount-values.v1",
                warmupMillis = 500,
                measurementMillis = 1_000,
                repetitions = 3,
                maxSamplesPerRepetition = 20_000
            )
            val cpuResult = BenchmarkRunner().run(cpuConfig, BenchmarkScenario { iteration ->
                val phase = (iteration % 1000L).toFloat() * 0.0001f
                for (index in values.indices) {
                    var value = values[index]
                    repeat(32) { value = sin(value * 1.001f + phase) * 0.999f }
                    values[index] = value
                }
            })
            val glesResult = GlesComputeBenchmark.run(
                vertexCount = valueCount,
                warmupMillis = 500,
                measurementMillis = 1_000,
                repetitions = 3
            )
            val vulkanNativeReport = VulkanNativeProbe.inspect()
            val vulkanComputeResult = VulkanComputeBenchmark.run(this, valueCount)
            val deviceNotes = listOf(
                "device=${capability.manufacturer} ${capability.model} (${capability.device})",
                "android=${capability.androidRelease}; sdk=${capability.sdkInt}",
                "gles=${capability.gles.version}; renderer=${capability.gles.renderer}",
                "thermal=${capability.thermal.statusLabel}"
            )
            val cpuJson = BenchmarkJsonEncoder.encode(cpuResult.copy(
                notes = deviceNotes + "CPU: 32 sine iterations per value; ${valueCount} values."
            ))
            val glesJson = if (glesResult.available) {
                BenchmarkJsonEncoder.encode(BenchmarkRunResult(
                    schemaVersion = 1,
                    scenarioId = "gles31.compute.sin-transform.$valueCount-values.v1",
                    startedAtEpochMillis = System.currentTimeMillis(),
                    config = BenchmarkConfig(
                        scenarioId = "gles31.compute.sin-transform.$valueCount-values.v1",
                        warmupMillis = 500,
                        measurementMillis = 1_000,
                        repetitions = 3,
                        maxSamplesPerRepetition = 20_000
                    ),
                    repetitions = glesResult.repetitions,
                    instrumentation = "GLES31 dispatch + memory barrier + glFinish wall time",
                    notes = deviceNotes + listOf(
                        "validationPassed=${glesResult.validationPassed}",
                        "validationValue=${glesResult.validationValue}",
                        "GPU-only execution time is not claimed."
                    )
                ))
            } else {
                "{\"available\":false,\"diagnostic\":\"GLES compute backend unavailable; inspect report text.\"}"
            }
            val vulkanComputeJson = JSONObject()
                .put("available", vulkanComputeResult.available)
                .put("valueCount", vulkanComputeResult.valueCount)
                .put("validationValue", vulkanComputeResult.validationValue)
                .put("diagnostic", vulkanComputeResult.diagnostic)
                .put("instrumentation", "Vulkan queue submit + fence wait wall time")
                .put("repetitions", JSONArray().apply {
                    vulkanComputeResult.repetitions.forEach { repetition ->
                        put(JSONObject()
                            .put("index", repetition.index)
                            .put("statistics", JSONObject()
                                .put("sampleCount", repetition.statistics.sampleCount)
                                .put("medianNanos", repetition.statistics.medianNanos)
                                .put("p95Nanos", repetition.statistics.p95Nanos)
                                .put("p99Nanos", repetition.statistics.p99Nanos))
                            .put("samplesNanos", JSONArray(repetition.samplesNanos)))
                    }
                }).toString()
            val combinedJson = "{\n  \"cpuBaseline\": $cpuJson,\n  \"glesCompute\": $glesJson,\n  \"vulkanNative\": $vulkanNativeReport,\n  \"vulkanCompute\": $vulkanComputeJson\n}\n"
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val outputDirectory = File(filesDir, "benchmarks").apply { mkdirs() }
            val outputFile = File(outputDirectory, "brat-benchmark-$stamp.json")
            outputFile.writeText(combinedJson)

            val text = buildString {
                appendLine("DEVICE")
                appendLine("${capability.manufacturer} ${capability.model} (${capability.device})")
                appendLine("Android ${capability.androidRelease} / API ${capability.sdkInt}")
                appendLine("ABIs: ${capability.supportedAbis.joinToString()}")
                appendLine()
                appendLine("OPENGL ES")
                appendLine("Available: ${capability.gles.available}")
                appendLine("Version: ${capability.gles.version ?: "unavailable"}")
                appendLine("GPU: ${capability.gles.renderer ?: "unavailable"}")
                appendLine("Compute shaders: ${capability.gles.supportsComputeShaders}")
                capability.gles.error?.let { appendLine("Probe error: $it") }
                appendLine()
                appendLine("VULKAN DECLARATION")
                appendLine("Feature present: ${capability.vulkan.featurePresent}")
                appendLine("Version: ${capability.vulkan.decodedVersion ?: "unavailable"}")
                appendLine("Compute feature declared: ${capability.vulkan.computeFeaturePresent}")
                appendLine(capability.vulkan.note)
                appendLine("Native Vulkan device/queue probe:")
                appendLine(vulkanNativeReport)
                appendLine()
                appendLine("CPU BASELINE — 32 sine iterations × $valueCount values")
                cpuResult.repetitions.forEach { repetition ->
                    val stats = repetition.statistics
                    appendLine("Run ${repetition.index + 1}: n=${stats.sampleCount}, median=${stats.medianNanos / 1_000.0} µs, p95=${stats.p95Nanos / 1_000.0} µs, p99=${stats.p99Nanos / 1_000.0} µs")
                }
                appendLine()
                appendLine("GLES 3.1 COMPUTE")
                appendLine("Available: ${glesResult.available}")
                appendLine("Renderer: ${glesResult.renderer ?: "unavailable"}")
                appendLine("Validation: ${glesResult.validationPassed} (${glesResult.validationValue ?: "n/a"})")
                glesResult.diagnostic?.let { appendLine("Diagnostic: $it") }
                glesResult.repetitions.forEach { repetition ->
                    val stats = repetition.statistics
                    appendLine("Run ${repetition.index + 1}: n=${stats.sampleCount}, dispatch+finish median=${stats.medianNanos / 1_000.0} µs, p95=${stats.p95Nanos / 1_000.0} µs")
                }
                appendLine()
                appendLine("VULKAN COMPUTE")
                appendLine("Available: ${vulkanComputeResult.available}")
                appendLine("Validation: ${vulkanComputeResult.validationValue ?: "n/a"}")
                vulkanComputeResult.diagnostic?.let { appendLine("Diagnostic: $it") }
                vulkanComputeResult.repetitions.forEach { repetition ->
                    val stats = repetition.statistics
                    appendLine("Run ${repetition.index + 1}: n=${stats.sampleCount}, submit+fence median=${stats.medianNanos / 1_000.0} µs, p95=${stats.p95Nanos / 1_000.0} µs")
                }
                appendLine()
                appendLine("GLES samples include glFinish wall time; Vulkan samples include queue submit + fence wait wall time. Neither is presented as GPU-only execution time.")
                appendLine("JSON: ${outputFile.absolutePath}")
            }
            runOnUiThread {
                latestReport = text + "\n\n" + combinedJson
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
