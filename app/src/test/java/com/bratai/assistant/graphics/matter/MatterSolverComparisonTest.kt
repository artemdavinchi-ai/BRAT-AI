package com.bratai.assistant.graphics.matter

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Runs both isolated matter candidates against identical contact trajectories.
 *
 * The fixture is a closed octahedral boundary with a real interior node and
 * eight tetrahedra. This is still a coarse correctness harness, not a mobile
 * performance benchmark or a material-model acceptance test.
 */
class MatterSolverComparisonTest {
    private data class Scenario(val name: String, val frames: List<List<MatterContact>>)

    private data class Metrics(
        val maximumDisplacement: Float,
        val residualDisplacement: Float,
        val volumeError: Float,
        val kineticEnergy: Float,
        val deformedBoundaryNodeCount: Int,
        val deformedInteriorNodeCount: Int,
        val maximumTetVolumeError: Float,
        val invertedTetCount: Int,
        val elapsedNanos: Long
    )

    private data class Result(val surface: Metrics, val volume: Metrics)

    private data class Geometry(
        val surface: MatterRestSurface,
        val volume: MatterTetrahedralMesh
    )

    private fun geometry(): Geometry {
        val boundaryPositions = listOf(
            MatterVector3(0f, 1f, 0f),   // top
            MatterVector3(1f, 0f, 0f),   // +X
            MatterVector3(0f, 0f, 1f),   // +Z
            MatterVector3(-1f, 0f, 0f),  // -X
            MatterVector3(0f, 0f, -1f),  // -Z
            MatterVector3(0f, -1f, 0f)   // bottom
        )
        // Outward-facing winding is required: contact pressure uses -normal.
        val triangles = intArrayOf(
            0, 2, 1,  0, 3, 2,  0, 4, 3,  0, 1, 4,
            5, 1, 2,  5, 2, 3,  5, 3, 4,  5, 4, 1
        )
        val surfaceTopology = MatterSurfaceTopology(6, triangles)
        val surface = MatterRestSurface(boundaryPositions, surfaceTopology)

        val center = MatterVector3.ZERO
        val volumePositions = boundaryPositions + center
        val volumeBoundary = MatterSurfaceTopology(7, triangles)
        val tetrahedra = intArrayOf(
            6, 0, 1, 2,
            6, 0, 2, 3,
            6, 0, 3, 4,
            6, 0, 4, 1,
            6, 5, 2, 1,
            6, 5, 3, 2,
            6, 5, 4, 3,
            6, 5, 1, 4
        )
        val volume = MatterTetrahedralMesh(volumePositions, tetrahedra, volumeBoundary)
        return Geometry(surface, volume)
    }

    private fun scenarios(surface: MatterRestSurface): List<Scenario> {
        val top = surface.positions[0]
        val offAxis = surface.positions[1]
        val radius = 1.5f
        val pressure = 1f
        val empty = emptyList<MatterContact>()
        val pressTop = listOf(MatterContact(top, radius, pressure))
        val pressOffAxis = listOf(MatterContact(offAxis, radius, pressure))
        return listOf(
            Scenario("slow-press-hold-release", buildList {
                repeat(36) { add(pressTop) }
                repeat(84) { add(empty) }
            }),
            Scenario("quick-tap-release", buildList {
                repeat(4) { add(pressTop) }
                repeat(116) { add(empty) }
            }),
            Scenario("sliding-contact", (0 until 120).map { frame ->
                val t = frame / 119f
                val point = top * (1f - t) + offAxis * t
                listOf(MatterContact(point, radius, pressure))
            }),
            Scenario("two-simultaneous-contacts", buildList {
                // Deliberately asymmetric: opposing forces must not cancel by construction.
                repeat(24) { add(pressTop + pressOffAxis) }
                repeat(96) { add(empty) }
            }),
            Scenario("repeated-contact-before-relaxation", buildList {
                repeat(18) { add(pressTop) }
                repeat(12) { add(empty) }
                repeat(18) { add(pressOffAxis) }
                repeat(72) { add(empty) }
            })
        )
    }

