package com.bratai.assistant.graphics.benchmark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BenchmarkRunnerTest {
    @Test
    fun runCollectsSamplesAndCalculatesPercentiles() {
        var ticks = 0L
        val runner = BenchmarkRunner(
            clock = BenchmarkClock { ticks += 1_000_000L; ticks },
            epochMillis = { 1234L }
        )
        val result = runner.run(
            BenchmarkConfig(
                scenarioId = "test.deterministic",
                warmupMillis = 1,
                measurementMillis = 4,
                repetitions = 2,
                maxSamplesPerRepetition = 20
            ),
            BenchmarkScenario { }
        )

        assertEquals(1, result.schemaVersion)
        assertEquals("test.deterministic", result.scenarioId)
        assertEquals(1234L, result.startedAtEpochMillis)
        assertEquals(2, result.repetitions.size)
        result.repetitions.forEach { repetition ->
            assertTrue(repetition.samplesNanos.isNotEmpty())
            assertEquals(repetition.samplesNanos.size, repetition.statistics.sampleCount)
            assertTrue(repetition.statistics.minNanos <= repetition.statistics.medianNanos)
            assertTrue(repetition.statistics.medianNanos <= repetition.statistics.p99Nanos)
            assertTrue(repetition.statistics.p99Nanos <= repetition.statistics.maxNanos)
        }
    }

    @Test
    fun jsonEncoderEscapesStringsAndIncludesRawSamples() {
        var ticks = 0L
        val result = BenchmarkRunner(
            clock = BenchmarkClock { ticks += 1_000_000L; ticks },
            epochMillis = { 42L }
        ).run(
            BenchmarkConfig(
                scenarioId = "quotes\"and\nnewlines",
                warmupMillis = 0,
                measurementMillis = 2,
                repetitions = 1,
                maxSamplesPerRepetition = 5
            ),
            BenchmarkScenario { }
        )

        val json = BenchmarkJsonEncoder.encode(result)
        assertTrue(json.contains("quotes\\\"and\\nnewlines"))
        assertTrue(json.contains("\"samplesNanos\""))
        assertTrue(json.contains("\"p95Nanos\""))
    }
}
