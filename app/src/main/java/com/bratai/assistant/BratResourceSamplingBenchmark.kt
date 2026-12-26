package com.bratai.assistant

/**
 * Explicit diagnostic benchmark for resource sampling.
 *
 * This performs a finite burst of synchronous samples and must only be called
 * from a background diagnostic worker. It is never scheduled automatically.
 */
class BratResourceSamplingBenchmark(
    private val snapshotProvider: BratResourceSnapshotProvider,
    private val clockNanos: () -> Long = System::nanoTime
) {
    fun run(warmupCount: Int = 3, sampleCount: Int = 25): BratResourceSamplingReport {
        require(warmupCount >= 0)
        require(sampleCount > 0)

        var warmupFailures = 0
        repeat(warmupCount) {
            try {
                snapshotProvider.captureSnapshot()
            } catch (_: Exception) {
                warmupFailures++
            }
        }

        val wallClockDurations = ArrayList<Long>(sampleCount)
        val reportedDurations = ArrayList<Long>(sampleCount)
        val snapshots = ArrayList<BratResourceSnapshot>(sampleCount)
        var failedSamples = 0

        repeat(sampleCount) {
            val startedAt = clockNanos()
            val snapshot = try {
                snapshotProvider.captureSnapshot()
            } catch (_: Exception) {
                failedSamples++
                null
            }
            val elapsed = (clockNanos() - startedAt).coerceAtLeast(0L)

            if (snapshot != null) {
                snapshots += snapshot
                wallClockDurations += elapsed
                snapshot.captureDurationNanos?.let(reportedDurations::add)
            }
        }

        return BratResourceSamplingReport(
            requestedSamples = sampleCount,
            successfulSamples = snapshots.size,
            failedSamples = failedSamples,
            warmupFailures = warmupFailures,
            wallClockDuration = BratDurationStatistics.from(wallClockDurations),
            reportedCaptureDuration = BratDurationStatistics.from(reportedDurations),
            processPssDeltaBytes = delta(
                snapshots.firstOrNull()?.processPssBytes,
                snapshots.lastOrNull()?.processPssBytes
            ),
            nativeHeapDeltaBytes = delta(
                snapshots.firstOrNull()?.nativeHeapAllocatedBytes,
                snapshots.lastOrNull()?.nativeHeapAllocatedBytes
            ),
            javaHeapDeltaBytes = delta(
                snapshots.firstOrNull()?.javaHeapUsedBytes,
                snapshots.lastOrNull()?.javaHeapUsedBytes
            )
        )
    }

    private fun delta(first: Long?, last: Long?): Long? {
        if (first == null || last == null) return null
        return runCatching { Math.subtractExact(last, first) }.getOrNull()
    }
}

data class BratDurationStatistics(
    val minimumNanos: Long,
    val medianNanos: Long,
    val p95Nanos: Long,
    val maximumNanos: Long,
    val meanNanos: Double
) {
    companion object {
        fun from(values: List<Long>): BratDurationStatistics? {
            if (values.isEmpty()) return null
            val sorted = values.sorted()
            fun percentile(fraction: Double): Long {
                val index = kotlin.math.ceil(fraction * sorted.size)
                    .toInt()
                    .coerceAtLeast(1) - 1
                return sorted[index.coerceAtMost(sorted.lastIndex)]
            }

            return BratDurationStatistics(
                minimumNanos = sorted.first(),
                medianNanos = percentile(0.50),
                p95Nanos = percentile(0.95),
                maximumNanos = sorted.last(),
                meanNanos = sorted.average()
            )
        }
    }
}

data class BratResourceSamplingReport(
    val requestedSamples: Int,
    val successfulSamples: Int,
    val failedSamples: Int,
    val warmupFailures: Int,
    val wallClockDuration: BratDurationStatistics?,
    val reportedCaptureDuration: BratDurationStatistics?,
    /** Last successful observation minus first successful observation. */
    val processPssDeltaBytes: Long?,
    val nativeHeapDeltaBytes: Long?,
    val javaHeapDeltaBytes: Long?
)
