package com.bratai.assistant.graphics.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class CameraOrbitResolverTest {
    @Test
    fun zeroAnglesPreserveDefaultCameraPose() {
        val camera = CameraOrbitResolver.resolve(0.0, 0.0, 3f)
        assertEquals(0f, camera.position.x, 0.0001f)
        assertEquals(0f, camera.position.y, 0.0001f)
        assertEquals(3f, camera.position.z, 0.0001f)
        val state = CameraSpatialResolver.resolve(camera, ViewportSize(1000, 1000))
        assertEquals(0f, state.forward.x, 0.0001f)
        assertEquals(0f, state.forward.y, 0.0001f)
        assertEquals(-1f, state.forward.z, 0.0001f)
    }

    @Test
    fun cameraAlwaysLooksAtOriginAfterOrbitRotation() {
        val cases = listOf(
            0.7 to 0.35,
            -1.2 to -0.6,
            2.4 to 0.9,
            -2.0 to 0.2
        )
        for ((yaw, pitch) in cases) {
            val camera = CameraOrbitResolver.resolve(yaw, pitch, 4.2f)
            val state = CameraSpatialResolver.resolve(camera, ViewportSize(1080, 2400))
            val distance = sqrt(
                camera.position.x * camera.position.x +
                    camera.position.y * camera.position.y +
                    camera.position.z * camera.position.z
            )
            assertEquals(4.2f, distance, 0.0002f)
            val alignment = state.forward.x * (-camera.position.x / distance) +
                state.forward.y * (-camera.position.y / distance) +
                state.forward.z * (-camera.position.z / distance)
            assertTrue("camera must point toward origin; alignment=$alignment", alignment > 0.999f)
        }
    }

    @Test
    fun invalidDistanceIsRejected() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            CameraOrbitResolver.resolve(0.0, 0.0, 0f)
        }
    }
}
