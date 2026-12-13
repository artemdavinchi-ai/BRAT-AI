package com.bratai.assistant.graphics.core

/**
 * Lifecycle of the BRAT-owned graphics coordinator.
 *
 * STOPPED may be started again; the shared simulation clock keeps its elapsed time.
 */
enum class GraphicsRuntimeLifecycle {
    NEW,
    RUNNING,
    PAUSED,
    STOPPED
}

/**
 * Complete CPU-side result of one graphics-runtime tick.
 *
 * A renderer consumes [framePacket] and [transition]; [shouldRender] lets a host skip
 * drawing while the scene is hidden without stopping simulation time or losing events.
 */
data class GraphicsRuntimeFrame(
    val framePacket: GraphicsFramePacket,
    val dataSnapshot: GraphicsDataSnapshot,
    val transition: TransitionSample,
    val shouldRender: Boolean
)

/**
 * Coordinates the shared graphics clock, state transitions, data hub and scene composer.
 *
 * This is the single-thread-safe orchestration boundary for preparing frames. It does not
 * own a renderer, Android lifecycle, GPU resources, assistant policy or effect algorithms.
 * Runtime events may be submitted before start or while paused; they remain in the hub's
 * latest snapshot and are reflected by the next prepared frame.
 */
class GraphicsRuntime(
    private val dataHub: GraphicsDataHub = GraphicsDataHub(),
    private val sceneComposer: SceneComposer = SceneComposer(),
    private val clock: GraphicsClock = GraphicsClock(),
    private val transitionDurationSeconds: Double = 0.42
) : AutoCloseable {
    private val monitor = Any()
    private var lifecycle = GraphicsRuntimeLifecycle.NEW
    private val organicOrbRuntimes = LinkedHashMap<SceneObjectId, OrganicOrbGeometryRuntime>()
    private val transition = GraphicsStateTransition(
        initialState = dataHub.currentSnapshot().visualState.state,
        durationSeconds = transitionDurationSeconds
    )
    private var appliedVisualState = dataHub.currentSnapshot().visualState.state

    private val subscription = dataHub.subscribe(replayCurrent = true) { message ->
        if (message is GraphicsDataMessage.SnapshotUpdated) {
            synchronized(monitor) {
                applyVisualState(message.snapshot.visualState.state, clock.current().elapsedSeconds)
            }
        }
    }

    fun lifecycle(): GraphicsRuntimeLifecycle = synchronized(monitor) { lifecycle }

    fun currentData(): GraphicsDataSnapshot = dataHub.currentSnapshot()

    /** Creates and registers backend-neutral geometry state for one scene object. */
    fun initializeOrganicOrb(
        id: SceneObjectId,
        elapsedSeconds: Double,
        geometry: OrbGeometryParameters,
        latitudeSegments: Int = 128,
        longitudeSegments: Int = 192
    ) = synchronized(monitor) {
        check(lifecycle != GraphicsRuntimeLifecycle.STOPPED) {
            "A stopped graphics runtime cannot register organic geometry"
        }
        require(id !in organicOrbRuntimes) { "Organic geometry is already registered for ${id.value}" }
        val organicRuntime = OrganicOrbGeometryRuntime(latitudeSegments, longitudeSegments)
        try {
            organicRuntime.initialize(elapsedSeconds, geometry)
            organicOrbRuntimes[id] = organicRuntime
        } catch (error: Throwable) {
            organicRuntime.close()
            throw error
        }
    }

    /** Sends contact/time input to the registered orb simulation. */
    fun submitOrganicOrbFrame(
        id: SceneObjectId,
        elapsedSeconds: Double,
        deltaSeconds: Float,
        geometry: OrbGeometryParameters,
        contact: SurfaceContact?
    ) = synchronized(monitor) {
        organicOrbRuntimes[id]?.submitFrame(elapsedSeconds, deltaSeconds, geometry, contact)
            ?: error("No organic geometry runtime registered for ${id.value}")
    }

    /** Consumes the newest completed CPU mesh for renderer hand-off. */
    fun currentOrganicOrbMesh(id: SceneObjectId): IndexedOrbMesh? = synchronized(monitor) {
        organicOrbRuntimes[id]?.consumeCompleted()
    }

    /** Latest geometry-worker timing snapshot for Graphics Lab and benchmark tooling. */
    fun currentOrganicOrbPerformance(id: SceneObjectId): OrganicGeometryPerformanceSnapshot? =
        synchronized(monitor) { organicOrbRuntimes[id]?.performanceSnapshot() }

    /** Stable undeformed surface for hit testing and contact anchoring. */
    fun currentOrganicOrbRestSurface(id: SceneObjectId): SurfaceGeometrySnapshot? =
        synchronized(monitor) { organicOrbRuntimes[id]?.currentRestSurface }

    fun removeOrganicOrb(id: SceneObjectId) = synchronized(monitor) {
        organicOrbRuntimes.remove(id)?.close()
    }

    /** Starts a new run without resetting accumulated simulation time. */
    fun start(nowNanos: Long): GraphicsFrameTime = synchronized(monitor) {
        check(lifecycle == GraphicsRuntimeLifecycle.NEW ||
            lifecycle == GraphicsRuntimeLifecycle.STOPPED) {
            "Graphics runtime can start only from NEW or STOPPED"
        }
        val time = clock.start(nowNanos)
        lifecycle = GraphicsRuntimeLifecycle.RUNNING
        time
    }

    fun pause() = synchronized(monitor) {
        check(lifecycle == GraphicsRuntimeLifecycle.RUNNING) {
            "Graphics runtime can pause only while RUNNING"
        }
        clock.pause()
        lifecycle = GraphicsRuntimeLifecycle.PAUSED
    }

    fun resume(nowNanos: Long): GraphicsFrameTime = synchronized(monitor) {
        check(lifecycle == GraphicsRuntimeLifecycle.PAUSED) {
            "Graphics runtime can resume only from PAUSED"
        }
        val time = clock.resume(nowNanos)
        lifecycle = GraphicsRuntimeLifecycle.RUNNING
        time
    }

    fun stop() = synchronized(monitor) {
        if (lifecycle != GraphicsRuntimeLifecycle.STOPPED) {
            clock.pause()
            lifecycle = GraphicsRuntimeLifecycle.STOPPED
        }
    }

    /** Accepts a typed runtime event. The hub assigns its revision and event sequence. */
    fun submit(event: GraphicsDataEvent, timestampNanos: Long): GraphicsDataEventEnvelope =
        dataHub.publish(event, timestampNanos)

    /**
     * Advances one frame and composes an immutable renderer-facing packet.
     * Calls are serialized; timestamps must be supplied by the host's monotonic clock.
     */
    fun prepareFrame(
        nowNanos: Long,
        viewport: ViewportSize,
        nodes: List<SceneNode>,
        safeInsets: InsetsPx = InsetsPx(),
        camera: CameraModel = CameraModel(),
        orbParametersById: Map<SceneObjectId, LivingOrbParameters> = emptyMap()
    ): GraphicsRuntimeFrame = synchronized(monitor) {
        check(lifecycle == GraphicsRuntimeLifecycle.RUNNING) {
            "Graphics runtime must be RUNNING before preparing a frame"
        }

        val time = clock.advance(nowNanos)
        val snapshot = dataHub.currentSnapshot()
        applyVisualState(snapshot.visualState.state, time.elapsedSeconds)
        val transitionSample = transition.sample(time.elapsedSeconds)
        val packet = sceneComposer.compose(
            time = time,
            visualState = snapshot.visualState,
            viewport = viewport,
            nodes = nodes,
            safeInsets = safeInsets,
            camera = camera,
            qualityTier = snapshot.qualityTier,
            orbParametersById = orbParametersById
        )
        GraphicsRuntimeFrame(
            framePacket = packet,
            dataSnapshot = snapshot,
            transition = transitionSample,
            shouldRender = snapshot.sceneVisible
        )
    }

    private fun applyVisualState(next: AssistantVisualState, elapsedSeconds: Double) {
        if (next != appliedVisualState) {
            transition.setState(next, elapsedSeconds)
            appliedVisualState = next
        }
    }

    override fun close() {
        stop()
        synchronized(monitor) {
            organicOrbRuntimes.values.forEach(OrganicOrbGeometryRuntime::close)
            organicOrbRuntimes.clear()
        }
        subscription.close()
    }
}
