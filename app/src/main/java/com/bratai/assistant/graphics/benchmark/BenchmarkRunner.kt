package com.bratai.assistant.graphics.benchmark

import kotlin.math.ceil

fun interface BenchmarkClock {
    fun nanoTime(): Long
}

class BenchmarkRunner(
    private val clock: BenchmarkClock = BenchmarkClock(System::nanoTime),
    private val epochMillis: () -> Long = System::currentTimeMillis
) {
    fun run(
        config: BenchmarkConfig,
        scenario: BenchmarkScenario
    ): BenchmarkRunResult {
        val startedAt = epochMillis()
        var globalIteration = 0L
        val repetitions = ArrayList<BenchmarkRepetition>(config.repetitions)

        repeat(config.repetitions) { repetitionIndex ->
            val warmupStart = clock.nanoTime()
            val warmupDuration = config.warmupMillis * NANOS_PER_MILLI
            while (clock.nanoTime() - warmupStart < warmupDuration) {
                scenario.execute(globalIteration++)
            }

            val samples = ArrayList<Long>()
            val measurementStart = clock.nanoTime()
            val measurementDuration = config.measurementMillis * NANOS_PER_MILLI
            while (
                clock.nanoTime() - measurementStart < measurementDuration &&
                samples.size < config.maxSamplesPerRepetition
            ) {
                val sampleStart = clock.nanoTime()
                scenario.execute(globalIteration++)
                val sampleEnd = clock.nanoTime()
                samples += (sampleEnd - sampleStart).coerceAtLeast(0L)
            }
            val elapsed = (clock.nanoTime() - measurementStart).coerceAtLeast(0L)
            require(samples.isNotEmpty()) {
                "Benchmark clock did not advance or scenario produced no measured samples"
            }
            repetitions += BenchmarkRepetition(
                index = repetitionIndex,
                elapsedNanos = elapsed,
                samplesNanos = samples.toList(),
                statistics = statistics(samples)
            )
        }

        return BenchmarkRunResult(
            schemaVersion = 1,
            scenarioId = config.scenarioId,
            startedAtEpochMillis = startedAt,
            config = config,
            repetitions = repetitions
        )
    }

    private fun statistics(samples: List<Long>): BenchmarkStatistics {
        val sorted = samples.sorted()
        fun percentile(percent: Double): Long {
            val position = (sorted.size - 1) * percent
            val lower = position.toInt()
            val upper = ceil(position).toInt()
            if (lower == upper) return sorted[lower]
            val fraction = position - lower
            return (sorted[lower] * (1.0 - fraction) + sorted[upper] * fraction).toLong()
        }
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

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000L
    }
}
