package com.bratai.assistant.graphics.matter

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Runs both isolated matter candidates against the same contact trajectories.
 *
 * This is a deterministic comparison harness, not a winner-selection test:
 * timings are diagnostic only and no model is accepted from a single coarse mesh.
 */
class MatterSolverComparisonTest {
    private data class Scenario(val name: String, val frames: List<List<MatterContact>>)

    private data class Metrics(
        val maximumDisplacement: Float,
        val residualDisplacement: Float,
        val volumeError: Float,
        val kineticEnergy: Float,
        val deformedNodeCount: Int,
        val elapsedNanos: Long
    )

    private data class Result(val surface: Metrics, val volume: Metrics)

    private fun geometry(): Pair<MatterRestSurface, MatterTetrahedralMesh> {
        val positions = listOf(
            MatterVector3(1f, 1f, 1f),
            MatterVector3(-1f, -1f, 1f),
            MatterVector3(-1f, 1f, -1f),
            MatterVector3(1f, -1f, -1f)
        )
        val triangles = intArrayOf(
            0, 2, 1,
            0, 1, 3,
            0, 3, 2,
            1, 2, 3
        )
        val surfaceTopology = MatterSurfaceTopology(4, triangles)
        val rest = MatterRestSurface(positions, surfaceTopology)
        val volumeMesh = MatterTetrahedralMesh(
            positions = positions,
            tetrahedra = intArrayOf(0, 1, 2, 3),
            boundary = surfaceTopology
        )
        return rest to volumeMesh
    }

    private fun scenarios(rest: MatterRestSurface): List<Scenario> {
        val a = rest.positions[0]
        val b = rest.positions[1]
        val radius = 1.5f
        val pressure = 1f
        val empty = emptyList<MatterContact>()
        val press = listOf(MatterContact(a, radius, pressure))
        val second = listOf(MatterContact(b, radius, pressure))
        return listOf(
            Scenario("slow-press-hold-release", buildList {
                repeat(36) { add(press) }
                repeat(84) { add(empty) }
            }),
            Scenario("quick-tap-release", buildList {
                repeat(4) { add(press) }
                repeat(116) { add(empty) }
            }),
            Scenario("sliding-contact", (0 until 120).map { frame ->
                val t = frame / 119f
                val point = a * (1f - t) + b * t
                listOf(MatterContact(point, radius, pressure))
            }),
            Scenario("two-simultaneous-contacts", buildList {
                repeat(24) { add(press + second) }
                repeat(96) { add(empty) }
            }),
            Scenario("repeated-contact-before-relaxation", buildList {
                repeat(18) { add(press) }
                repeat(12) { add(empty) }
                repeat(18) { add(second) }
                repeat(72) { add(empty) }
            })
        )
    }

    private fun runSurface(rest: MatterRestSurface, scenario: Scenario): Metrics {
        val solver = SurfaceFieldMatterSolver()
        var state = rest.initialState()
        var maximumDisplacement = 0f
        val start = System.nanoTime()
        scenario.frames.forEach { contacts ->
            state = solver.step(rest, state, contacts, 1f / 120f)
            state.positions.indices.forEach { i ->
                maximumDisplacement = maxOf(
                    maximumDisplacement,
                    (state.positions[i] - rest.positions[i]).length()
                )
            }
        }
        val elapsed = System.nanoTime() - start
        return Metrics(
            maximumDisplacement = maximumDisplacement,
            residualDisplacement = averageDisplacement(rest.positions, state.positions),
            volumeError = relativeSurfaceVolumeError(rest, state),
            kineticEnergy = kineticEnergy(state),
            deformedNodeCount = state.positions.indices.count {
                (state.positions[it] - rest.positions[it]).length() > 1e-3f
            },
            elapsedNanos = elapsed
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
                maximumDisplacement = maxOf(
                    maximumDisplacement,
                    (state.positions[i] - mesh.positions[i]).length()
                )
            }
        }
        val elapsed = System.nanoTime() - start
        return Metrics(
            maximumDisplacement = maximumDisplacement,
            residualDisplacement = averageDisplacement(mesh.positions, state.positions),
            volumeError = relativeTetVolumeError(mesh, state),
            kineticEnergy = kineticEnergy(state),
            deformedNodeCount = state.positions.indices.count {
                (state.positions[it] - mesh.positions[it]).length() > 1e-3f
            },
            elapsedNanos = elapsed
        )
    }

    private fun averageDisplacement(
        rest: List<MatterVector3>,
        current: List<MatterVector3>
    ): Float = rest.indices.sumOf {
        (current[it] - rest[it]).length().toDouble()
    }.toFloat() / rest.size

    private fun kineticEnergy(state: MatterState): Float =
        state.velocities.sumOf { (0.5f * it.lengthSquared()).toDouble() }.toFloat()

    private fun relativeSurfaceVolumeError(
        rest: MatterRestSurface,
        state: MatterState
    ): Float {
        val restVolume = signedSurfaceVolume(rest.positions, rest.topology.triangles)
        val currentVolume = signedSurfaceVolume(state.positions, rest.topology.triangles)
        return abs(abs(currentVolume) - abs(restVolume)) / abs(restVolume).coerceAtLeast(1e-8f)
    }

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

    private fun relativeTetVolumeError(mesh: MatterTetrahedralMesh, state: MatterState): Float {
        fun volume(points: List<MatterVector3>) = abs(
            MatterTetrahedralMesh.signedTetVolume(
                points[mesh.tetrahedra[0]],
                points[mesh.tetrahedra[1]],
                points[mesh.tetrahedra[2]],
                points[mesh.tetrahedra[3]]
            )
        )
        val restVolume = volume(mesh.positions)
        return abs(volume(state.positions) - restVolume) / restVolume.coerceAtLeast(1e-8f)
    }

    @Test
    fun bothCandidatesRunIdenticalContactTrajectoriesAndReportComparableMetrics() {
        val (rest, mesh) = geometry()
        val results = scenarios(rest).map { scenario ->
            val surface = runSurface(rest, scenario)
            val volume = runVolume(mesh, scenario)
            println(
                "MATTER_COMPARE scenario=${scenario.name} " +
                    "surface[maxDisp=${surface.maximumDisplacement}, residual=${surface.residualDisplacement}, " +
                    "volumeError=${surface.volumeError}, energy=${surface.kineticEnergy}, " +
                    "spread=${surface.deformedNodeCount}, nanos=${surface.elapsedNanos}] " +
                    "tetra[maxDisp=${volume.maximumDisplacement}, residual=${volume.residualDisplacement}, " +
                    "volumeError=${volume.volumeError}, energy=${volume.kineticEnergy}, " +
                    "spread=${volume.deformedNodeCount}, nanos=${volume.elapsedNanos}]"
            )
            Result(surface, volume)
        }

        results.forEach { result ->
            listOf(result.surface, result.volume).forEach { metrics ->
                assertTrue(metrics.maximumDisplacement.isFinite())
                assertTrue(metrics.residualDisplacement.isFinite())
                assertTrue(metrics.volumeError.isFinite())
                assertTrue(metrics.kineticEnergy.isFinite())
                assertTrue(metrics.elapsedNanos > 0L)
                assertTrue(metrics.maximumDisplacement <= 0.351f)
                assertTrue(metrics.deformedNodeCount in 0..4)
            }
        }
    }
}
