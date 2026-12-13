package com.bratai.assistant.graphics.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrbHitTesterTest {
    private fun surface(
        elapsed: Double = 0.0,
        parameters: OrbGeometryParameters = OrbGeometryParameters()
    ) = SurfaceGeometrySnapshot.fromMesh(
        OrganicOrbMeshGenerator.generate(
            latitudeSegments = 48,
            longitudeSegments = 64,
            elapsedSeconds = elapsed,
            parameters = parameters,
            calculateNormals = false
        ),
        geometryRevision = 1L,
        simulationTimeSeconds = elapsed
    )

    @Test
    fun centerRayIntersectsActualTriangleSurface() {
        val camera = CameraOrbitResolver.resolve(0.0, 0.0, 3f)
        val hit = OrbHitTester.intersectSurface(
            50f, 50f, ViewportSize(100, 100), camera,
            Matrix4x4.IDENTITY, surface()
        )
        assertNotNull(hit)
        assertTrue(hit!!.localPosition.z > 0.9f)
        assertTrue(hit.triangleIndex in 0 until surface().triangleCount)
    }

    @Test
    fun rayOutsideActualMeshBoundsMisses() {
        val camera = CameraOrbitResolver.resolve(0.0, 0.0, 3f)
        assertNull(
            OrbHitTester.intersectSurface(
                0f, 0f, ViewportSize(100, 100), camera,
                Matrix4x4.IDENTITY, surface()
            )
        )
    }

    @Test
    fun hitTestingUsesWorldTransformForNonOriginEntity() {
        val target = Vector3(1.25f, -0.5f, -0.75f)
        val camera = CameraOrbitResolver.resolve(0.4, 0.12, 3.2f, target)
        val transform = Matrix4x4.fromTransform(Transform3D(position = target))
        assertTrue(
            OrbHitTester.hitsSurface(
                50f, 50f, ViewportSize(100, 100), camera, transform, surface()
            )
        )
    }

    @Test
    fun hitTestingAccountsForEntityScale() {
        val target = Vector3(0f, 0f, 0f)
        val camera = CameraOrbitResolver.resolve(0.0, 0.0, 3f, target)
        val transform = Matrix4x4.fromTransform(
            Transform3D(scale = Vector3(1.4f, 0.8f, 1.2f))
        )
        assertTrue(
            OrbHitTester.hitsSurface(
                50f, 50f, ViewportSize(100, 100), camera, transform, surface()
            )
        )
    }

    @Test
    fun screenCoordinatesOutsideViewportCannotHit() {
        val camera = CameraOrbitResolver.resolve(0.0, 0.0, 3f)
        assertFalse(
            OrbHitTester.hitsSurface(
                120f, 50f, ViewportSize(100, 100), camera,
                Matrix4x4.IDENTITY, surface()
            )
        )
    }

    @Test
    fun surfaceSnapshotBoundsAreComputedFromDeformedMeshVertices() {
        val mesh = OrganicOrbMeshGenerator.generate(
            latitudeSegments = 16,
            longitudeSegments = 24,
            elapsedSeconds = 3.0,
            parameters = OrbGeometryParameters(
                organicity = 1f,
                primaryDeformation = 0.14f,
                secondaryDeformation = 0.08f,
                silhouetteStability = 0f
            ),
            calculateNormals = false
        )
        val snapshot = SurfaceGeometrySnapshot.fromMesh(mesh, 7L, 3.0)
        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        for (index in 0 until mesh.vertexCount) {
            minX = minOf(minX, mesh.positionAt(index).x)
            maxX = maxOf(maxX, mesh.positionAt(index).x)
        }
        assertEquals(minX, snapshot.bounds.minimum.x, 0f)
        assertEquals(maxX, snapshot.bounds.maximum.x, 0f)
        assertEquals(7L, snapshot.geometryRevision)
        assertEquals(3.0, snapshot.simulationTimeSeconds, 0.0)
        assertEquals(mesh.triangleCount, snapshot.triangleCount)
    }
}
