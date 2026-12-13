package com.bratai.assistant.graphics.benchmark

import android.content.Context

data class VulkanComputeRepetition(
    val index: Int,
    val samplesNanos: List<Long>,
    val statistics: BenchmarkStatistics
)

data class VulkanComputeResult(
    val available: Boolean,
    val valueCount: Int,
    val validationValue: Float? = null,
    val repetitions: List<VulkanComputeRepetition> = emptyList(),
    val diagnostic: String? = null
)

object VulkanComputeBenchmark {
    fun run(
        context: Context,
        valueCount: Int = 24_513,
        warmupIterations: Int = 60,
        samplesPerRepetition: Int = 120,
        repetitions: Int = 3
    ): VulkanComputeResult {
        require(valueCount > 0)
        return try {
            val shader = context.applicationContext.assets
                .open("shaders/compute_transform.comp.spv")
                .use { it.readBytes() }
            val raw = VulkanNativeProbe.nativeRunCompute(
                shaderSpirV = shader,
                valueCount = valueCount,
                warmupIterations = warmupIterations,
                samplesPerRepetition = samplesPerRepetition,
                repetitions = repetitions
            )
            val expectedSize = 1 + samplesPerRepetition * repetitions
            check(raw.size == expectedSize) {
                "Vulkan native benchmark returned ${raw.size} values; expected $expectedSize"
            }
            val validationValue = Float.fromBits(raw[0].toInt())
            check(validationValue.isFinite()) { "Vulkan output validation was not finite" }
            val resultRepetitions = (0 until repetitions).map { index ->
                val samples = raw
                    .copyOfRange(1 + index * samplesPerRepetition, 1 + (index + 1) * samplesPerRepetition)
                    .toList()
                VulkanComputeRepetition(
                    index = index,
                    samplesNanos = samples,
                    statistics = statistics(samples)
                )
            }
            VulkanComputeResult(
                available = true,
                valueCount = valueCount,
                validationValue = validationValue,
                repetitions = resultRepetitions
            )
        } catch (error: Throwable) {
            VulkanComputeResult(
                available = false,
                valueCount = valueCount,
                diagnostic = "${error.javaClass.simpleName}: ${error.message}"
            )
        }
    }

    private fun statistics(samples: List<Long>): BenchmarkStatistics {
        val sorted = samples.sorted()
        fun percentile(fraction: Double): Long = sorted[
            ((sorted.size - 1) * fraction).toInt()
        ]
        return BenchmarkStatistics(
            sampleCount = sorted.size,
            minNanos = sorted.first(),
            medianNanos = percentile(0.50),
            p90Nanos = percentile(0.90),
            p95Nanos = percentile(0.95),
            p99Nanos = percentile(0.99),
            maxNanos = sorted.last(),
            meanNanos = sorted.average()
        )
    }
}
