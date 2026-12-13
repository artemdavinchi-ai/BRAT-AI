package com.bratai.assistant.graphics.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrbHitTesterTest {
    @Test
    fun centerRayHitsSphereInFrontOfCamera() {
        assertTrue(
            OrbHitTester.hitsSphere(
                screenX = 50f,
                screenY = 50f,
                viewport = ViewportSize(100, 100),
                camera = CameraModel(),
                centerWorld = Vector3.ZERO,
                radius = 1f
            )
        )
    }

    @Test
    fun rayOutsideSphereMisses() {
        assertFalse(
            OrbHitTester.hitsSphere(
                screenX = 0f,
                screenY = 0f,
                viewport = ViewportSize(100, 100),
                camera = CameraModel(),
                centerWorld = Vector3.ZERO,
                radius = 1f
            )
        )
    }

    @Test
    fun hitTestingTracksEntityAwayFromWorldOrigin() {
        val target = Vector3(1.25f, -0.5f, -0.75f)
        val camera = CameraOrbitResolver.resolve(
            yawRadians = 0.4,
            pitchRadians = 0.12,
            distance = 3.2f,
            targetPosition = target
        )

        assertTrue(
            OrbHitTester.hitsSphere(
                screenX = 50f,
                screenY = 50f,
                viewport = ViewportSize(100, 100),
                camera = camera,
                centerWorld = target,
                radius = 1f
            )
        )
    }

    @Test
    fun screenCoordinatesOutsideViewportCannotHit() {
        assertFalse(
            OrbHitTester.hitsSphere(
                screenX = 120f,
                screenY = 50f,
                viewport = ViewportSize(100, 100),
                camera = CameraModel(),
                centerWorld = Vector3.ZERO,
                radius = 1f
            )
        )
    }
}
