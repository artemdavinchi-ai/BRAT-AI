package com.bratai.assistant.graphics.core

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PrimaryShapeDynamicsTest {
    @Test
    fun contactProducesAVisiblePersistentSurfaceDisplacement() {
        val mesh = OrganicOrbMeshGenerator.generate(24, 32, calculateNormals = true)
        val dynamics = PrimaryShapeDynamics()
        val input = UserDeformationInput(
            localPosition = Vector3(0f, 0f, 1f),
            radius = 0.62f,
            indentation = 0.14f
        )

        val pressed = dynamics.advance(mesh, input, 1f / 30f)
        val mostIndented = (0 until mesh.vertexCount).minBy { dynamics.displacementAt(it) }
        assertTrue("Matter solver must respond to pressure", dynamics.displacementAt(mostIndented) < -0.001f)
        assertTrue("Returned geometry must contain the matter response",
            pressed.positionAt(mostIndented) != mesh.positionAt(mostIndented))
    }

    @Test
    fun releasedBodyRetainsMomentumThenGraduallyRecovers() {
        val mesh = OrganicOrbMeshGenerator.generate(24, 32, calculateNormals = true)
        val dynamics = PrimaryShapeDynamics()
        val input = UserDeformationInput(
            localPosition = Vector3(0f, 0f, 1f),
            radius = 0.62f,
            indentation = 0.14f
        )
        repeat(8) { dynamics.advance(mesh, input, 1f / 60f) }
        val vertex = (0 until mesh.vertexCount).minBy { dynamics.displacementAt(it) }

        dynamics.advance(mesh, null, 1f / 60f)
        val immediatelyAfterRelease = abs(dynamics.displacementAt(vertex))
        repeat(90) { dynamics.advance(mesh, null, 1f / 60f) }
        val settled = abs(dynamics.displacementAt(vertex))

        assertTrue("Release must preserve a non-zero body state", immediatelyAfterRelease > 0f)
        assertTrue("The body must relax toward its rest geometry", settled < immediatelyAfterRelease)
    }

    @Test
    fun movingContactDoesNotInstantlyEraseThePreviousContactRegion() {
        val mesh = OrganicOrbMeshGenerator.generate(24, 32, calculateNormals = true)
        val dynamics = PrimaryShapeDynamics()
        val first = UserDeformationInput(Vector3(0f, 0f, 1f), radius = 0.62f, indentation = 0.14f)
        val second = UserDeformationInput(Vector3(0f, 0f, -1f), radius = 0.62f, indentation = 0.14f)
        val firstVertex = nearestVertex(mesh, first.localPosition)

        dynamics.advance(mesh, first, 1f / 30f)
        val firstIndentation = dynamics.displacementAt(firstVertex)
        dynamics.advance(mesh, second, 1f / 30f)
        val afterMovingAway = dynamics.displacementAt(firstVertex)

        assertTrue("The first contact must deform the surface", firstIndentation < -0.001f)
        assertTrue("Previous contact response must persist through inertia", afterMovingAway < -0.001f)
    }

    @Test
    fun queuedPointerSamplesPreserveIntermediateContactLocations() {
        val mesh = OrganicOrbMeshGenerator.generate(24, 32, calculateNormals = true)
        val dynamics = PrimaryShapeDynamics()
        val first = UserDeformationInput(Vector3(0f, 0f, 1f))
        val second = UserDeformationInput(Vector3(0f, 0f, -1f))
        val firstVertex = nearestVertex(mesh, first.localPosition)

        dynamics.advanceWithTrailSamples(
            mesh, second, 1f / 30f,
            listOf(
                ContactTrailSample(first, 1f / 60f),
                ContactTrailSample(second, 1f / 60f)
            )
        )
        assertTrue("Intermediate samples must contribute to the contact path",
            dynamics.displacementAt(firstVertex) < -0.001f)
    }

    @Test
    fun contactResponseRemainsBoundedDuringLongHold() {
        val mesh = OrganicOrbMeshGenerator.generate(24, 32, calculateNormals = true)
        val dynamics = PrimaryShapeDynamics()
        val input = UserDeformationInput(
            localPosition = Vector3(0f, 0f, 1f),
            radius = 0.62f,
            indentation = 0.14f
        )
        repeat(600) { dynamics.advance(mesh, input, 1f / 60f) }
        assertTrue("Long contact must remain bounded",
            (0 until mesh.vertexCount).all { abs(dynamics.displacementAt(it)) <= 0.2801f })
    }

    private fun nearestVertex(mesh: IndexedOrbMesh, point: Vector3): Int =
        (0 until mesh.vertexCount).minBy { index ->
            val position = mesh.positionAt(index)
            val dx = position.x - point.x
            val dy = position.y - point.y
            val dz = position.z - point.z
            dx * dx + dy * dy + dz * dz
        }
}
