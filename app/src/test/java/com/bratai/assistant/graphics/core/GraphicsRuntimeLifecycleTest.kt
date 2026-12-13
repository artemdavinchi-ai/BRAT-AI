package com.bratai.assistant.graphics.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphicsRuntimeLifecycleTest {
    @Test
    fun renderingRequiresResumedActivityAndReadySurface() {
        val lifecycle = GraphicsRuntimeLifecycle()

        assertFalse(lifecycle.canRender)
        lifecycle.onActivityResumed()
        assertFalse(lifecycle.canRender)
        lifecycle.onSurfaceReady()
        assertTrue(lifecycle.canRender)
    }

    @Test
    fun repeatedResumeAndSurfaceReadyEventsDoNotCreateMultiplePendingFrames() {
        val lifecycle = GraphicsRuntimeLifecycle()
        lifecycle.onActivityResumed()
        lifecycle.onSurfaceReady()

        assertTrue(lifecycle.tryScheduleFrame())
        assertFalse(lifecycle.tryScheduleFrame())

        lifecycle.onActivityResumed()
        lifecycle.onSurfaceReady()
        assertFalse(lifecycle.tryScheduleFrame())
        assertTrue(lifecycle.hasPendingFrameCallback)
    }

    @Test
    fun pauseCancelsPendingFrameAndPreventsRendering() {
        val lifecycle = GraphicsRuntimeLifecycle()
        lifecycle.onActivityResumed()
        lifecycle.onSurfaceReady()
        assertTrue(lifecycle.tryScheduleFrame())

        lifecycle.onActivityPaused()

        assertFalse(lifecycle.canRender)
        assertFalse(lifecycle.hasPendingFrameCallback)
        assertFalse(lifecycle.onFrameCallbackDelivered())
        assertFalse(lifecycle.tryScheduleFrame())
    }

    @Test
    fun surfaceLossStopsRenderingUntilSurfaceIsReadyAgain() {
        val lifecycle = GraphicsRuntimeLifecycle()
        lifecycle.onActivityResumed()
        lifecycle.onSurfaceReady()
        assertTrue(lifecycle.tryScheduleFrame())
        assertTrue(lifecycle.onFrameCallbackDelivered())

        lifecycle.onSurfaceUnavailable()

        assertFalse(lifecycle.canRender)
        assertFalse(lifecycle.tryScheduleFrame())
        lifecycle.onSurfaceReady()
        assertTrue(lifecycle.canRender)
        assertTrue(lifecycle.tryScheduleFrame())
    }

    @Test
    fun shutdownIsTerminalAndCancelsPendingFrame() {
        val lifecycle = GraphicsRuntimeLifecycle()
        lifecycle.onActivityResumed()
        lifecycle.onSurfaceReady()
        assertTrue(lifecycle.tryScheduleFrame())

        lifecycle.onShutdown()

        assertFalse(lifecycle.canRender)
        assertFalse(lifecycle.hasPendingFrameCallback)
        assertFalse(lifecycle.onFrameCallbackDelivered())
        assertFalse(lifecycle.tryScheduleFrame())
    }

    @Test
    fun deliveredCallbackReleasesSchedulingGateBeforeNextFrame() {
        val lifecycle = GraphicsRuntimeLifecycle()
        lifecycle.onActivityResumed()
        lifecycle.onSurfaceReady()

        assertTrue(lifecycle.tryScheduleFrame())
        assertTrue(lifecycle.onFrameCallbackDelivered())
        assertFalse(lifecycle.hasPendingFrameCallback)
        assertTrue(lifecycle.tryScheduleFrame())
    }
}
