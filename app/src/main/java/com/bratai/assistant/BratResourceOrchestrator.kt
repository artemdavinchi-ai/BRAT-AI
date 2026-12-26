package com.bratai.assistant

import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns BRAT-local reservations. It does not execute tasks or maintain a wait
 * queue; callers must release a reservation on every terminal task path.
 */
class BratResourceOrchestrator(
    private val snapshotProvider: BratResourceSnapshotProvider,
    private val policy: BratResourcePolicy,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxSnapshotAgeMs: Long = DEFAULT_MAX_SNAPSHOT_AGE_MS
) {
    companion object {
        /** Provisional freshness bound; tune only from measured task-boundary latency. */
        const val DEFAULT_MAX_SNAPSHOT_AGE_MS = 2_000L
    }

    private val reservations = linkedMapOf<String, BratTaskReservation>()

    init {
        require(maxSnapshotAgeMs > 0L) { "Maximum snapshot age must be positive" }
    }

    fun reserve(request: BratTaskRequest): BratReservationResult {
        // Platform sampling (notably Debug.getPss()) can be comparatively
        // expensive. Never hold the reservation lock while calling Android.
        val snapshot = try {
            snapshotProvider.captureSnapshot()
        } catch (_: Exception) {
            return deferredUnknown("Resource snapshot could not be collected")
        }

        val now = clock().coerceAtLeast(0L)
        val snapshotTime = snapshot.capturedAtEpochMs
        val snapshotAge = if (snapshotTime > now) Long.MAX_VALUE else now - snapshotTime
        if (snapshotAge > maxSnapshotAgeMs) {
            return deferredUnknown(
                "Resource snapshot is stale: age=" + snapshotAge +
                    "ms, max=" + maxSnapshotAgeMs + "ms"
            )
        }

        return synchronized(this) {
            val decision = policy.evaluateAdmission(request, snapshot, reservations.values)
            if (decision.status != BratAdmissionStatus.ADMITTED) {
                return@synchronized BratReservationResult(decision, reservation = null)
            }

            val reservation = BratTaskReservation(
                taskId = request.taskId,
                priority = request.priority,
                reservedMemoryBytes = request.estimatedMemoryBytes,
                interruptible = request.interruptible,
                acquiredAtEpochMs = now
            )
            reservations[request.taskId] = reservation
            BratReservationResult(decision, reservation)
        }
    }

    /**
     * Acquires a reservation with an idempotent AutoCloseable lease.
     * Prefer this API for new callers and use lease.use { ... } for synchronous
     * work. Async callers should retain the lease until their terminal callback.
     */
    fun reserveLease(request: BratTaskRequest): BratReservationLeaseResult {
        val result = reserve(request)
        val reservation = result.reservation ?: return BratReservationLeaseResult(
            decision = result.decision,
            lease = null
        )
        return BratReservationLeaseResult(
            decision = result.decision,
            lease = BratTaskReservationLease(reservation) {
                releaseReservation(reservation)
            }
        )
    }

    private fun deferredUnknown(reason: String) = BratReservationResult(
        BratAdmissionDecision(
            BratAdmissionStatus.DEFERRED,
            BratResourcePressure.UNKNOWN,
            reason
        ),
        reservation = null
    )

    @Synchronized
    fun release(taskId: String): Boolean = reservations.remove(taskId) != null

    @Synchronized
    private fun releaseReservation(reservation: BratTaskReservation): Boolean {
        // A late lease close must never release a newer reservation that reused
        // the same taskId after the original reservation was explicitly released.
        if (reservations[reservation.taskId] !== reservation) return false
        reservations.remove(reservation.taskId)
        return true
    }

    @Synchronized
    fun activeReservations(): List<BratTaskReservation> = reservations.values.toList()
}

data class BratReservationResult(
    val decision: BratAdmissionDecision,
    val reservation: BratTaskReservation?
)

data class BratReservationLeaseResult(
    val decision: BratAdmissionDecision,
    val lease: BratTaskReservationLease?
)

/** Idempotent handle that releases exactly the reservation it was created for. */
class BratTaskReservationLease internal constructor(
    val reservation: BratTaskReservation,
    private val release: () -> Boolean
) : Closeable {
    private val closed = AtomicBoolean(false)

    val isClosed: Boolean
        get() = closed.get()

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            release()
        }
    }
}
