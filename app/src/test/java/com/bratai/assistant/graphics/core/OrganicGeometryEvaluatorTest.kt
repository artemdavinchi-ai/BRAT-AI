package com.bratai.assistant.graphics.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.math.sqrt

class OrganicGeometryEvaluatorTest {
    @Test
    fun zeroDeformationProducesExactSphereAndRadialNormal() {
        val parameters = OrbGeometryParameters(
            organicity = 0f,
            primaryDeformation = 0f,
            secondaryDeformation = 0f,
            silhouetteStability = 1f
        )
        val direction = Vector3(1f, 2f, -2f)
        val sample = OrganicGeometryEvaluator.evaluate(
            direction = direction,
            elapsedSeconds = 12.5,
            parameters = parameters,
            baseRadius = 2f
        )
        val length = sqrt(9f)
        val expectedPosition = Vector3(2f / length, 4f / length, -4f / length)
        val expectedNormal = Vector3(1f / length, 2f / length, -2f / length)

        assertEquals(expectedPosition.x, sample.position.x, 0.0001f)
        assertEquals(expectedPosition.y, sample.position.y, 0.0001f)
        assertEquals(expectedPosition.z, sample.position.z, 0.0001f)
        assertEquals(expectedNormal.x, sample.normal.x, 0.001f)
        assertEquals(expectedNormal.y, sample.normal.y, 0.001f)
        assertEquals(expectedNormal.z, sample.normal.z, 0.001f)
        assertEquals(0f, sample.displacement, 0.0001f)
    }

    @Test
    fun deformedSurfaceProducesFiniteOutwardUnitNormal() {
        val direction = Vector3(0.37f, 0.81f, -0.44f)
        val sample = OrganicGeometryEvaluator.evaluate(
            direction = direction,
            elapsedSeconds = 3.25,
            parameters = OrbGeometryParameters(
                organicity = 0.9f,
                primaryDeformation = 0.12f,
                secondaryDeformation = 0.06f,
                silhouetteStability = 0.2f
            )
        )
        val normalLength = sqrt(
            sample.normal.x * sample.normal.x +
                sample.normal.y * sample.normal.y +
                sample.normal.z * sample.normal.z
        )
        val directionLength = sqrt(
            direction.x * direction.x + direction.y * direction.y + direction.z * direction.z
        )
        val outwardDot = (
            sample.normal.x * direction.x +
                sample.normal.y * direction.y +
                sample.normal.z * direction.z
            ) / directionLength

        assertTrue(sample.position.x.isFinite())
        assertTrue(sample.position.y.isFinite())
        assertTrue(sample.position.z.isFinite())
        assertTrue(sample.displacement.isFinite())
        assertEquals(1f, normalLength, 0.001f)
        assertTrue("Normal must face outward", outwardDot > 0f)
    }

    @Test
    fun unlitFastPathSkipsNormalSamplingWithoutChangingSurfacePosition() {
        val direction = Vector3(0.37f, 0.81f, -0.44f)
        val parameters = OrbGeometryParameters(
            organicity = 0.9f,
            primaryDeformation = 0.12f,
            secondaryDeformation = 0.06f,
            silhouetteStability = 0.2f
        )
        val full = OrganicGeometryEvaluator.evaluate(
            direction = direction,
            elapsedSeconds = 3.25,
            parameters = parameters,
            calculateNormal = true
        )
        val fast = OrganicGeometryEvaluator.evaluate(
            direction = direction,
            elapsedSeconds = 3.25,
            parameters = parameters,
            calculateNormal = false
        )

        assertEquals(full.position, fast.position)
        assertEquals(full.displacement, fast.displacement, 0f)
        assertEquals(1f, sqrt(
            fast.normal.x * fast.normal.x +
                fast.normal.y * fast.normal.y +
                fast.normal.z * fast.normal.z
        ), 0.001f)
    }

