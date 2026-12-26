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

    @Test
    fun staleSnapshotIsDeferredWithoutCreatingReservation() {
        val orchestrator = BratResourceOrchestrator(
            snapshotProvider = BratResourceSnapshotProvider { snapshot(80, 100, capturedAt = 1L) },
            policy = policy,
            clock = { 5_000L },
            maxSnapshotAgeMs = 1_000L
        )

        val result = orchestrator.reserve(request("voice"))

        assertEquals(BratAdmissionStatus.DEFERRED, result.decision.status)
        assertEquals(BratResourcePressure.UNKNOWN, result.decision.pressure)
        assertTrue(result.decision.reason.contains("stale"))
        assertTrue(orchestrator.activeReservations().isEmpty())
    }

    @Test
    fun futureDatedSnapshotIsDeferred() {
        val orchestrator = BratResourceOrchestrator(
            snapshotProvider = BratResourceSnapshotProvider { snapshot(80, 100, capturedAt = 2_000L) },
            policy = policy,
            clock = { 1_000L }
        )

        val result = orchestrator.reserve(request("voice"))

        assertEquals(BratAdmissionStatus.DEFERRED, result.decision.status)
        assertTrue(result.decision.reason.contains("stale"))
    }

    @Test
    fun leaseUseReleasesReservationEvenWhenTaskThrows() {
        val orchestrator = orchestrator()
        val result = orchestrator.reserveLease(request("voice"))
        val lease = result.lease
        assertNotNull(lease)
        assertEquals(BratAdmissionStatus.ADMITTED, result.decision.status)

        try {
            lease!!.use {
                assertEquals(1, orchestrator.activeReservations().size)
                throw IllegalStateException("simulated task failure")
            }
        } catch (_: IllegalStateException) {
            // Expected: the lease must still release in Closeable.use's finally.
        }

        assertTrue(lease!!.isClosed)
        assertTrue(orchestrator.activeReservations().isEmpty())
    }

    @Test
    fun closingLeaseTwiceIsSafe() {
        val orchestrator = orchestrator()
        val lease = orchestrator.reserveLease(request("voice")).lease!!

        lease.close()
        lease.close()

        assertTrue(lease.isClosed)
        assertTrue(orchestrator.activeReservations().isEmpty())
    }

    @Test
    fun lateLeaseCloseCannotReleaseNewReservationWithSameTaskId() {
        val orchestrator = orchestrator()
        val oldLease = orchestrator.reserveLease(request("voice")).lease!!

        assertTrue(orchestrator.release("voice"))
        val newLease = orchestrator.reserveLease(request("voice")).lease!!
        oldLease.close()

        assertEquals(listOf(newLease.reservation), orchestrator.activeReservations())
        newLease.close()
        assertTrue(orchestrator.activeReservations().isEmpty())
    }

    private fun orchestrator(available: Long = 80) = BratResourceOrchestrator(
        snapshotProvider = BratResourceSnapshotProvider {
            snapshot(available, 100L, capturedAt = 100L)
        },
        policy = policy,
        clock = { 123L }
    )

    private fun snapshot(available: Long, total: Long, capturedAt: Long) =
        BratResourceSnapshot(
            capturedAtEpochMs = capturedAt,
            systemAvailableBytes = available,
            systemTotalBytes = total
        )

    private fun request(taskId: String) = BratTaskRequest(
        taskId = taskId,
        priority = BratTaskPriority.FOREGROUND,
        estimatedMemoryBytes = 10L,
        interruptible = true
    )
}
