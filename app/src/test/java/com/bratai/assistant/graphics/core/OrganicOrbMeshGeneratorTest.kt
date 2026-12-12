package com.bratai.assistant.graphics.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.math.sqrt

class OrganicOrbMeshGeneratorTest {
    @Test
    fun generatesExpectedClosedSphereTopologyAndCounts() {
        val latitude = 12
        val longitude = 16
        val mesh = OrganicOrbMeshGenerator.generate(latitude, longitude)

        assertEquals(2 + (latitude - 1) * (longitude + 1), mesh.vertexCount)
        assertEquals(longitude * 6 * (latitude - 1), mesh.indexCount)
        assertEquals(mesh.indexCount / 3, mesh.triangleCount)
        assertEquals(latitude, mesh.latitudeSegments)
        assertEquals(longitude, mesh.longitudeSegments)
    }

    @Test
    fun everyIndexIsWithinVertexRangeAndEveryTriangleFacesOutwards() {
        val mesh = OrganicOrbMeshGenerator.generate(
            latitudeSegments = 16,
            longitudeSegments = 24,
            parameters = OrbGeometryParameters(
                organicity = 0.9f,
                primaryDeformation = 0.08f,
                secondaryDeformation = 0.04f,
                silhouetteStability = 0.3f
            )
        )
        val indices = mesh.copyIndices()

        assertEquals(0, indices.size % 3)
        indices.forEach { assertTrue(it in 0 until mesh.vertexCount) }

        for (triangle in indices.indices step 3) {
            val a = mesh.positionAt(indices[triangle])
            val b = mesh.positionAt(indices[triangle + 1])
            val c = mesh.positionAt(indices[triangle + 2])
            val ab = subtract(b, a)
            val ac = subtract(c, a)
            val faceNormal = cross(ab, ac)
            val center = Vector3(
                (a.x + b.x + c.x) / 3f,
                (a.y + b.y + c.y) / 3f,
                (a.z + b.z + c.z) / 3f
            )
            val areaSquared = dot(faceNormal, faceNormal)
            assertTrue("Triangle must not be degenerate", areaSquared > 1e-12f)
            assertTrue("Triangle winding must face outwards", dot(faceNormal, center) > 0f)
        }
    }

    @Test
    fun generatedNormalsAreFiniteUnitLengthAndOutward() {
        val mesh = OrganicOrbMeshGenerator.generate(12, 16, elapsedSeconds = 4.5)
        for (index in 0 until mesh.vertexCount) {
            val position = mesh.positionAt(index)
            val normal = mesh.normalAt(index)
            val normalLength = sqrt(dot(normal, normal))
            assertTrue(normal.x.isFinite() && normal.y.isFinite() && normal.z.isFinite())
            assertEquals(1f, normalLength, 0.002f)
            assertTrue(dot(position, normal) > 0f)
        }
    }

    @Test
    fun seamHasMatchingPositionsAndNormalsButDifferentUv() {
        val latitude = 10
        val longitude = 20
        val mesh = OrganicOrbMeshGenerator.generate(latitude, longitude)
        val firstRing = 1
        val ringStride = longitude + 1

        for (ring in 0 until latitude - 1) {
            val first = firstRing + ring * ringStride
            val seam = first + longitude
            assertVectorEquals(mesh.positionAt(first), mesh.positionAt(seam))
            assertVectorEquals(mesh.normalAt(first), mesh.normalAt(seam))
            assertEquals(0f, mesh.uvAt(first).first, 0f)
            assertEquals(1f, mesh.uvAt(seam).first, 0f)
        }
    }

    @Test
    fun zeroDeformationProducesAUnitSphereAndUvCoordinatesStayInRange() {
        val parameters = OrbGeometryParameters(
            organicity = 0f,
            primaryDeformation = 0f,
            secondaryDeformation = 0f,
            silhouetteStability = 1f
        )
        val mesh = OrganicOrbMeshGenerator.generate(12, 16, parameters = parameters)
        for (index in 0 until mesh.vertexCount) {
            assertEquals(1f, sqrt(dot(mesh.positionAt(index), mesh.positionAt(index))), 0.001f)
            val (u, v) = mesh.uvAt(index)
            assertTrue(u in 0f..1f)
            assertTrue(v in 0f..1f)
        }
    }

    @Test
    fun deformationChangesSurfaceWithoutChangingTopology() {
        val round = OrganicOrbMeshGenerator.generate(
            12, 16,
            parameters = OrbGeometryParameters(
                organicity = 0f,
                primaryDeformation = 0f,
                secondaryDeformation = 0f,
                silhouetteStability = 1f
            )
        )
        val organic = OrganicOrbMeshGenerator.generate(
            12, 16,
            elapsedSeconds = 2.0,
            parameters = OrbGeometryParameters(
                organicity = 1f,
                primaryDeformation = 0.12f,
                secondaryDeformation = 0.06f,
                silhouetteStability = 0f
            )
        )
        assertEquals(round.vertexCount, organic.vertexCount)
        assertEquals(round.indexCount, organic.indexCount)
        assertNotEquals(round.positionAt(30), organic.positionAt(30))
    }

    @Test
    fun rejectsInvalidTessellation() {
        assertThrows(IllegalArgumentException::class.java) {
            OrganicOrbMeshGenerator.generate(latitudeSegments = 2)
        }
        assertThrows(IllegalArgumentException::class.java) {
            OrganicOrbMeshGenerator.generate(longitudeSegments = 513)
        }
    }

    @Test
    fun returnedBuffersAreDefensiveCopies() {
        val mesh = OrganicOrbMeshGenerator.generate(6, 8)
        val vertices = mesh.copyInterleavedVertices()
        val indices = mesh.copyIndices()
        vertices[0] = 999f
        indices[0] = 999

        assertNotEquals(999f, mesh.positionAt(0).x)
        assertNotEquals(999, mesh.copyIndices()[0])
    }

    private fun assertVectorEquals(expected: Vector3, actual: Vector3) {
        assertEquals(expected.x, actual.x, 0.00001f)
        assertEquals(expected.y, actual.y, 0.00001f)
        assertEquals(expected.z, actual.z, 0.00001f)
    }

    private fun subtract(a: Vector3, b: Vector3) =
        Vector3(a.x - b.x, a.y - b.y, a.z - b.z)

    private fun cross(a: Vector3, b: Vector3) = Vector3(
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x
    )

    private fun dot(a: Vector3, b: Vector3) =
        a.x * b.x + a.y * b.y + a.z * b.z
}
