package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BratResourceOrchestratorTest {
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
            maxConcurrentTasks = 1
        )
    )

    @Test
    fun admittedTaskGetsReservationAndReleaseFreesIt() {
        val orchestrator = orchestrator()
        val result = orchestrator.reserve(request("voice"))

        assertEquals(BratAdmissionStatus.ADMITTED, result.decision.status)
        assertNotNull(result.reservation)
        assertEquals(1, orchestrator.activeReservations().size)
        assertTrue(orchestrator.release("voice"))
        assertTrue(orchestrator.activeReservations().isEmpty())
        assertFalse(orchestrator.release("voice"))
    }

    @Test
    fun deferredTaskDoesNotCreateReservation() {
        val orchestrator = orchestrator(available = 5)
        val result = orchestrator.reserve(request("background"))

        assertEquals(BratAdmissionStatus.DEFERRED, result.decision.status)
        assertNull(result.reservation)
        assertTrue(orchestrator.activeReservations().isEmpty())
    }

    @Test
    fun snapshotFailureFailsClosed() {
        val orchestrator = BratResourceOrchestrator(
            snapshotProvider = BratResourceSnapshotProvider {
                throw IllegalStateException("test failure")
            },
            policy = policy,
            clock = { 123L }
        )

        val result = orchestrator.reserve(request("voice"))

        assertEquals(BratAdmissionStatus.DEFERRED, result.decision.status)
        assertEquals(BratResourcePressure.UNKNOWN, result.decision.pressure)
        assertNull(result.reservation)
    }

    private fun orchestrator(available: Long = 80) = BratResourceOrchestrator(
        snapshotProvider = BratResourceSnapshotProvider {
            BratResourceSnapshot(
                capturedAtEpochMs = 100L,
                systemAvailableBytes = available,
                systemTotalBytes = 100L
            )
        },
        policy = policy,
        clock = { 123L }
    )

    private fun request(taskId: String) = BratTaskRequest(
        taskId = taskId,
        priority = BratTaskPriority.FOREGROUND,
        estimatedMemoryBytes = 10L,
        interruptible = true
    )
}
