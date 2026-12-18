package com.bratai.assistant

/**
 * Owns BRAT-local reservations. It does not execute tasks or maintain a wait
 * queue; callers must release a reservation on every terminal task path.
 */
class BratResourceOrchestrator(
    private val snapshotProvider: BratResourceSnapshotProvider,
    private val policy: BratResourcePolicy,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val reservations = linkedMapOf<String, BratTaskReservation>()

    @Synchronized
    fun reserve(request: BratTaskRequest): BratReservationResult {
        val snapshot = try {
            snapshotProvider.captureSnapshot()
        } catch (_: Exception) {
            return BratReservationResult(
                BratAdmissionDecision(
                    BratAdmissionStatus.DEFERRED,
                    BratResourcePressure.UNKNOWN,
                    "Resource snapshot could not be collected"
                ),
                reservation = null
            )
        }

        val decision = policy.evaluateAdmission(request, snapshot, reservations.values)
        if (decision.status != BratAdmissionStatus.ADMITTED) {
            return BratReservationResult(decision, reservation = null)
        }

        val reservation = BratTaskReservation(
            taskId = request.taskId,
            priority = request.priority,
            reservedMemoryBytes = request.estimatedMemoryBytes,
            interruptible = request.interruptible,
            acquiredAtEpochMs = clock().coerceAtLeast(0L)
        )
        reservations[request.taskId] = reservation
        return BratReservationResult(decision, reservation)
    }

    @Synchronized
    fun release(taskId: String): Boolean = reservations.remove(taskId) != null

    @Synchronized
    fun activeReservations(): List<BratTaskReservation> = reservations.values.toList()
}

data class BratReservationResult(
    val decision: BratAdmissionDecision,
    val reservation: BratTaskReservation?
)