    @Test
    fun surfaceSampleExposesBackendNeutralLocalSpaceContract() {
        val sample = OrganicGeometryEvaluator.evaluate(
            direction = Vector3(3f, 4f, 0f),
            elapsedSeconds = 6.5,
            baseRadius = 2f
        )

        assertEquals(sample.position, sample.positionLocal)
        assertEquals(sample.normal, sample.geometricNormalLocal)
        assertEquals(Vector3(1.2f, 1.6f, 0f), sample.restPositionLocal)
        assertEquals(1f, sqrt(
            sample.surfaceDirectionLocal.x * sample.surfaceDirectionLocal.x +
                sample.surfaceDirectionLocal.y * sample.surfaceDirectionLocal.y +
                sample.surfaceDirectionLocal.z * sample.surfaceDirectionLocal.z
        ), 0.0001f)
        assertEquals(6.5, sample.elapsedSeconds, 0.0)
        assertTrue(sample is SurfaceData)
        assertEquals(null, sample.tangentFrameLocal)
        assertTrue(sample.capabilities.supports(SurfaceAttribute.POSITION_LOCAL))
        assertTrue(sample.capabilities.supports(SurfaceAttribute.REST_POSITION_LOCAL))
        assertTrue(sample.capabilities.supports(SurfaceAttribute.GEOMETRIC_NORMAL_LOCAL))
        assertTrue(sample.capabilities.supports(SurfaceAttribute.DISPLACEMENT))
        assertTrue(sample.capabilities.supports(SurfaceAttribute.ELAPSED_SECONDS))
        assertTrue(!sample.capabilities.supports(SurfaceAttribute.TANGENT_FRAME_LOCAL))
    }

    @Test
    fun surfaceCapabilitiesReportMissingOptionalAttributesExplicitly() {
        val sample = OrganicGeometryEvaluator.evaluate(Vector3(0f, 1f, 0f), 1.0)
        val requested = setOf(
            SurfaceAttribute.POSITION_LOCAL,
            SurfaceAttribute.TANGENT_FRAME_LOCAL
        )

        assertTrue(sample.capabilities.supportsAll(setOf(SurfaceAttribute.POSITION_LOCAL)))
        assertEquals(
            setOf(SurfaceAttribute.TANGENT_FRAME_LOCAL),
            sample.capabilities.missing(requested)
        )
    }

    @Test
    fun surfaceContractDoesNotDependOnSpherePoles() {
        val directions = listOf(
            Vector3(0f, 1f, 0f),
            Vector3(0f, -1f, 0f),
            Vector3(1e-5f, 1f, -1e-5f),
            Vector3(-1e-5f, -1f, 1e-5f)
        )

        directions.forEach { direction ->
            val sample = OrganicGeometryEvaluator.evaluate(direction, 2.0)
            assertTrue(sample.positionLocal.x.isFinite())
            assertTrue(sample.positionLocal.y.isFinite())
            assertTrue(sample.positionLocal.z.isFinite())
            assertTrue(sample.geometricNormalLocal.x.isFinite())
            assertTrue(sample.geometricNormalLocal.y.isFinite())
            assertTrue(sample.geometricNormalLocal.z.isFinite())
            assertTrue(sample.restPositionLocal.y.isFinite())
        }
    }

    @Test
    fun evaluationIsDeterministicForIdenticalInputs() {
        val args = Vector3(0.2f, -0.7f, 0.4f)
        val first = OrganicGeometryEvaluator.evaluate(args, 8.0)
        val second = OrganicGeometryEvaluator.evaluate(args, 8.0)

        assertEquals(first, second)
    }

    @Test
    fun zeroDirectionIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            OrganicGeometryEvaluator.evaluate(Vector3.ZERO, 0.0)
        }
    }

    @Test
    fun invalidRadiusAndTimeAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            OrganicGeometryEvaluator.evaluate(Vector3(1f, 0f, 0f), -1.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            OrganicGeometryEvaluator.evaluate(Vector3(1f, 0f, 0f), 0.0, baseRadius = 0f)
        }
    }
}
