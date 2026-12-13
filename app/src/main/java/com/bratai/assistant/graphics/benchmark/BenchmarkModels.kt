package com.bratai.assistant.graphics.benchmark

data class BenchmarkConfig(
    val scenarioId: String,
    val warmupMillis: Long = 2_000L,
    val measurementMillis: Long = 5_000L,
    val repetitions: Int = 3,
    val maxSamplesPerRepetition: Int = 100_000
) {
    init {
        require(scenarioId.isNotBlank())
        require(warmupMillis >= 0L)
        require(measurementMillis > 0L)
        require(repetitions > 0)
        require(maxSamplesPerRepetition > 0)
    }
}

fun interface BenchmarkScenario {
    fun execute(iteration: Long)
}

data class BenchmarkStatistics(
    val sampleCount: Int,
    val minNanos: Long,
    val medianNanos: Long,
    val p90Nanos: Long,
    val p95Nanos: Long,
    val p99Nanos: Long,
    val maxNanos: Long,
    val meanNanos: Double
)

data class BenchmarkRepetition(
    val index: Int,
    val elapsedNanos: Long,
    val samplesNanos: List<Long>,
    val statistics: BenchmarkStatistics
)

data class BenchmarkRunResult(
    val schemaVersion: Int,
    val scenarioId: String,
    val startedAtEpochMillis: Long,
    val config: BenchmarkConfig,
    val repetitions: List<BenchmarkRepetition>,
    val instrumentation: String = "System.nanoTime",
    val notes: List<String> = emptyList()
)
