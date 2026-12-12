package com.bratai.assistant.graphics.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphicsRuntimeTest {
    private val viewport = ViewportSize(1080, 2400)
    private val nodes = listOf(SceneNode(SceneObjectId("root")))

    @Test
    fun preparesFrameThroughClockAndSceneComposer() {
        val runtime = GraphicsRuntime()
        runtime.start(0L)

        val frame = runtime.prepareFrame(16_000_000L, viewport, nodes)

        assertEquals(1L, frame.framePacket.time.frameIndex)
        assertEquals(0.016, frame.framePacket.time.elapsedSeconds, 0.000001)
        assertEquals(1, frame.framePacket.objects.size)
        assertTrue(frame.shouldRender)
        runtime.close()
    }

    @Test
    fun stateEventFlowsFromDataHubIntoTransitionAndFrame() {
        val hub = GraphicsDataHub()
        val runtime = GraphicsRuntime(dataHub = hub)
        runtime.start(0L)
        runtime.submit(
            GraphicsDataEvent.VisualStateChanged(AssistantVisualState.LISTENING),
            timestampNanos = 1L
        )

        // GraphicsClock clamps each frame delta to 100 ms. Advance in three
        // monotonic steps so the transition has actually received 210 ms.
        runtime.prepareFrame(100_000_000L, viewport, nodes)
        runtime.prepareFrame(200_000_000L, viewport, nodes)
        val frame = runtime.prepareFrame(210_000_000L, viewport, nodes)

        assertEquals(AssistantVisualState.LISTENING, frame.framePacket.visualState.state)
        assertEquals(0.5, frame.transition.progress, 0.0001)
        assertEquals(0.21, frame.framePacket.time.elapsedSeconds, 0.000001)
        assertEquals(1L, frame.dataSnapshot.revision)
        runtime.close()
    }

    @Test
    fun rapidStateChangeRetargetsWithoutWeightDiscontinuity() {
        val runtime = GraphicsRuntime()
        runtime.start(0L)
        runtime.submit(
            GraphicsDataEvent.VisualStateChanged(AssistantVisualState.LISTENING),
            timestampNanos = 1L
        )
        val before = runtime.prepareFrame(210_000_000L, viewport, nodes)

        runtime.submit(
            GraphicsDataEvent.VisualStateChanged(AssistantVisualState.PROCESSING),
            timestampNanos = 210_000_000L
        )
        val after = runtime.prepareFrame(210_000_000L, viewport, nodes)

        assertEquals(
            before.transition.weights,
            after.transition.weights
        )
        runtime.close()
    }

    @Test
    fun hiddenSceneStillAdvancesRuntimeButRequestsNoRender() {
        val runtime = GraphicsRuntime()
        runtime.start(0L)
        runtime.submit(GraphicsDataEvent.SceneVisibilityChanged(false), 1L)

        val frame = runtime.prepareFrame(16_000_000L, viewport, nodes)

        assertFalse(frame.shouldRender)
        assertEquals(1L, frame.framePacket.time.frameIndex)
        runtime.close()
    }

    @Test
    fun pauseAndResumePreserveElapsedTimeWithoutLargeDelta() {
        val runtime = GraphicsRuntime()
        runtime.start(0L)
        val first = runtime.prepareFrame(100_000_000L, viewport, nodes)
        runtime.pause()

        assertEquals(GraphicsRuntimeLifecycle.PAUSED, runtime.lifecycle())
        runtime.resume(5_000_000_000L)
        val resumed = runtime.prepareFrame(5_016_000_000L, viewport, nodes)

        assertEquals(first.framePacket.time.elapsedSeconds, resumed.framePacket.time.elapsedSeconds - 0.016, 0.000001)
        assertEquals(0.016, resumed.framePacket.time.deltaSeconds, 0.000001)
        runtime.close()
    }

    @Test
    fun stoppedRuntimeCanStartAgainAndRetainsClock() {
        val runtime = GraphicsRuntime()
        runtime.start(0L)
        runtime.prepareFrame(50_000_000L, viewport, nodes)
        runtime.stop()
        runtime.start(1_000_000_000L)

        val frame = runtime.prepareFrame(1_016_000_000L, viewport, nodes)

        assertEquals(0.066, frame.framePacket.time.elapsedSeconds, 0.000001)
        runtime.close()
    }

    @Test(expected = IllegalStateException::class)
    fun frameCannotBePreparedBeforeStart() {
        GraphicsRuntime().prepareFrame(0L, viewport, nodes)
    }
}
