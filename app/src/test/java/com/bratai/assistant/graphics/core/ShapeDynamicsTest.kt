package com.bratai.assistant.graphics.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ShapeDynamicsTest {
    @Test
    fun combinedContributionsAreClampedAfterSummation() {
        val constraints = SphericalShapeConstraints(
            maximumInwardDeviation = 0.06f,
            maximumOutwardDeviation = 0.05f
        )

        assertEquals(
            0.05f,
            ShapeDynamicsEvaluator.combineRadialContributions(
                listOf(0.04f, 0.03f, 0.02f),
                constraints
            ),
            0.000001f
        )
        assertEquals(
            -0.06f,
            ShapeDynamicsEvaluator.combineRadialContributions(
                listOf(-0.04f, -0.05f),
                constraints
            ),
            0.000001f
        )
        assertEquals(
            0.01f,
            ShapeDynamicsEvaluator.combineRadialContributions(
                listOf(0.04f, -0.03f),
                constraints
            ),
            0.000001f
        )
    }

    @Test
    fun shapeConstraintsRejectInvalidRangesAndNonFiniteInputs() {
        assertThrows(IllegalArgumentException::class.java) {
            SphericalShapeConstraints(maximumInwardDeviation = 1f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SphericalShapeConstraints(maximumOutwardDeviation = Float.NaN)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ShapeDynamicsEvaluator.combineRadialContributions(listOf(Float.POSITIVE_INFINITY))
        }
    }

    @Test
    fun geometryEvaluatorRespectsConfiguredSphericalEnvelope() {
        val constraints = SphericalShapeConstraints(
            maximumInwardDeviation = 0.015f,
            maximumOutwardDeviation = 0.02f
        )
        val parameters = OrbGeometryParameters(
            organicity = 1f,
            primaryDeformation = 1f,
            secondaryDeformation = 1f,
            silhouetteStability = 0f,
            shapeConstraints = constraints
        )

        for (index in 0 until 128) {
            val angle = index * 0.071f
            val direction = Vector3(
                kotlin.math.cos(angle),
                kotlin.math.sin(angle * 1.7f),
                kotlin.math.sin(angle)
            )
            val sample = OrganicGeometryEvaluator.evaluate(
                direction = direction,
                elapsedSeconds = index * 0.13,
                parameters = parameters
            )
            assertTrue(sample.displacement >= -constraints.maximumInwardDeviation - 0.00001f)
            assertTrue(sample.displacement <= constraints.maximumOutwardDeviation + 0.00001f)
        }
    }

    @Test
    fun directSurfaceLayerMustDeclareSurfaceDomain() {
        assertThrows(IllegalArgumentException::class.java) {
            VisualLayerContract(
                layerId = "bad-reflection",
                domains = setOf(VisualLayerDomain.VIEW_DEPENDENT),
                geometryCoupling = GeometryCoupling.DIRECT_SURFACE
            )
        }

        val reflection = VisualLayerContract(
            layerId = "surface-reflection",
            domains = setOf(
                VisualLayerDomain.SURFACE_BOUND,
                VisualLayerDomain.VIEW_DEPENDENT
            ),
            geometryCoupling = GeometryCoupling.DIRECT_SURFACE
        )
        assertEquals("surface-reflection", reflection.layerId)
    }

    @Test
    fun volumeAndAmbientLayersDoNotRequireSurfaceFrameCoupling() {
        val nebula = VisualLayerContract(
            layerId = "inner-nebula",
            domains = setOf(VisualLayerDomain.VOLUME_BOUND),
            geometryCoupling = GeometryCoupling.NONE
        )
        val particles = VisualLayerContract(
            layerId = "ambient-particles",
            domains = setOf(VisualLayerDomain.WORLD_SPACE, VisualLayerDomain.STATE_COUPLED),
            geometryCoupling = GeometryCoupling.ORB_STATE
        )

        assertEquals(GeometryCoupling.NONE, nebula.geometryCoupling)
        assertEquals(GeometryCoupling.ORB_STATE, particles.geometryCoupling)
    }
}
