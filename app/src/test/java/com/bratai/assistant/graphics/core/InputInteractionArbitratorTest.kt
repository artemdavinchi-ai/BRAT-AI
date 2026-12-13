package com.bratai.assistant.graphics.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InputInteractionArbitratorTest {
    @Test
    fun stationaryTapOnEntityProducesContactIntentWithoutCameraMotion() {
        val arbiter = InputInteractionArbitrator()
        arbiter.onPointerDown(7, 120f, 240f, 100L, hitEntity = true)

        assertEquals(GestureOwner.ENTITY_CONTACT, arbiter.currentOwner())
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
    fun dragStartingOnEntityRemainsEntityOwnedAndNeverProducesCameraOrbit() {
        val arbiter = InputInteractionArbitrator(dragThresholdPx = 10f)
        arbiter.onPointerDown(1, 100f, 100f, 0L, hitEntity = true)

        assertTrue(arbiter.onPointerMove(1, 106f, 102f).isEmpty())
        assertTrue(arbiter.onPointerMove(1, 112f, 104f).isEmpty())
        assertEquals(GestureOwner.ENTITY_CONTACT, arbiter.currentOwner())

        // An entity swipe is not misreported as a tap.
        assertTrue(arbiter.onPointerUp(1, 117f, 101f, 80L).isEmpty())
        assertEquals(GestureOwner.NONE, arbiter.currentOwner())
    }

    @Test
    fun everyMovementDirectionFromEntityRemainsCaptured() {
        val movements = listOf(
            20f to 0f,
            -20f to 0f,
            0f to 20f,
            0f to -20f,
            14f to 14f,
            20f to 2f
        )

        movements.forEachIndexed { index, (dx, dy) ->
            val arbiter = InputInteractionArbitrator(dragThresholdPx = 8f)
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

            assertTrue("Movement $index must remain entity-owned", intents.isEmpty())
            assertEquals(GestureOwner.ENTITY_CONTACT, arbiter.currentOwner())
        }
    }

    @Test
    fun entityCapturePersistsWhenPointerLeavesAndReentersOrbBounds() {
        val arbiter = InputInteractionArbitrator(dragThresholdPx = 8f)
        arbiter.onPointerDown(21, 100f, 100f, 0L, hitEntity = true)

        assertTrue(arbiter.onPointerMove(21, 112f, 100f).isEmpty())
        assertTrue(arbiter.onPointerMove(21, 192f, 100f).isEmpty())
        assertTrue(arbiter.onPointerMove(21, 104f, 101f).isEmpty())
        assertEquals(GestureOwner.ENTITY_CONTACT, arbiter.currentOwner())
    }

    @Test
    fun dragOutsideEntityResolvesToCameraOrbit() {
        val arbiter = InputInteractionArbitrator()
        arbiter.onPointerDown(2, 20f, 20f, 0L, hitEntity = false)

        val result = arbiter.onPointerMove(2, 40f, 25f)

        assertEquals(
            listOf(InputInteractionIntent.CameraOrbitDelta(20f, 5f)),
            result
        )
        assertEquals(GestureOwner.CAMERA_ORBIT, arbiter.currentOwner())
    }

    @Test
    fun movementAtOrBelowThresholdDoesNotPrematurelyClaimCamera() {
        val arbiter = InputInteractionArbitrator(dragThresholdPx = 12f)
        arbiter.onPointerDown(3, 0f, 0f, 0L, hitEntity = false)

        assertTrue(arbiter.onPointerMove(3, 7f, 8f).isEmpty())
        assertEquals(GestureOwner.UNDECIDED, arbiter.currentOwner())
        assertEquals(
            GestureOwner.NONE,
            run {
                arbiter.onPointerUp(3, 7f, 8f, 10L)
                arbiter.currentOwner()
            }
        )
    }

    @Test
    fun secondPointerTemporarilyTransfersRecognizerToMultiPointer() {
        val arbiter = InputInteractionArbitrator()
        arbiter.onPointerDown(1, 0f, 0f, 0L, hitEntity = true)
        arbiter.onPointerDown(2, 10f, 10f, 5L, hitEntity = true)

        assertEquals(GestureOwner.MULTI_POINTER, arbiter.currentOwner())
        assertTrue(arbiter.onPointerMove(1, 30f, 30f).isEmpty())
        assertTrue(arbiter.onPointerUp(1, 30f, 30f, 100L).isEmpty())
        assertEquals(GestureOwner.NONE, arbiter.currentOwner())
    }

    @Test
    fun pointerHandoffPreservesEntityCaptureAfterPinch() {
        val arbiter = InputInteractionArbitrator()
        arbiter.onPointerDown(1, 100f, 100f, 0L, hitEntity = true)
        arbiter.onPointerDown(2, 120f, 100f, 5L, hitEntity = false)

        assertEquals(GestureOwner.MULTI_POINTER, arbiter.currentOwner())
        assertTrue(arbiter.isEntityGestureCaptured())
        arbiter.onPointerHandoff(1, 108f, 100f, 50L)

        assertEquals(GestureOwner.ENTITY_CONTACT, arbiter.currentOwner())
        assertTrue(arbiter.isEntityGestureCaptured())
        assertTrue(arbiter.onPointerMove(1, 300f, 100f).isEmpty())
        assertEquals(GestureOwner.ENTITY_CONTACT, arbiter.currentOwner())
        assertTrue(arbiter.onPointerUp(1, 300f, 100f, 100L).isEmpty())
    }

    @Test
    fun pointerHandoffPreservesCameraCaptureForGestureStartedOutsideEntity() {
        val arbiter = InputInteractionArbitrator()
        arbiter.onPointerDown(1, 10f, 10f, 0L, hitEntity = false)
        assertEquals(
            listOf(InputInteractionIntent.CameraOrbitDelta(20f, 0f)),
            arbiter.onPointerMove(1, 30f, 10f)
        )
        arbiter.onPointerDown(2, 40f, 10f, 5L, hitEntity = false)

        arbiter.onPointerHandoff(1, 35f, 10f, 50L)
        assertEquals(GestureOwner.CAMERA_ORBIT, arbiter.currentOwner())
        assertTrue(!arbiter.isEntityGestureCaptured())
        assertEquals(
            listOf(InputInteractionIntent.CameraOrbitDelta(5f, 0f)),
            arbiter.onPointerMove(1, 40f, 10f)
        )
    }

    @Test
    fun cancellationReleasesOwnershipAndPreventsStaleEvents() {
        val arbiter = InputInteractionArbitrator()
        arbiter.onPointerDown(9, 0f, 0f, 0L, hitEntity = true)
        arbiter.onCancel()

        assertEquals(GestureOwner.NONE, arbiter.currentOwner())
        assertTrue(!arbiter.isEntityGestureCaptured())
        assertTrue(arbiter.onPointerMove(9, 50f, 50f).isEmpty())
        assertTrue(arbiter.onPointerUp(9, 50f, 50f, 100L).isEmpty())
    }

    @Test
    fun unrelatedPointerCannotStealOrFinishActiveGesture() {
        val arbiter = InputInteractionArbitrator()
        arbiter.onPointerDown(4, 0f, 0f, 0L, hitEntity = true)

        assertTrue(arbiter.onPointerMove(5, 50f, 50f).isEmpty())
        assertTrue(arbiter.onPointerUp(5, 50f, 50f, 100L).isEmpty())
        assertEquals(GestureOwner.ENTITY_CONTACT, arbiter.currentOwner())
    }
}
