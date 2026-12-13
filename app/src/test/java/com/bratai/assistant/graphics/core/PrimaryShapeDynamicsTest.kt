package com.bratai.assistant.graphics.core

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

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

        // No user pressure: the primary mechanism, not the user layer, owns recovery.
        dynamics.advance(mesh, null, 1f / 60f)
        val immediatelyAfterRelease = abs(dynamics.displacementAt(vertex))
        repeat(90) { dynamics.advance(mesh, null, 1f / 60f) }
        val settled = abs(dynamics.displacementAt(vertex))

        assertTrue("Release must preserve the body's state and momentum",
            immediatelyAfterRelease > 0f)
        assertTrue("The viscous body must gradually return toward its rest shape",
            settled < immediatelyAfterRelease)
    }

    @Test
    fun movingContactLeavesResidualIndentationAtThePreviousPathLocation() {
        val mesh = OrganicOrbMeshGenerator.generate(
            latitudeSegments = 24,
            longitudeSegments = 32,
            calculateNormals = true
        )
        val dynamics = PrimaryShapeDynamics()
        val firstContact = UserDeformationInput(
            localPosition = Vector3(0f, 0f, 1f),
            radius = 0.62f,
            indentation = 0.14f
        )
        val secondContact = UserDeformationInput(
            localPosition = Vector3(0f, 0f, -1f),
            radius = 0.62f,
            indentation = 0.14f
        )
        val firstPathVertex = nearestVertex(mesh, firstContact.localPosition)

        dynamics.advance(mesh, firstContact, 1f / 30f)
        val trailAtFirstLocation = dynamics.trailDisplacementAt(firstPathVertex)
        dynamics.advance(mesh, secondContact, 1f / 30f)
        val trailAfterMovingAway = dynamics.trailDisplacementAt(firstPathVertex)

        assertTrue("An active contact must deposit a residual trail", trailAtFirstLocation < -0.001f)
        assertTrue("Moving the contact must not erase the previous path location",
            trailAfterMovingAway < -0.001f)
    }

    @Test
    fun queuedPointerSamplesPreserveIntermediateContactLocations() {
        val mesh = OrganicOrbMeshGenerator.generate(
            latitudeSegments = 24,
            longitudeSegments = 32,
            calculateNormals = true
        )
        val dynamics = PrimaryShapeDynamics()
        val first = UserDeformationInput(localPosition = Vector3(0f, 0f, 1f))
        val second = UserDeformationInput(localPosition = Vector3(0f, 0f, -1f))
        val firstPathVertex = nearestVertex(mesh, first.localPosition)

        dynamics.advanceWithTrailSamples(
            restMesh = mesh,
            userInput = second,
            deltaSeconds = 1f / 30f,
            trailSamples = listOf(
                ContactTrailSample(first, 1f / 60f),
                ContactTrailSample(second, 1f / 60f)
            )
        )

        assertTrue("Intermediate pointer samples must contribute to the residual path",
            dynamics.trailDisplacementAt(firstPathVertex) < -0.001f)
    }

    @Test
    fun residualTrailDecaysAfterContactStops() {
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
        val vertex = nearestVertex(mesh, input.localPosition)

        repeat(10) { dynamics.advance(mesh, input, 1f / 60f) }
        val trailWhilePressed = abs(dynamics.trailDisplacementAt(vertex))
        repeat(90) { dynamics.advance(mesh, null, 1f / 60f) }
        val trailAfterRecovery = abs(dynamics.trailDisplacementAt(vertex))

        assertTrue("Contact must leave a measurable residual state", trailWhilePressed > 0.001f)
        assertTrue("Residual contact memory must fade after release",
            trailAfterRecovery < trailWhilePressed)
    }

    @Test
    fun residualTrailRemainsBoundedDuringLongContact() {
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
        val vertex = nearestVertex(mesh, input.localPosition)

        repeat(600) { dynamics.advance(mesh, input, 1f / 60f) }

        assertTrue("Residual contact memory must stay within its configured bound",
            dynamics.trailDisplacementAt(vertex) >= -0.0751f)
        assertTrue("Residual contact memory must remain inward-only",
            dynamics.trailDisplacementAt(vertex) <= 0f)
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
