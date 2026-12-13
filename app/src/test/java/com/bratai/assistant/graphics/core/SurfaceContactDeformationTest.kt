package com.bratai.assistant.graphics.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class SurfaceContactDeformationTest {
    private val parameters = OrbGeometryParameters(
        organicity = 0.75f,
        primaryDeformation = 0.055f,
        secondaryDeformation = 0.02f,
        silhouetteStability = 0.65f
    )

    @Test
    fun contactIndentationChangesTheActualMeshThroughShapeDynamics() {
        val elapsed = 2.0
        val base = OrganicOrbMeshGenerator.generate(
            latitudeSegments = 48,
            longitudeSegments = 64,
            elapsedSeconds = elapsed,
            parameters = parameters,
            calculateNormals = false
        )
        val camera = CameraOrbitResolver.resolve(0.0, 0.0, 3f)
        val snapshot = SurfaceGeometrySnapshot.fromMesh(base, 1L, elapsed)
        val hit = OrbHitTester.intersectSurface(
            50f, 50f, ViewportSize(100, 100), camera, Matrix4x4.IDENTITY, snapshot
        )!!

        val contact = SurfaceContact(
            triangleIndex = hit.triangleIndex,
            barycentricA = hit.barycentricA,
            barycentricB = hit.barycentricB,
            barycentricC = hit.barycentricC,
            localPosition = hit.localPosition,
            radius = 0.32f,
            maximumIndentation = 0.075f
        )
        val pressed = OrganicOrbMeshGenerator.generate(
            latitudeSegments = 48,
            longitudeSegments = 64,
            elapsedSeconds = elapsed,
            parameters = parameters,
            calculateNormals = false,
            surfaceContact = contact
        )

        val triangle = hit.triangleIndex * 3
        val triangleIndices = base.copyIndices()
        val vertices = listOf(
            triangleIndices[triangle],
            triangleIndices[triangle + 1],
            triangleIndices[triangle + 2]
        )
        val mostInfluencedVertex = vertices.maxBy { vertex ->
            val p = base.positionAt(vertex)
            val dx = p.x - hit.localPosition.x
            val dy = p.y - hit.localPosition.y
            val dz = p.z - hit.localPosition.z
            -(dx * dx + dy * dy + dz * dz)
        }
        val before = base.positionAt(mostInfluencedVertex)
        val after = pressed.positionAt(mostInfluencedVertex)
        val beforeRadius = sqrt(before.x * before.x + before.y * before.y + before.z * before.z)
        val afterRadius = sqrt(after.x * after.x + after.y * after.y + after.z * after.z)

        assertTrue("The contacted surface vertex must move inward", afterRadius < beforeRadius)
        assertTrue("Contact must change more than a bookkeeping event", before != after)
    }

    @Test
    fun contactCreatesRaisedShoulderAroundTheCompressedCore() {
        val elapsed = 2.0
        val base = OrganicOrbMeshGenerator.generate(
            latitudeSegments = 48,
            longitudeSegments = 64,
            elapsedSeconds = elapsed,
            parameters = parameters,
            calculateNormals = false
        )
        val hit = OrbHitTester.intersectSurface(
            50f, 50f, ViewportSize(100, 100),
            CameraOrbitResolver.resolve(0.0, 0.0, 3f),
            Matrix4x4.IDENTITY,
            SurfaceGeometrySnapshot.fromMesh(base, 1L, elapsed)
        )!!
        val contact = SurfaceContact(
            hit.triangleIndex, hit.barycentricA, hit.barycentricB, hit.barycentricC,
            hit.localPosition
        )
        val pressed = OrganicOrbMeshGenerator.generate(
            latitudeSegments = 48,
            longitudeSegments = 64,
            elapsedSeconds = elapsed,
            parameters = parameters,
            calculateNormals = false,
            surfaceContact = contact
        )

        val raisedShoulderExists = (0 until base.vertexCount).any { vertex ->
            val before = base.positionAt(vertex)
            val after = pressed.positionAt(vertex)
            val dx = before.x - hit.localPosition.x
            val dy = before.y - hit.localPosition.y
            val dz = before.z - hit.localPosition.z
            val distance = sqrt(dx * dx + dy * dy + dz * dz)
            val beforeRadius = sqrt(before.x * before.x + before.y * before.y + before.z * before.z)
            val afterRadius = sqrt(after.x * after.x + after.y * after.y + after.z * after.z)
            distance in 0.245f..0.30f && afterRadius > beforeRadius + 0.0001f
        }
        assertTrue("Compressed material should form a raised shoulder", raisedShoulderExists)
    }

    @Test
    fun contactInfluenceDoesNotDeformDistantOppositePole() {
        val elapsed = 1.0
        val base = OrganicOrbMeshGenerator.generate(
            latitudeSegments = 32,
            longitudeSegments = 48,
            elapsedSeconds = elapsed,
            parameters = parameters,
            calculateNormals = false
        )
        val snapshot = SurfaceGeometrySnapshot.fromMesh(base, 1L, elapsed)
        val hit = OrbHitTester.intersectSurface(
            50f, 50f, ViewportSize(100, 100),
            CameraOrbitResolver.resolve(0.0, 0.0, 3f),
            Matrix4x4.IDENTITY,
            snapshot
        )!!
        val contact = SurfaceContact(
            hit.triangleIndex, hit.barycentricA, hit.barycentricB, hit.barycentricC,
            hit.localPosition, radius = 0.25f
        )
        val pressed = OrganicOrbMeshGenerator.generate(
            latitudeSegments = 32,
            longitudeSegments = 48,
            elapsedSeconds = elapsed,
            parameters = parameters,
            calculateNormals = false,
            surfaceContact = contact
        )
        val oppositePole = base.vertexCount - 1
        assertEquals(base.positionAt(oppositePole), pressed.positionAt(oppositePole))
    }

    @Test
    fun releasedContactReturnsToBaselineGeometry() {
        val elapsed = 3.0
        val base = OrganicOrbMeshGenerator.generate(
            latitudeSegments = 24,
            longitudeSegments = 32,
            elapsedSeconds = elapsed,
            parameters = parameters,
            calculateNormals = false
        )
        val hit = OrbHitTester.intersectSurface(
            50f, 50f, ViewportSize(100, 100),
            CameraOrbitResolver.resolve(0.0, 0.0, 3f),
            Matrix4x4.IDENTITY,
            SurfaceGeometrySnapshot.fromMesh(base, 1L, elapsed)
        )!!
        val released = SurfaceContact(
            hit.triangleIndex, hit.barycentricA, hit.barycentricB, hit.barycentricC,
            hit.localPosition, releasedAtSeconds = 0.0
        )
        val recovered = OrganicOrbMeshGenerator.generate(
            latitudeSegments = 24,
            longitudeSegments = 32,
            elapsedSeconds = elapsed,
            parameters = parameters,
            calculateNormals = false,
            surfaceContact = released
        )
        assertEquals(base.positionAt(0), recovered.positionAt(0))
        assertEquals(base.positionAt(base.vertexCount / 2), recovered.positionAt(base.vertexCount / 2))
    }

    @Test
    fun duplicatedUvSeamVerticesAreConnectedInSurfaceTopology() {
        val mesh = OrganicOrbMeshGenerator.generate(
            latitudeSegments = 16,
            longitudeSegments = 24,
            elapsedSeconds = 0.0,
            parameters = parameters,
            calculateNormals = false
        )
        val firstSeamVertex = 1
        val duplicateSeamVertex = 1 + mesh.longitudeSegments
        assertTrue(mesh.topology.neighborsAt(firstSeamVertex).contains(duplicateSeamVertex))
        assertTrue(mesh.topology.neighborsAt(duplicateSeamVertex).contains(firstSeamVertex))
    }

    @Test
    fun contactReleaseStrengthFadesSmoothly() {
        val contact = SurfaceContact(
            triangleIndex = 0,
            barycentricA = 1f,
            barycentricB = 0f,
            barycentricC = 0f,
            localPosition = Vector3(0f, 1f, 0f)
        ).releaseAt(1.0)

        assertEquals(1f, contact.strengthAt(1.0), 0.0001f)
        assertTrue(contact.strengthAt(1.1) < contact.strengthAt(1.0))
        assertEquals(0f, contact.strengthAt(1.95), 0.0001f)
    }
}