    private fun averageDisplacement(rest: List<MatterVector3>, current: List<MatterVector3>): Float =
        rest.indices.sumOf { (current[it] - rest[it]).length().toDouble() }.toFloat() / rest.size

    private fun kineticEnergy(state: MatterState): Float =
        state.velocities.sumOf { (0.5f * it.lengthSquared()).toDouble() }.toFloat()

    private fun signedSurfaceVolume(positions: List<MatterVector3>, triangles: IntArray): Float {
        var volume = 0f
        for (i in triangles.indices step 3) {
            val a = positions[triangles[i]]
            val b = positions[triangles[i + 1]]
            val c = positions[triangles[i + 2]]
            volume += a.dot(b.cross(c)) / 6f
        }
        return volume
    }

    private fun relativeSurfaceVolumeError(rest: MatterRestSurface, state: MatterState): Float {
        val restVolume = signedSurfaceVolume(rest.positions, rest.topology.triangles)
        val currentVolume = signedSurfaceVolume(state.positions, rest.topology.triangles)
        return abs(abs(currentVolume) - abs(restVolume)) / abs(restVolume).coerceAtLeast(1e-8f)
    }

    private fun relativeTetVolumeError(mesh: MatterTetrahedralMesh, state: MatterState): Float {
        var restVolume = 0f
        var currentVolume = 0f
        for (i in mesh.tetrahedra.indices step 4) {
            fun tetVolume(points: List<MatterVector3>) = abs(
                MatterTetrahedralMesh.signedTetVolume(
                    points[mesh.tetrahedra[i]],
                    points[mesh.tetrahedra[i + 1]],
                    points[mesh.tetrahedra[i + 2]],
                    points[mesh.tetrahedra[i + 3]]
                )
            )
            restVolume += tetVolume(mesh.positions)
            currentVolume += tetVolume(state.positions)
        }
        return abs(currentVolume - restVolume) / restVolume.coerceAtLeast(1e-8f)
    }

    private fun tetrahedralDistortion(mesh: MatterTetrahedralMesh, state: MatterState): Pair<Float, Int> {
        var maximumRelativeError = 0f
        var invertedCount = 0
        for (i in mesh.tetrahedra.indices step 4) {
            val a = mesh.tetrahedra[i]
            val b = mesh.tetrahedra[i + 1]
            val c = mesh.tetrahedra[i + 2]
            val d = mesh.tetrahedra[i + 3]
            val rest = MatterTetrahedralMesh.signedTetVolume(mesh.positions[a], mesh.positions[b], mesh.positions[c], mesh.positions[d])
            val current = MatterTetrahedralMesh.signedTetVolume(state.positions[a], state.positions[b], state.positions[c], state.positions[d])
            val ratio = current / rest
            maximumRelativeError = maxOf(maximumRelativeError, abs(ratio - 1f))
            if (ratio <= 0f) invertedCount++
        }
        return maximumRelativeError to invertedCount
    }

    private fun runSurface(rest: MatterRestSurface, scenario: Scenario): Metrics {
        val solver = SurfaceFieldMatterSolver()
        var state = rest.initialState()
        var maximumDisplacement = 0f
        val start = System.nanoTime()
        scenario.frames.forEach { contacts ->
            state = solver.step(rest, state, contacts, 1f / 120f)
            state.positions.indices.forEach { i ->
                maximumDisplacement = maxOf(maximumDisplacement, (state.positions[i] - rest.positions[i]).length())
            }
        }
        val elapsed = System.nanoTime() - start
        return Metrics(
            maximumDisplacement,
            averageDisplacement(rest.positions, state.positions),
            relativeSurfaceVolumeError(rest, state),
            kineticEnergy(state),
            state.positions.indices.count { (state.positions[it] - rest.positions[it]).length() > 1e-3f },
            0,
            0f,
            0,
            elapsed
        )
    }

