package com.bratai.assistant.graphics.core

/**
 * Immutable, backend-neutral view of the latest data known to the graphics runtime.
 *
 * The hub assigns [revision] and [timestampNanos]. Consumers must treat each instance
 * as a value snapshot and must not retain mutable runtime objects inside it.
 */
data class GraphicsDataSnapshot(
    val revision: Long = 0L,
    val timestampNanos: Long = 0L,
    val visualState: GraphicsStateSnapshot = GraphicsStateSnapshot(),
    val deviceCapabilities: GraphicsDeviceCapabilities? = null,
    val sceneVisible: Boolean = true,
    val qualityTier: GraphicsQualityTier = GraphicsQualityTier.BALANCED
) {
    init {
        require(revision >= 0L)
        require(timestampNanos >= 0L)
    }
}

/** Runtime facts/events accepted by the graphics data boundary. */
sealed class GraphicsDataEvent {
    data class VisualStateChanged(val state: AssistantVisualState) : GraphicsDataEvent()
    data class AudioLevelChanged(val normalizedLevel: Float) : GraphicsDataEvent() {
        init {
            require(normalizedLevel.isFinite() && normalizedLevel in 0f..1f)
        }
    }
    data class DeviceCapabilitiesChanged(
        val capabilities: GraphicsDeviceCapabilities?
    ) : GraphicsDataEvent()
    data class SceneVisibilityChanged(val visible: Boolean) : GraphicsDataEvent()
    data class QualityTierChanged(val tier: GraphicsQualityTier) : GraphicsDataEvent()
}

/** Monotonic sequence envelope for one accepted runtime event. */
data class GraphicsDataEventEnvelope(
    val sequence: Long,
    val timestampNanos: Long,
    val event: GraphicsDataEvent
) {
    init {
        require(sequence > 0L)
        require(timestampNanos >= 0L)
    }
}

/** Messages delivered to subscribers in the exact order accepted by the hub. */
sealed class GraphicsDataMessage {
    data class SnapshotUpdated(val snapshot: GraphicsDataSnapshot) : GraphicsDataMessage()
    data class EventReceived(val envelope: GraphicsDataEventEnvelope) : GraphicsDataMessage()
}

/**
 * Synchronous, thread-safe data exchange point for graphics mechanisms.
 *
 * Publishing is serialized through an internal queue. Subscriber callbacks run outside
 * the state lock, may publish additional messages, and cannot interrupt other subscribers
 * if they throw. The hub owns no Android, renderer, audio-capture or assistant-policy APIs.
 */
class GraphicsDataHub(
    initialSnapshot: GraphicsDataSnapshot = GraphicsDataSnapshot()
) {
    private val lock = Any()
    private var current = initialSnapshot.copy()
    private var nextSubscriberId = 1L
    private var nextEventSequence = 1L
    private var dispatching = false
    private var deliveryFailures = 0L
    private val subscribers = LinkedHashMap<Long, (GraphicsDataMessage) -> Unit>()
    private val pending = java.util.ArrayDeque<PendingDelivery>()

    private data class PendingDelivery(
        val subscriberIds: List<Long>,
        val message: GraphicsDataMessage
    )

    fun currentSnapshot(): GraphicsDataSnapshot = synchronized(lock) { current }

    /** Number of subscriber callback failures observed since this hub was created. */
    fun deliveryFailureCount(): Long = synchronized(lock) { deliveryFailures }

    /**
     * Registers a subscriber. When replayCurrent is true, the current snapshot is queued
     * for this subscriber before any subsequently accepted message.
     */
    fun subscribe(
        replayCurrent: Boolean = true,
        listener: (GraphicsDataMessage) -> Unit
    ): GraphicsDataSubscription {
        val id: Long
        val shouldDrain: Boolean
        synchronized(lock) {
            id = nextSubscriberId++
            subscribers[id] = listener
            if (replayCurrent) {
                pending.addLast(
                    PendingDelivery(
                        listOf(id),
                        GraphicsDataMessage.SnapshotUpdated(current)
                    )
                )
            }
            shouldDrain = beginDrainLocked()
        }
        if (shouldDrain) drain()
        return GraphicsDataSubscription { removeSubscriber(id) }
    }

    /** Accepts a runtime event, updates the current snapshot, and broadcasts both values. */
    fun publish(
        event: GraphicsDataEvent,
        timestampNanos: Long
    ): GraphicsDataEventEnvelope {
        require(timestampNanos >= 0L)
        val envelope: GraphicsDataEventEnvelope
        val shouldDrain: Boolean
        synchronized(lock) {
            envelope = GraphicsDataEventEnvelope(nextEventSequence++, timestampNanos, event)
            current = reduce(current, event, timestampNanos)
            val targets = subscribers.keys.toList()
            if (targets.isNotEmpty()) {
                pending.addLast(
                    PendingDelivery(targets, GraphicsDataMessage.SnapshotUpdated(current))
                )
                pending.addLast(
                    PendingDelivery(targets, GraphicsDataMessage.EventReceived(envelope))
                )
            }
            shouldDrain = beginDrainLocked()
        }
        if (shouldDrain) drain()
        return envelope
    }

    private fun reduce(
        snapshot: GraphicsDataSnapshot,
        event: GraphicsDataEvent,
        timestampNanos: Long
    ): GraphicsDataSnapshot {
        val nextVisualState = when (event) {
            is GraphicsDataEvent.VisualStateChanged ->
                snapshot.visualState.copy(state = event.state)
            is GraphicsDataEvent.AudioLevelChanged ->
                snapshot.visualState.copy(audioLevel = event.normalizedLevel)
            else -> snapshot.visualState
        }
        return snapshot.copy(
            revision = snapshot.revision + 1L,
            timestampNanos = timestampNanos,
            visualState = nextVisualState,
            deviceCapabilities = when (event) {
                is GraphicsDataEvent.DeviceCapabilitiesChanged -> event.capabilities
                else -> snapshot.deviceCapabilities
            },
            sceneVisible = when (event) {
                is GraphicsDataEvent.SceneVisibilityChanged -> event.visible
                else -> snapshot.sceneVisible
            },
            qualityTier = when (event) {
                is GraphicsDataEvent.QualityTierChanged -> event.tier
                else -> snapshot.qualityTier
            }
        )
    }

    private fun beginDrainLocked(): Boolean {
        if (dispatching || pending.isEmpty()) return false
        dispatching = true
        return true
    }

    private fun drain() {
        while (true) {
            val delivery = synchronized(lock) {
                if (pending.isEmpty()) {
                    dispatching = false
                    return
                }
                pending.removeFirst()
            }
            delivery.subscriberIds.forEach { id ->
                val callback = synchronized(lock) { subscribers[id] }
                if (callback != null) {
                    try {
                        callback(delivery.message)
                    } catch (_: Exception) {
                        synchronized(lock) { deliveryFailures += 1L }
                    }
                }
            }
        }
    }

    private fun removeSubscriber(id: Long) {
        synchronized(lock) { subscribers.remove(id) }
    }
}

/** Idempotent subscription handle. Closing it prevents future queued deliveries. */
class GraphicsDataSubscription internal constructor(
    private val onClose: () -> Unit
) : AutoCloseable {
    @Volatile
    private var closed = false

    override fun close() {
        if (!closed) {
            synchronized(this) {
                if (!closed) {
                    closed = true
                    onClose()
                }
            }
        }
    }
}
