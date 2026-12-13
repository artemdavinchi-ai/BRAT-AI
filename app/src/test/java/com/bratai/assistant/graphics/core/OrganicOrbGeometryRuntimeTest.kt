package com.bratai.assistant.graphics.core

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrganicOrbGeometryRuntimeTest {
    @Test
    fun runtimePublishesStableRestSurfaceAndDeformedRenderMesh() {
        OrganicOrbGeometryRuntime(
            latitudeSegments = 24,
            longitudeSegments = 32,
            updateIntervalSeconds = 0.01
        ).use { runtime ->
            val geometry = OrbGeometryParameters(
                organicity = 0f,
                primaryDeformation = 0f,
                secondaryDeformation = 0f
            )
            runtime.initialize(0.0, geometry)
            val initialRevision = runtime.currentRestSurface!!.geometryRevision

            runtime.submitFrame(
                elapsedSeconds = 0.05,
                deltaSeconds = 0.05f,
                geometry = geometry,
                contact = SurfaceContact(
                    triangleIndex = 0,
                    barycentricA = 1f / 3f,
                    barycentricB = 1f / 3f,
                    barycentricC = 1f / 3f,
                    localPosition = Vector3(0f, 0f, 1f),
                    radius = 0.7f,
                    maximumIndentation = 0.18f
                )
            )

            val deadline = System.nanoTime() + 5_000_000_000L
            while (runtime.currentRestSurface!!.geometryRevision == initialRevision &&
                System.nanoTime() < deadline
            ) {
                Thread.sleep(10)
                runtime.consumeCompleted()
            }

            val renderMesh = runtime.currentMesh
            val restSurface = runtime.currentRestSurface
            assertNotNull("Runtime must publish a completed render mesh", renderMesh)
            assertNotNull("Runtime must retain a separate rest surface", restSurface)
            assertTrue(
                "The stable rest-surface revision must advance with the completed geometry",
                restSurface!!.geometryRevision > initialRevision
            )

            val mesh = renderMesh!!
            var maximumDifference = 0f
            for (vertex in 0 until mesh.vertexCount) {
                val rendered = mesh.positionAt(vertex)
                val rest = restSurface.positionAt(vertex)
                val dx = rendered.x - rest.x
                val dy = rendered.y - rest.y
                val dz = rendered.z - rest.z
                maximumDifference = maxOf(maximumDifference, kotlin.math.sqrt(dx * dx + dy * dy + dz * dz))
            }
            assertTrue(
                "User input must reach primary dynamics and alter the render mesh",
                maximumDifference > 0.001f
            )
        }
    }
    @Test
    fun runtimeUsesNormalsFromTheActualOrganicSurface() {
        val mesh = OrganicOrbMeshGenerator.generate(
            latitudeSegments = 24,
            longitudeSegments = 32,
            elapsedSeconds = 0.73,
            parameters = OrbGeometryParameters(
                organicity = 0.85f,
                primaryDeformation = 0.12f,
                secondaryDeformation = 0.07f,
                silhouetteStability = 0.25f
            ),
            calculateNormals = false
        ).withRecomputedNormals()

        var foundNonRadialNormal = false
        for (vertex in 0 until mesh.vertexCount) {
            val position = mesh.positionAt(vertex)
            val normal = mesh.normalAt(vertex)
            val length = kotlin.math.sqrt(
                position.x * position.x + position.y * position.y + position.z * position.z
            )
            val radialDot = (
                position.x * normal.x + position.y * normal.y + position.z * normal.z
                ) / length
            if (radialDot < 0.9995f) {
                foundNonRadialNormal = true
                break
            }
        }
        assertTrue(
            "Primary deformation must follow the actual organic surface normal, not the radius",
            foundNonRadialNormal
        )
    }

}
