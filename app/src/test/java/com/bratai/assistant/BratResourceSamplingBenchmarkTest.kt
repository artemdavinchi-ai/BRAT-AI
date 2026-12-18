package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

class BratResourceSamplingBenchmarkTest {
    @Test
    fun reportsLatencyPercentilesAndObservedMemoryDeltas() {
        val counter = AtomicLong(0L)
        val provider = BratResourceSnapshotProvider {
            val sample = counter.incrementAndGet()
            BratResourceSnapshot(
                capturedAtEpochMs = sample,
                processPssBytes = sample * 100L,
                javaHeapUsedBytes = sample * 20L,
                nativeHeapAllocatedBytes = sample * 50L,
                captureDurationNanos = sample * 1_000L
            )
        }
        val clock = AtomicLong(0L)
        val benchmark = BratResourceSamplingBenchmark(provider) {
            clock.addAndGet(10L)
        }

        val report = benchmark.run(warmupCount = 1, sampleCount = 3)

        assertEquals(3, report.successfulSamples)
        assertEquals(0, report.failedSamples)
        assertEquals(0, report.warmupFailures)
        assertEquals(10L, report.wallClockDuration?.medianNanos)
        assertEquals(10L, report.wallClockDuration?.p95Nanos)
        assertEquals(3_000L, report.reportedCaptureDuration?.medianNanos)
        assertEquals(200L, report.processPssDeltaBytes)
        assertEquals(100L, report.nativeHeapDeltaBytes)
        assertEquals(40L, report.javaHeapDeltaBytes)
    }

    @Test
    fun reportsUnavailableLatencyWhenEverySampleFails() {
        val benchmark = BratResourceSamplingBenchmark(
            snapshotProvider = BratResourceSnapshotProvider {
                throw IllegalStateException("synthetic sampling failure")
            }
        )

        val report = benchmark.run(warmupCount = 2, sampleCount = 4)

        assertEquals(0, report.successfulSamples)
        assertEquals(4, report.failedSamples)
        assertEquals(2, report.warmupFailures)
        assertNull(report.wallClockDuration)
        assertNull(report.reportedCaptureDuration)
        assertNull(report.processPssDeltaBytes)
    }
}
