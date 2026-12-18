package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class BratResourceOrchestratorConcurrencyTest {
    @Test
    fun concurrentReservationsNeverExceedConfiguredTaskLimit() {
        val orchestrator = BratResourceOrchestrator(
            snapshotProvider = BratResourceSnapshotProvider { snapshot() },
            policy = policy(maxConcurrentTasks = 4),
            clock = { 1L }
        )
        val workers = 24
        val ready = CountDownLatch(workers)
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(workers)

        try {
            val futures = (0 until workers).map { index ->
                executor.submit<BratReservationResult> {
                    ready.countDown()
                    check(start.await(5, TimeUnit.SECONDS))
                    orchestrator.reserve(request("task-$index"))
                }
            }

            assertTrue("Workers did not become ready", ready.await(5, TimeUnit.SECONDS))
            start.countDown()
            val results = futures.map { it.get(10, TimeUnit.SECONDS) }

            assertEquals(4, results.count { it.reservation != null })
            assertEquals(20, results.count { it.decision.status == BratAdmissionStatus.DEFERRED })
            assertEquals(4, orchestrator.activeReservations().size)
            assertEquals(4, orchestrator.activeReservations().map { it.taskId }.toSet().size)
        } finally {
            start.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun concurrentReserveAndReleaseLeaveNoStaleReservations() {
        val orchestrator = BratResourceOrchestrator(
            snapshotProvider = BratResourceSnapshotProvider { snapshot() },
            policy = policy(maxConcurrentTasks = 8),
            clock = { 1L }
        )
        val workers = 8
        val iterationsPerWorker = 100
        val ready = CountDownLatch(workers)
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(workers)

        try {
            val futures = (0 until workers).map { worker ->
                executor.submit {
                    ready.countDown()
                    check(start.await(5, TimeUnit.SECONDS))
                    repeat(iterationsPerWorker) { iteration ->
                        val taskId = "worker-$worker-task-$iteration"
                        val result = orchestrator.reserve(request(taskId))
                        if (result.reservation != null) {
                            assertTrue(orchestrator.release(taskId))
                            assertFalse(orchestrator.release(taskId))
                        }
                    }
                }
            }

            assertTrue("Workers did not become ready", ready.await(5, TimeUnit.SECONDS))
            start.countDown()
            futures.forEach { it.get(15, TimeUnit.SECONDS) }

            assertTrue(orchestrator.activeReservations().isEmpty())
        } finally {
            start.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun slowSnapshotDoesNotBlockReleaseOfExistingReservation() {
        val captureCount = AtomicInteger()
        val snapshotEntered = CountDownLatch(1)
        val allowSnapshotToFinish = CountDownLatch(1)
        val provider = BratResourceSnapshotProvider {
            if (captureCount.incrementAndGet() == 2) {
                snapshotEntered.countDown()
                check(allowSnapshotToFinish.await(5, TimeUnit.SECONDS))
            }
            snapshot()
        }
        val orchestrator = BratResourceOrchestrator(
            snapshotProvider = provider,
            policy = policy(maxConcurrentTasks = 4),
            clock = { 1L }
        )

        assertNotNull(orchestrator.reserve(request("existing")).reservation)

        val executor = Executors.newSingleThreadExecutor()
        try {
            val pendingReserve = executor.submit<BratReservationResult> {
                orchestrator.reserve(request("pending"))
            }

            assertTrue("Snapshot capture did not start", snapshotEntered.await(5, TimeUnit.SECONDS))
            // This must complete while the other thread is still inside captureSnapshot().
            assertTrue(orchestrator.release("existing"))
            allowSnapshotToFinish.countDown()

            assertNotNull(pendingReserve.get(5, TimeUnit.SECONDS).reservation)
            assertEquals(listOf("pending"), orchestrator.activeReservations().map { it.taskId })
        } finally {
            allowSnapshotToFinish.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun concurrentLeaseCloseIsIdempotentAndLeavesNoReservations() {
        val orchestrator = BratResourceOrchestrator(
            snapshotProvider = BratResourceSnapshotProvider { snapshot() },
            policy = policy(maxConcurrentTasks = 8),
            clock = { 1L }
        )
        val lease = orchestrator.reserveLease(request("lease-task")).lease!!
        val workers = 12
        val executor = Executors.newFixedThreadPool(workers)
        val start = CountDownLatch(1)

        try {
            val futures = (0 until workers).map {
                executor.submit {
                    check(start.await(5, TimeUnit.SECONDS))
                    lease.close()
                }
            }
            start.countDown()
            futures.forEach { it.get(5, TimeUnit.SECONDS) }
            assertTrue(lease.isClosed)
            assertTrue(orchestrator.activeReservations().isEmpty())
        } finally {
            start.countDown()
            executor.shutdownNow()
        }
    }

    private fun policy(maxConcurrentTasks: Int) = BratResourcePolicy(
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
            maxConcurrentTasks = maxConcurrentTasks
        )
    )

    private fun snapshot() = BratResourceSnapshot(
        capturedAtEpochMs = 1L,
        systemAvailableBytes = 900L,
        systemTotalBytes = 1_000L
    )

    private fun request(taskId: String) = BratTaskRequest(
        taskId = taskId,
        priority = BratTaskPriority.FOREGROUND,
        estimatedMemoryBytes = 1L,
        interruptible = true
    )
}
