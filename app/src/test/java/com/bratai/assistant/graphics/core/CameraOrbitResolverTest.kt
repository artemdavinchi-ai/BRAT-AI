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
    fun cameraAlwaysLooksAtTargetAfterOrbitRotation() {
        val cases = listOf(
            0.7 to 0.35,
            -1.2 to -0.6,
            2.4 to 0.9,
            -2.0 to 0.2
        )
        for ((yaw, pitch) in cases) {
            val target = Vector3(12.5f, -4.25f, 8.75f)
            val camera = CameraOrbitResolver.resolve(yaw, pitch, 4.2f, target)
            val state = CameraSpatialResolver.resolve(camera, ViewportSize(1080, 2400))
            val dx = camera.position.x - target.x
            val dy = camera.position.y - target.y
            val dz = camera.position.z - target.z
            val distance = sqrt(dx * dx + dy * dy + dz * dz)
            assertEquals(4.2f, distance, 0.0002f)
            val alignment = state.forward.x * (-dx / distance) +
                state.forward.y * (-dy / distance) +
                state.forward.z * (-dz / distance)
            assertTrue("camera must point toward target; alignment=$alignment", alignment > 0.999f)
        }
    }

    @Test
    fun movingTargetTranslatesCameraWithoutChangingRelativeOrbit() {
        val first = CameraOrbitResolver.resolve(0.8, 0.3, 6f, Vector3.ZERO)
        val movedTarget = Vector3(3f, -2f, 5f)
        val moved = CameraOrbitResolver.resolve(0.8, 0.3, 6f, movedTarget)

        assertEquals(movedTarget.x, moved.position.x - first.position.x, 0.0001f)
        assertEquals(movedTarget.y, moved.position.y - first.position.y, 0.0001f)
        assertEquals(movedTarget.z, moved.position.z - first.position.z, 0.0001f)
        assertEquals(first.orientation, moved.orientation)
    }

    @Test
    fun invalidDistanceIsRejected() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            CameraOrbitResolver.resolve(0.0, 0.0, 0f)
        }
    }
}
