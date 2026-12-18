package com.bratai.assistant

/**
 * Platform-neutral resource observations. Null means the platform could not
 * provide a trustworthy measurement; it must never be interpreted as zero.
 */
data class BratResourceSnapshot(
    val capturedAtEpochMs: Long,
    val processPssBytes: Long? = null,
    val javaHeapUsedBytes: Long? = null,
    val nativeHeapAllocatedBytes: Long? = null,
    val systemAvailableBytes: Long? = null,
    val systemTotalBytes: Long? = null,
    val thermalCondition: BratThermalCondition = BratThermalCondition.UNKNOWN,
    /** Monotonic time spent collecting this snapshot, excluding later policy work. */
    val captureDurationNanos: Long? = null
) {
    init {
        require(capturedAtEpochMs >= 0L)
        require(processPssBytes == null || processPssBytes >= 0L)
        require(javaHeapUsedBytes == null || javaHeapUsedBytes >= 0L)
        require(nativeHeapAllocatedBytes == null || nativeHeapAllocatedBytes >= 0L)
        require(systemAvailableBytes == null || systemAvailableBytes >= 0L)
        require(systemTotalBytes == null || systemTotalBytes > 0L)
        require(captureDurationNanos == null || captureDurationNanos >= 0L)
        require(
            systemAvailableBytes == null ||
                systemTotalBytes == null ||
                systemAvailableBytes <= systemTotalBytes
        ) { "Available system memory cannot exceed total memory" }
    }
}

enum class BratThermalCondition {
    NOMINAL,
    LIGHT,
    MODERATE,
    SEVERE,
    CRITICAL,
    EMERGENCY,
    SHUTDOWN,
    UNKNOWN
}

enum class BratResourcePressure {
    UNKNOWN,
    NORMAL,
    CONSTRAINED,
    CRITICAL
}

enum class BratTaskPriority {
    INTERACTION_CRITICAL,
    FOREGROUND,
    BACKGROUND,
    OPTIONAL
}

enum class BratAdmissionStatus {
    ADMITTED,
    DEFERRED,
    REJECTED
}

data class BratTaskRequest(
    val taskId: String,
    val priority: BratTaskPriority,
    val estimatedMemoryBytes: Long,
    val interruptible: Boolean
) {
    init {
        require(taskId.isNotBlank())
        require(estimatedMemoryBytes > 0L)
    }
}

data class BratTaskReservation(
    val taskId: String,
    val priority: BratTaskPriority,
    val reservedMemoryBytes: Long,
    val interruptible: Boolean,
    val acquiredAtEpochMs: Long
) {
    init {
        require(taskId.isNotBlank())
        require(reservedMemoryBytes > 0L)
        require(acquiredAtEpochMs >= 0L)
    }
}

data class BratResourcePolicyConfig(
    val constrainedAvailableRatio: Double,
    val criticalAvailableRatio: Double,
    val maxReservationRatioOfAvailable: Double,
    val criticalThermalConditions: Set<BratThermalCondition>,
    val constrainedThermalConditions: Set<BratThermalCondition>,
    val maxConcurrentTasks: Int
) {
    init {
        require(constrainedAvailableRatio in 0.0..1.0)
        require(criticalAvailableRatio in 0.0..1.0)
        require(criticalAvailableRatio <= constrainedAvailableRatio)
        require(maxReservationRatioOfAvailable in 0.0..1.0)
        require(maxConcurrentTasks > 0)
        require(criticalThermalConditions.intersect(constrainedThermalConditions).isEmpty())
    }
}

data class BratAdmissionDecision(
    val status: BratAdmissionStatus,
    val pressure: BratResourcePressure,
    val reason: String
)

/**
 * Deterministic policy only: no Android APIs, polling, task execution,
 * cancellation side effects, or hidden device-specific thresholds.
 * The caller supplies measured snapshots, active reservations and calibrated
 * configuration. This class does not control Android's global scheduler.
 */
