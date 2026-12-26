package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class BratResourcePolicyTest {
    private val policy = BratResourcePolicy(
        BratResourcePolicyConfig(
            constrainedAvailableRatio = 0.20,
            criticalAvailableRatio = 0.10,
            maxReservationRatioOfAvailable = 0.50,
            criticalThermalConditions = setOf(
                BratThermalCondition.CRITICAL,
                BratThermalCondition.EMERGENCY,
                BratThermalCondition.SHUTDOWN
            ),
            constrainedThermalConditions = setOf(BratThermalCondition.SEVERE),
            maxConcurrentTasks = 2
        )
    )

    @Test
    fun classifiesMemoryPressureFromAvailableRatio() {
        assertEquals(BratResourcePressure.NORMAL, policy.evaluatePressure(snapshot(50, 100)))
        assertEquals(BratResourcePressure.CONSTRAINED, policy.evaluatePressure(snapshot(15, 100)))
        assertEquals(BratResourcePressure.CRITICAL, policy.evaluatePressure(snapshot(5, 100)))
    }

    @Test
    fun snapshotAcceptsNonNegativeCaptureCost() {
        assertEquals(
            2_500_000L,
            BratResourceSnapshot(
                capturedAtEpochMs = 1L,
                captureDurationNanos = 2_500_000L
            ).captureDurationNanos
        )
    }

    @Test
    fun missingMeasurementsAreUnknownRatherThanZero() {
        assertEquals(
            BratResourcePressure.UNKNOWN,
            policy.evaluatePressure(BratResourceSnapshot(capturedAtEpochMs = 1L))
        )
    }

    @Test
    fun severeThermalConditionConstrainsEvenWithAvailableMemory() {
        assertEquals(
            BratResourcePressure.CONSTRAINED,
            policy.evaluatePressure(
                BratResourceSnapshot(
                    capturedAtEpochMs = 1L,
                    systemAvailableBytes = 80,
                    systemTotalBytes = 100,
                    thermalCondition = BratThermalCondition.SEVERE
                )
            )
        )
    }

    @Test
    fun unknownPressureDefersAdmission() {
        val decision = policy.evaluateAdmission(
            request(),
            BratResourceSnapshot(capturedAtEpochMs = 1L),
            emptyList()
        )
        assertEquals(BratAdmissionStatus.DEFERRED, decision.status)
    }

    @Test
    fun admitsTaskWithinConfiguredHeadroom() {
        val decision = policy.evaluateAdmission(request(bytes = 20), snapshot(80, 100), emptyList())
        assertEquals(BratAdmissionStatus.ADMITTED, decision.status)
    }

    @Test
    fun defersWhenProjectedReservationsExceedHeadroom() {
        val active = listOf(reservation("active", 30))
        val decision = policy.evaluateAdmission(request(bytes = 25), snapshot(80, 100), active)
        assertEquals(BratAdmissionStatus.DEFERRED, decision.status)
    }

    @Test
    fun defersOptionalWorkUnderConstrainedPressure() {
        val decision = policy.evaluateAdmission(
            request(priority = BratTaskPriority.OPTIONAL, bytes = 5),
            snapshot(15, 100),
            emptyList()
        )
        assertEquals(BratAdmissionStatus.DEFERRED, decision.status)
    }

    @Test
    fun defersAtCriticalPressure() {
        val decision = policy.evaluateAdmission(request(), snapshot(5, 100), emptyList())
        assertEquals(BratAdmissionStatus.DEFERRED, decision.status)
    }

    @Test
    fun defersWhenConcurrentTaskLimitIsReached() {
        val active = listOf(reservation("one", 1), reservation("two", 1))
        val decision = policy.evaluateAdmission(request(), snapshot(80, 100), active)
        assertEquals(BratAdmissionStatus.DEFERRED, decision.status)
    }

    @Test
    fun defersWhenReservationArithmeticWouldOverflow() {
        val decision = policy.evaluateAdmission(
            request(bytes = 10),
            snapshot(Long.MAX_VALUE, Long.MAX_VALUE),
            listOf(reservation("large", Long.MAX_VALUE - 5L))
        )
        assertEquals(BratAdmissionStatus.DEFERRED, decision.status)
    }

    @Test
    fun rejectsDuplicateTaskReservation() {
        val decision = policy.evaluateAdmission(
            request(taskId = "active"),
            snapshot(80, 100),
            listOf(reservation("active", 1))
        )
        assertEquals(BratAdmissionStatus.REJECTED, decision.status)
    }

    private fun snapshot(available: Long, total: Long) = BratResourceSnapshot(
        capturedAtEpochMs = 1L,
        systemAvailableBytes = available,
        systemTotalBytes = total
    )

    private fun request(
        taskId: String = "task",
        priority: BratTaskPriority = BratTaskPriority.FOREGROUND,
        bytes: Long = 10
    ) = BratTaskRequest(taskId, priority, bytes, interruptible = true)

    private fun reservation(taskId: String, bytes: Long) = BratTaskReservation(
        taskId = taskId,
        priority = BratTaskPriority.BACKGROUND,
        reservedMemoryBytes = bytes,
        interruptible = true,
        acquiredAtEpochMs = 1L
    )
}
