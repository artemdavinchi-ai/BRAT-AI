package com.bratai.assistant.graphics.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InputInteractionArbitratorTest {
    @Test
    fun stationaryTapOnEntityProducesContactIntentWithoutCameraMotion() {
        val arbiter = InputInteractionArbitrator()
        arbiter.onPointerDown(7, 120f, 240f, 100L, hitEntity = true)

        assertTrue(arbiter.onPointerMove(7, 123f, 241f).isEmpty())
        val result = arbiter.onPointerUp(7, 123f, 241f, 260L)

        assertEquals(
            listOf(
                InputInteractionIntent.EntityContactTap(
                    screenX = 123f,
                    screenY = 241f,
                    durationMillis = 160L
                )
            ),
            result
        )
        assertEquals(GestureOwner.NONE, arbiter.currentOwner())
    }

    @Test
    fun dragStartingOnEntityResolvesToCameraOrbitAfterThreshold() {
        val arbiter = InputInteractionArbitrator(dragThresholdPx = 10f)
        arbiter.onPointerDown(1, 100f, 100f, 0L, hitEntity = true)

        assertTrue(arbiter.onPointerMove(1, 106f, 102f).isEmpty())
        val crossing = arbiter.onPointerMove(1, 112f, 104f)

        assertEquals(
            listOf(InputInteractionIntent.CameraOrbitDelta(12f, 4f)),
            crossing
        )
        assertEquals(GestureOwner.CAMERA_ORBIT, arbiter.currentOwner())

        val continued = arbiter.onPointerMove(1, 117f, 101f)
        assertEquals(
            listOf(InputInteractionIntent.CameraOrbitDelta(5f, -3f)),
            continued
        )
        assertTrue(arbiter.onPointerUp(1, 117f, 101f, 80L).isEmpty())
    }

    @Test
    fun anyMovementDirectionInsideEntityBoundsResolvesToCameraOrbit() {
        val movements = listOf(
            20f to 0f,   // center toward right edge
            -20f to 0f,  // center toward left edge
            0f to 20f,   // center toward bottom edge
            0f to -20f,  // center toward top edge
            14f to 14f,  // diagonal
            20f to 2f   // approximately edge-parallel
        )

        movements.forEachIndexed { index, (dx, dy) ->
            val arbiter = InputInteractionArbitrator(dragThresholdPx = 8f)
            // The test represents all starts as hit-tested inside the orb.
            arbiter.onPointerDown(
                pointerId = index,
                x = 100f,
                y = 100f,
                eventTimeMillis = 0L,
                hitEntity = true
            )

            val intents = arbiter.onPointerMove(
                pointerId = index,
                x = 100f + dx,
                y = 100f + dy
            )

            assertEquals(
                "Movement $index should be camera navigation",
                listOf(InputInteractionIntent.CameraOrbitDelta(dx, dy)),
                intents
            )
            assertEquals(GestureOwner.CAMERA_ORBIT, arbiter.currentOwner())
        }
    }

    @Test
    fun cameraOwnershipPersistsAfterPointerLeavesOrbBounds() {
        val arbiter = InputInteractionArbitrator(dragThresholdPx = 8f)
        arbiter.onPointerDown(21, 100f, 100f, 0L, hitEntity = true)

        assertEquals(
            listOf(InputInteractionIntent.CameraOrbitDelta(12f, 0f)),
            arbiter.onPointerMove(21, 112f, 100f)
        )
        assertEquals(
            listOf(InputInteractionIntent.CameraOrbitDelta(80f, 0f)),
            arbiter.onPointerMove(21, 192f, 100f)
        )
        assertEquals(GestureOwner.CAMERA_ORBIT, arbiter.currentOwner())
    }

    @Test
    fun dragOutsideEntityAlsoResolvesToCameraOrbit() {
        val arbiter = InputInteractionArbitrator()
        arbiter.onPointerDown(2, 20f, 20f, 0L, hitEntity = false)

        val result = arbiter.onPointerMove(2, 40f, 25f)

        assertEquals(
            listOf(InputInteractionIntent.CameraOrbitDelta(20f, 5f)),
            result
        )
    }

    @Test
    fun movementAtOrBelowThresholdDoesNotPrematurelyClaimCamera() {
        val arbiter = InputInteractionArbitrator(dragThresholdPx = 12f)
        arbiter.onPointerDown(3, 0f, 0f, 0L, hitEntity = true)

        assertTrue(arbiter.onPointerMove(3, 7f, 8f).isEmpty())
        assertEquals(GestureOwner.UNDECIDED, arbiter.currentOwner())
        assertEquals(
            10L,
            (arbiter.onPointerUp(3, 7f, 8f, 10L).single() as
                InputInteractionIntent.EntityContactTap).durationMillis
        )
    }

    @Test
    fun secondPointerTransfersOwnershipToMultiPointerAndSuppressesTap() {
        val arbiter = InputInteractionArbitrator()
        arbiter.onPointerDown(1, 0f, 0f, 0L, hitEntity = true)
        arbiter.onPointerDown(2, 10f, 10f, 5L, hitEntity = true)

        assertEquals(GestureOwner.MULTI_POINTER, arbiter.currentOwner())
        assertTrue(arbiter.onPointerMove(1, 30f, 30f).isEmpty())
        assertTrue(arbiter.onPointerUp(1, 30f, 30f, 100L).isEmpty())
        assertEquals(GestureOwner.NONE, arbiter.currentOwner())
    }

    @Test
    fun cancellationReleasesOwnershipAndPreventsStaleEvents() {
        val arbiter = InputInteractionArbitrator()
        arbiter.onPointerDown(9, 0f, 0f, 0L, hitEntity = true)
        arbiter.onCancel()

        assertEquals(GestureOwner.NONE, arbiter.currentOwner())
        assertTrue(arbiter.onPointerMove(9, 50f, 50f).isEmpty())
        assertTrue(arbiter.onPointerUp(9, 50f, 50f, 100L).isEmpty())
    }

    @Test
    fun unrelatedPointerCannotStealOrFinishActiveGesture() {
        val arbiter = InputInteractionArbitrator()
        arbiter.onPointerDown(4, 0f, 0f, 0L, hitEntity = true)

        assertTrue(arbiter.onPointerMove(5, 50f, 50f).isEmpty())
        assertTrue(arbiter.onPointerUp(5, 50f, 50f, 100L).isEmpty())
        assertEquals(GestureOwner.UNDECIDED, arbiter.currentOwner())
    }
}