class BratResourcePolicy(
    private val config: BratResourcePolicyConfig
) {
    fun evaluatePressure(snapshot: BratResourceSnapshot): BratResourcePressure {
        if (snapshot.thermalCondition in config.criticalThermalConditions) {
            return BratResourcePressure.CRITICAL
        }
        if (snapshot.thermalCondition in config.constrainedThermalConditions) {
            return BratResourcePressure.CONSTRAINED
        }

        val available = snapshot.systemAvailableBytes ?: return BratResourcePressure.UNKNOWN
        val total = snapshot.systemTotalBytes ?: return BratResourcePressure.UNKNOWN
        val ratio = available.toDouble() / total.toDouble()

        return when {
            ratio <= config.criticalAvailableRatio -> BratResourcePressure.CRITICAL
            ratio <= config.constrainedAvailableRatio -> BratResourcePressure.CONSTRAINED
            else -> BratResourcePressure.NORMAL
        }
    }

    fun evaluateAdmission(
        request: BratTaskRequest,
        snapshot: BratResourceSnapshot,
        activeReservations: Collection<BratTaskReservation>
    ): BratAdmissionDecision {
        if (activeReservations.any { it.taskId == request.taskId }) {
            return BratAdmissionDecision(
                BratAdmissionStatus.REJECTED,
                evaluatePressure(snapshot),
                "A reservation for this task already exists"
            )
        }

        val pressure = evaluatePressure(snapshot)
        if (pressure == BratResourcePressure.UNKNOWN) {
            return BratAdmissionDecision(
                BratAdmissionStatus.DEFERRED,
                pressure,
                "Resource measurements are insufficient for a safe admission decision"
            )
        }

        if (activeReservations.size >= config.maxConcurrentTasks) {
            return BratAdmissionDecision(
                BratAdmissionStatus.DEFERRED,
                pressure,
                "Concurrent task limit reached"
            )
        }

        if (pressure == BratResourcePressure.CRITICAL) {
            return BratAdmissionDecision(
                BratAdmissionStatus.DEFERRED,
                pressure,
                "Device is under critical resource pressure"
            )
        }

        val available = snapshot.systemAvailableBytes
            ?: return BratAdmissionDecision(
                BratAdmissionStatus.DEFERRED,
                pressure,
                "Available system memory is unavailable"
            )
        val alreadyReserved = activeReservations.fold(0L) { total, reservation ->
            try {
                Math.addExact(total, reservation.reservedMemoryBytes)
            } catch (_: ArithmeticException) {
                return BratAdmissionDecision(
                    BratAdmissionStatus.DEFERRED,
                    pressure,
                    "Existing reservations exceed the representable memory budget"
                )
            }
        }
        val projected = try {
            Math.addExact(alreadyReserved, request.estimatedMemoryBytes)
        } catch (_: ArithmeticException) {
            return BratAdmissionDecision(
                BratAdmissionStatus.DEFERRED,
                pressure,
                "Projected memory reservation exceeds the representable budget"
            )
        }
        val reservationLimit = (available.toDouble() *
            config.maxReservationRatioOfAvailable).toLong()

        if (projected > reservationLimit) {
            return BratAdmissionDecision(
                BratAdmissionStatus.DEFERRED,
                pressure,
                "Projected reservations exceed the configured memory headroom"
            )
        }

        if (pressure == BratResourcePressure.CONSTRAINED &&
            request.priority == BratTaskPriority.OPTIONAL
        ) {
            return BratAdmissionDecision(
                BratAdmissionStatus.DEFERRED,
                pressure,
                "Optional work is deferred while resources are constrained"
            )
        }

        return BratAdmissionDecision(
            BratAdmissionStatus.ADMITTED,
            pressure,
            "Task fits the current resource policy"
        )
    }
}

/** Supplies one on-demand resource observation. Implementations must not poll. */
fun interface BratResourceSnapshotProvider {
    fun captureSnapshot(): BratResourceSnapshot
}
