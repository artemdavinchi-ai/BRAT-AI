package com.bratai.assistant.graphics.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class CameraSpatialResolverTest {
    @Test
    fun identityCameraLooksAlongNegativeZWithPositiveYUp() {
        val state = CameraSpatialResolver.resolve(CameraModel(), ViewportSize(1000, 1000))
        assertEquals(Vector3(0f, 0f, -1f), state.forward)
        assertEquals(Vector3(0f, 1f, 0f), state.up)
        assertEquals(1f, state.view[0, 0], 0.0001f)
        assertEquals(1f, state.view[1, 1], 0.0001f)
        assertEquals(1f, state.view[2, 2], 0.0001f)
        assertEquals(-3f, state.view[2, 3], 0.0001f)
    }

    @Test
    fun orientationChangesCameraForwardAndViewMatrix() {
        val half = sqrt(0.5f)
        val rotated = CameraModel(
            orientation = Quaternion(y = half, w = half)
        )
        val state = CameraSpatialResolver.resolve(rotated, ViewportSize(1000, 1000))
        assertEquals(-1f, state.forward.x, 0.0001f)
        assertEquals(0f, state.forward.z, 0.0001f)
        assertNotEquals(Matrix4x4.IDENTITY, state.view)
    }

    @Test
    fun projectionUsesAspectFovAndClipPlanes() {
        val square = CameraSpatialResolver.resolve(CameraModel(), ViewportSize(1000, 1000))
        val wide = CameraSpatialResolver.resolve(CameraModel(), ViewportSize(2000, 1000))
        assertTrue(square.projection[0, 0] > wide.projection[0, 0])
        assertTrue(square.projection[1, 1] > 0f)
        assertTrue(square.projection[2, 2] < -1f)
        assertEquals(-1f, square.projection[3, 2], 0.0001f)
    }

    @Test
    fun viewProjectionIsProjectionTimesView() {
        val state = CameraSpatialResolver.resolve(CameraModel(), ViewportSize(1080, 2400))
        val point = state.viewProjection.transformPoint(Vector3.ZERO)
        assertTrue(point.z in -1f..1f)
    }
}