    private fun runVolume(mesh: MatterTetrahedralMesh, scenario: Scenario): Metrics {
        val solver = TetrahedralMatterSolver()
        var state = mesh.initialState()
        var maximumDisplacement = 0f
        val start = System.nanoTime()
        scenario.frames.forEach { contacts ->
            state = solver.step(mesh, state, contacts, 1f / 120f)
            state.positions.indices.forEach { i ->
                maximumDisplacement = maxOf(maximumDisplacement, (state.positions[i] - mesh.positions[i]).length())
            }
        }
        val elapsed = System.nanoTime() - start
        val boundary = mesh.boundaryNodeIndices
        val interior = mesh.positions.indices.filterNot { it in boundary }
        val (maximumTetVolumeError, invertedTetCount) = tetrahedralDistortion(mesh, state)
        return Metrics(
            maximumDisplacement,
            averageDisplacement(mesh.positions, state.positions),
            relativeTetVolumeError(mesh, state),
            kineticEnergy(state),
            boundary.count { (state.positions[it] - mesh.positions[it]).length() > 1e-3f },
            interior.count { (state.positions[it] - mesh.positions[it]).length() > 1e-3f },
            maximumTetVolumeError,
            invertedTetCount,
            elapsed
        )
    }

    @Test
    fun comparisonFixtureUsesOutwardFacingBoundaryNormals() {
        val geometry = geometry()
        geometry.surface.positions.indices.forEach { index ->
            assertTrue(
                "Surface normal at node $index must point away from the origin",
                geometry.surface.normals[index].dot(geometry.surface.positions[index]) > 0f
            )
        }
        geometry.volume.boundaryNodeIndices.forEach { index ->
            assertTrue(
                "Volume boundary normal at node $index must point away from the origin",
                geometry.volume.boundaryNormals[index].dot(geometry.volume.positions[index]) > 0f
            )
        }
    }

    @Test
    fun bothCandidatesRunIdenticalTrajectoriesAndReportComparableMetrics() {
        val geometry = geometry()
        val results = scenarios(geometry.surface).map { scenario ->
            val surface = runSurface(geometry.surface, scenario)
            val volume = runVolume(geometry.volume, scenario)
            println(
                "MATTER_COMPARE scenario=${scenario.name} " +
                    "surface[maxDisp=${surface.maximumDisplacement}, residual=${surface.residualDisplacement}, " +
                    "volumeError=${surface.volumeError}, energy=${surface.kineticEnergy}, " +
                    "boundarySpread=${surface.deformedBoundaryNodeCount}, nanos=${surface.elapsedNanos}] " +
                    "tetra[maxDisp=${volume.maximumDisplacement}, residual=${volume.residualDisplacement}, " +
                    "volumeError=${volume.volumeError}, energy=${volume.kineticEnergy}, " +
                    "boundarySpread=${volume.deformedBoundaryNodeCount}, interiorSpread=${volume.deformedInteriorNodeCount}, " +
                    "maxTetError=${volume.maximumTetVolumeError}, invertedTets=${volume.invertedTetCount}, " +
                    "nanos=${volume.elapsedNanos}]"
            )
            Result(surface, volume)
        }

        results.forEach { result ->
            listOf(result.surface, result.volume).forEach { metrics ->
                assertTrue(metrics.maximumDisplacement.isFinite())
                assertTrue(metrics.residualDisplacement.isFinite())
                assertTrue(metrics.volumeError.isFinite())
                assertTrue(metrics.kineticEnergy.isFinite())
                assertTrue(metrics.maximumTetVolumeError.isFinite())
                assertTrue(metrics.invertedTetCount >= 0)
                assertTrue(metrics.elapsedNanos > 0L)
                assertTrue(metrics.maximumDisplacement <= 0.351f)
            }
        }
        assertTrue(
            "The volumetric candidate must transmit boundary contact into its interior node",
            results.any { it.volume.deformedInteriorNodeCount > 0 }
        )
    }
}
