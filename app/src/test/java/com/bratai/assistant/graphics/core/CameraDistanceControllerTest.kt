package com.bratai.assistant.graphics.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class CameraDistanceControllerTest {
    @Test
    fun pinchOutMovesCameraCloser() {
        val camera = CameraDistanceController()
        camera.zoomBy(2f)
        assertEquals(2.1f, camera.targetDistance, 0.0001f)
        assertTrue(camera.update(1.0) < 4.2f)
    }

    @Test
    fun pinchInMovesCameraFurtherAway() {
        val camera = CameraDistanceController()
        camera.zoomBy(0.5f)
        assertEquals(8.4f, camera.targetDistance, 0.0001f)
    }

    @Test
    fun distanceIsClampedToConfiguredBounds() {
        val camera = CameraDistanceController()
        camera.zoomBy(100f)
        assertEquals(camera.minimumDistance, camera.targetDistance, 0f)
        camera.zoomBy(0.0001f)
        assertEquals(camera.maximumDistance, camera.targetDistance, 0f)
    }

    @Test
    fun smoothingConvergesAndIsFrameRateIndependentInDirection() {
        val camera = CameraDistanceController()
        camera.zoomBy(2f)
        val afterFrame = camera.update(1.0 / 60.0)
        assertTrue(afterFrame < 4.2f)
        assertTrue(afterFrame > camera.targetDistance)
        repeat(120) { camera.update(1.0 / 60.0) }
        assertEquals(camera.targetDistance, camera.currentDistance, 0.001f)
    }

    @Test
    fun rejectsInvalidZoomAndDelta() {
        val camera = CameraDistanceController()
        assertThrows(IllegalArgumentException::class.java) { camera.zoomBy(0f) }
        assertThrows(IllegalArgumentException::class.java) { camera.update(-0.1) }
    }
}
