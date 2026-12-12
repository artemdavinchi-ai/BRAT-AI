package com.bratai.assistant.graphics.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphicsDataHubTest {
    @Test
    fun replayCurrentDeliversInitialSnapshot() {
        val hub = GraphicsDataHub()
        val messages = mutableListOf<GraphicsDataMessage>()

        hub.subscribe { messages += it }

        assertEquals(1, messages.size)
        val replay = messages.single() as GraphicsDataMessage.SnapshotUpdated
        assertEquals(0L, replay.snapshot.revision)
        assertEquals(AssistantVisualState.IDLE, replay.snapshot.visualState.state)
    }

    @Test
    fun publishUpdatesSnapshotAndDeliversSnapshotBeforeEvent() {
        val hub = GraphicsDataHub()
        val messages = mutableListOf<GraphicsDataMessage>()
        hub.subscribe(replayCurrent = false) { messages += it }

        val envelope = hub.publish(
            GraphicsDataEvent.VisualStateChanged(AssistantVisualState.LISTENING),
            timestampNanos = 125L
        )

        assertEquals(1L, envelope.sequence)
        assertEquals(125L, envelope.timestampNanos)
        assertEquals(2, messages.size)
        val snapshot = messages[0] as GraphicsDataMessage.SnapshotUpdated
        val event = messages[1] as GraphicsDataMessage.EventReceived
        assertEquals(1L, snapshot.snapshot.revision)
        assertEquals(AssistantVisualState.LISTENING, snapshot.snapshot.visualState.state)
        assertEquals(envelope, event.envelope)
        assertEquals(snapshot.snapshot, hub.currentSnapshot())
    }

    @Test
    fun audioEventUpdatesOnlyAudioLevelAndClampsAtSnapshotBoundary() {
        val hub = GraphicsDataHub(
            GraphicsDataSnapshot(
                visualState = GraphicsStateSnapshot(
                    state = AssistantVisualState.SPEAKING,
                    audioLevel = 0.2f
                )
            )
        )

        hub.publish(GraphicsDataEvent.AudioLevelChanged(0.75f), 50L)

        val state = hub.currentSnapshot().visualState
        assertEquals(AssistantVisualState.SPEAKING, state.state)
        assertEquals(0.75f, state.audioLevel)
    }

    @Test
    fun eventSequenceAndSnapshotRevisionIncreaseMonotonically() {
        val hub = GraphicsDataHub()
        val first = hub.publish(GraphicsDataEvent.SceneVisibilityChanged(false), 10L)
        val second = hub.publish(GraphicsDataEvent.QualityTierChanged(GraphicsQualityTier.HIGH), 20L)

        assertEquals(1L, first.sequence)
        assertEquals(2L, second.sequence)
        assertEquals(2L, hub.currentSnapshot().revision)
        assertFalse(hub.currentSnapshot().sceneVisible)
        assertEquals(GraphicsQualityTier.HIGH, hub.currentSnapshot().qualityTier)
    }

    @Test
    fun closingSubscriptionStopsFutureDelivery() {
        val hub = GraphicsDataHub()
        var received = 0
        val subscription = hub.subscribe(replayCurrent = false) { received++ }

        subscription.close()
        subscription.close()
        hub.publish(GraphicsDataEvent.SceneVisibilityChanged(false), 1L)

        assertEquals(0, received)
    }

    @Test
    fun subscriberFailureDoesNotBlockOtherSubscribers() {
        val hub = GraphicsDataHub()
        var healthySubscriberReceived = false
        hub.subscribe(replayCurrent = false) { throw IllegalStateException("subscriber failure") }
        hub.subscribe(replayCurrent = false) { healthySubscriberReceived = true }

        hub.publish(GraphicsDataEvent.SceneVisibilityChanged(false), 1L)

        assertTrue(healthySubscriberReceived)
        assertEquals(2L, hub.deliveryFailureCount())
    }

    @Test
    fun subscriberCanPublishReentrantlyWithoutReorderingMessages() {
        val hub = GraphicsDataHub()
        val seen = mutableListOf<String>()
        var nested = false
        hub.subscribe(replayCurrent = false) { message ->
            when (message) {
                is GraphicsDataMessage.SnapshotUpdated -> seen += "snapshot:${message.snapshot.revision}"
                is GraphicsDataMessage.EventReceived -> {
                    seen += "event:${message.envelope.sequence}"
                    if (!nested) {
                        nested = true
                        hub.publish(GraphicsDataEvent.SceneVisibilityChanged(false), 2L)
                    }
                }
            }
        }

        hub.publish(GraphicsDataEvent.VisualStateChanged(AssistantVisualState.THINKING_SAFE()), 1L)

        assertEquals(
            listOf("snapshot:1", "event:1", "snapshot:2", "event:2"),
            seen
        )
    }
}
