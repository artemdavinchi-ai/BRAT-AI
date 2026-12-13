package com.bratai.assistant.graphics.core

import java.util.ArrayDeque
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Backend-neutral owner of the orb's sampled rest surface and persistent shape state.
 *
 * Hosts submit contact/time inputs; renderers only receive the completed mesh. Geometry
 * generation and dynamics run on this subsystem's worker, never inside a renderer backend.
 */
data class OrganicGeometryPerformanceSnapshot(
    val requestCount: Long,
    val cadenceSkipCount: Long,
    val workerBusySkipCount: Long,
    val completedFrameCount: Long,
    val lastRestGenerationNanos: Long,
    val lastMatterAdvanceNanos: Long,
    val lastWorkerTotalNanos: Long,
    val lastWorkerQueueWaitNanos: Long,
    val meshAgeNanos: Long,
    val workerRunning: Boolean,
    val matterPipeline: MatterPipelinePerformanceSnapshot
)

class OrganicOrbGeometryRuntime(
    private val latitudeSegments: Int = 128,
    private val longitudeSegments: Int = 192,
    private val updateIntervalSeconds: Double = 1.0 / 24.0
) : AutoCloseable {
    private data class CompletedFrame(
        val restMesh: IndexedOrbMesh,
        val renderMesh: IndexedOrbMesh,
        val elapsedSeconds: Double,
        val geometry: OrbGeometryParameters,
        val completedAtNanos: Long
    )

    private val dynamics = PrimaryShapeDynamics()
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "BRAT-Organic-Geometry").apply { isDaemon = true }
    }
    private val workerRunning = AtomicBoolean(false)
    private val requestCount = java.util.concurrent.atomic.AtomicLong()
    private val cadenceSkipCount = java.util.concurrent.atomic.AtomicLong()
    private val workerBusySkipCount = java.util.concurrent.atomic.AtomicLong()
    private val completedFrameCount = java.util.concurrent.atomic.AtomicLong()
    @Volatile private var lastRestGenerationNanos = 0L
    @Volatile private var lastMatterAdvanceNanos = 0L
    @Volatile private var lastWorkerTotalNanos = 0L
    @Volatile private var lastWorkerQueueWaitNanos = 0L
    @Volatile private var lastConsumedFrameAtNanos = 0L
    private val completed = AtomicReference<CompletedFrame?>(null)
    private val pendingTrailSamples = ArrayDeque<ContactTrailSample>()
    private val pendingTrailLock = Any()

    @Volatile private var renderMesh: IndexedOrbMesh? = null
    @Volatile private var restSurface: SurfaceGeometrySnapshot? = null
    @Volatile private var lastSubmittedSeconds = Double.NEGATIVE_INFINITY
    @Volatile private var lastGeometry: OrbGeometryParameters? = null
    @Volatile private var closed = false

    init {
        require(latitudeSegments in 3..512)
        require(longitudeSegments in 3..512)
        require(updateIntervalSeconds.isFinite() && updateIntervalSeconds > 0.0)
    }

    val currentMesh: IndexedOrbMesh?
        get() = renderMesh

    /** Stable, undeformed surface used for pointer intersection and contact anchoring. */
    val currentRestSurface: SurfaceGeometrySnapshot?
        get() = restSurface
    fun diagnosticsSnapshot(): OrganicGeometryPerformanceSnapshot {
        val consumedAt = lastConsumedFrameAtNanos
        return OrganicGeometryPerformanceSnapshot(
            requestCount = requestCount.get(),
            cadenceSkipCount = cadenceSkipCount.get(),
            workerBusySkipCount = workerBusySkipCount.get(),
            completedFrameCount = completedFrameCount.get(),
            lastRestGenerationNanos = lastRestGenerationNanos,
            lastMatterAdvanceNanos = lastMatterAdvanceNanos,
            lastWorkerTotalNanos = lastWorkerTotalNanos,
            lastWorkerQueueWaitNanos = lastWorkerQueueWaitNanos,
            meshAgeNanos = if (consumedAt == 0L) 0L else (System.nanoTime() - consumedAt).coerceAtLeast(0L),
            workerRunning = workerRunning.get(),
            matterPipeline = dynamics.lastPerformanceSnapshot
        )
    }

    /** Synchronously creates the first rest/render pair before interaction is enabled. */
    @Synchronized
    fun initialize(elapsedSeconds: Double, geometry: OrbGeometryParameters) {
        check(!closed)
        require(elapsedSeconds.isFinite() && elapsedSeconds >= 0.0)
        val rest = generateRestMesh(elapsedSeconds, geometry)
        renderMesh = dynamics.advance(rest, null, 0f)
        restSurface = SurfaceGeometrySnapshot.fromMesh(rest, 1L, elapsedSeconds)
        lastSubmittedSeconds = elapsedSeconds
        lastGeometry = geometry
        synchronized(pendingTrailLock) { pendingTrailSamples.clear() }
    }

    /**
     * Requests a geometry tick. Calls are cheap and may occur every display frame;
     * at most one worker job runs, and the newest completed snapshot is consumed.
     *
     * Pointer samples are queued before cadence/worker checks. This prevents a fast
     * swipe from losing its intermediate contact locations while the geometry worker
     * is busy or throttled to its lower simulation cadence.
     */
    fun submitFrame(
        elapsedSeconds: Double,
        deltaSeconds: Float,
        geometry: OrbGeometryParameters,
        contact: SurfaceContact?
    ) {
        check(!closed)
        require(elapsedSeconds.isFinite() && elapsedSeconds >= 0.0)
        require(deltaSeconds.isFinite() && deltaSeconds in 0f..0.25f)
        requestCount.incrementAndGet()
        consumeCompleted()

        val strength = contact?.strengthAt(elapsedSeconds) ?: 0f
        val input = contact?.takeIf { strength > 0f }?.toUserDeformationInput(strength)
        if (input != null && deltaSeconds > 0f) {
            enqueueTrailSample(ContactTrailSample(input, deltaSeconds))
        }

        val changed = geometry != lastGeometry
        if (!changed && elapsedSeconds - lastSubmittedSeconds < updateIntervalSeconds) {
            cadenceSkipCount.incrementAndGet()
            return
        }
        if (!workerRunning.compareAndSet(false, true)) {
            workerBusySkipCount.incrementAndGet()
            return
        }

        val submittedAtNanos = System.nanoTime()
        val previousSeconds = lastSubmittedSeconds
        lastSubmittedSeconds = elapsedSeconds
        lastGeometry = geometry
        try {
            worker.execute {
                try {
                    val workerStartedAtNanos = System.nanoTime()
                    lastWorkerQueueWaitNanos = (workerStartedAtNanos - submittedAtNanos).coerceAtLeast(0L)
                    // Drain at job start. Samples arriving during mesh generation belong
                    // to the next tick and must not be applied with this tick's delta.
                    val trailSamples = drainTrailSamples()
                    val restStartNanos = System.nanoTime()
                    val rest = generateRestMesh(elapsedSeconds, geometry)
                    lastRestGenerationNanos = System.nanoTime() - restStartNanos
                    val dt = if (previousSeconds.isFinite()) {
                        (elapsedSeconds - previousSeconds).toFloat().coerceIn(0f, 0.1f)
                    } else {
                        deltaSeconds
                    }
                    val matterStartNanos = System.nanoTime()
                    val deformed = dynamics.advanceWithTrailSamples(rest, input, dt, trailSamples)
                    lastMatterAdvanceNanos = System.nanoTime() - matterStartNanos
                    val completedAtNanos = System.nanoTime()
                    lastWorkerTotalNanos = completedAtNanos - workerStartedAtNanos
                    completedFrameCount.incrementAndGet()
                    completed.set(
                        CompletedFrame(rest, deformed, elapsedSeconds, geometry, completedAtNanos)
                    )
                } finally {
                    workerRunning.set(false)
                }
            }
        } catch (error: RuntimeException) {
            workerRunning.set(false)
            throw error
        }
    }

    /** Latest completed worker frame; safe to call on the host/render thread. */
    @Synchronized
    fun consumeCompleted(): IndexedOrbMesh? {
        val frame = completed.getAndSet(null) ?: return renderMesh
        lastConsumedFrameAtNanos = System.nanoTime()
        renderMesh = frame.renderMesh
        val nextRevision = (restSurface?.geometryRevision ?: 0L) + 1L
        restSurface = SurfaceGeometrySnapshot.fromMesh(
            frame.restMesh, nextRevision, frame.elapsedSeconds
        )
        return renderMesh
    }

    private fun enqueueTrailSample(sample: ContactTrailSample) {
        synchronized(pendingTrailLock) {
            if (pendingTrailSamples.size >= MAX_PENDING_TRAIL_SAMPLES) {
                pendingTrailSamples.removeFirst()
            }
            pendingTrailSamples.addLast(sample)
        }
    }

    private fun drainTrailSamples(): List<ContactTrailSample> =
        synchronized(pendingTrailLock) {
            if (pendingTrailSamples.isEmpty()) return@synchronized emptyList()
            buildList(pendingTrailSamples.size) {
                while (pendingTrailSamples.isNotEmpty()) {
                    add(pendingTrailSamples.removeFirst())
                }
            }
        }

    private fun generateRestMesh(
        elapsedSeconds: Double,
        geometry: OrbGeometryParameters
    ): IndexedOrbMesh = OrganicOrbMeshGenerator.generate(
        latitudeSegments = latitudeSegments,
        longitudeSegments = longitudeSegments,
        elapsedSeconds = elapsedSeconds,
        parameters = geometry,
        calculateNormals = false,
        surfaceContact = null
    ).withRecomputedNormals()

    override fun close() {
        if (closed) return
        closed = true
        worker.shutdownNow()
        completed.set(null)
        synchronized(pendingTrailLock) { pendingTrailSamples.clear() }
        renderMesh = null
        restSurface = null
        dynamics.reset()
    }

    private companion object {
        const val MAX_PENDING_TRAIL_SAMPLES = 128
    }
}
