package com.bratai.assistant.graphics.core

import org.junit.Assert.assertTrue
import org.junit.Test

class PrimaryShapeDynamicsTest {
    @Test
    fun userDeformationIsAnInputAndPrimaryMechanismOwnsPersistentResponse() {
        val mesh = OrganicOrbMeshGenerator.generate(
            latitudeSegments = 24,
            longitudeSegments = 32,
            calculateNormals = true
        )
        val dynamics = PrimaryShapeDynamics()
        val input = UserDeformationInput(
            localPosition = Vector3(0f, 0f, 1f),
            radius = 0.62f,
            indentation = 0.14f
        )

        val pressed = dynamics.advance(mesh, input, 1f / 30f)
        val mostIndented = (0 until mesh.vertexCount).minBy { dynamics.displacementAt(it) }
        val pressedDisplacement = dynamics.displacementAt(mostIndented)

        assertTrue("Primary dynamics must respond to the user target", pressedDisplacement < -0.001f)
        assertTrue("The returned geometry must contain the primary response",
            pressed.positionAt(mostIndented) != mesh.positionAt(mostIndented))
    }

    @Test
    fun releasedBodyRetainsMomentumThenGraduallyRecovers() {
        val mesh = OrganicOrbMeshGenerator.generate(
            latitudeSegments = 24,
            longitudeSegments = 32,
            calculateNormals = true
        )
        val dynamics = PrimaryShapeDynamics()
        val input = UserDeformationInput(
            localPosition = Vector3(0f, 0f, 1f),
            radius = 0.62f,
            indentation = 0.14f
        )
        repeat(8) { dynamics.advance(mesh, input, 1f / 60f) }
        val vertex = (0 until mesh.vertexCount).minBy { dynamics.displacementAt(it) }
        val beforeRelease = kotlin.math.abs(dynamics.displacementAt(vertex))

        // No user pressure: the primary mechanism, not the user layer, owns recovery.
        dynamics.advance(mesh, null, 1f / 60f)
        val immediatelyAfterRelease = kotlin.math.abs(dynamics.displacementAt(vertex))
        repeat(90) { dynamics.advance(mesh, null, 1f / 60f) }
        val settled = kotlin.math.abs(dynamics.displacementAt(vertex))

        assertTrue("Release must not erase the body's state in one frame",
            immediatelyAfterRelease > 0f && immediatelyAfterRelease < beforeRelease)
        assertTrue("The viscous body must gradually return toward its rest shape",
            settled < immediatelyAfterRelease)
    }
}
