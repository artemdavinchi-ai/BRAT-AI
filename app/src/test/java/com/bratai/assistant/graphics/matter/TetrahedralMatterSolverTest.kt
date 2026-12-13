package com.bratai.assistant.graphics.matter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TetrahedralMatterSolverTest {
    private fun mesh(): MatterTetrahedralMesh {
        val positions = listOf(
            MatterVector3(1f, 1f, 1f),
            MatterVector3(-1f, -1f, 1f),
            MatterVector3(-1f, 1f, -1f),
            MatterVector3(1f, -1f, -1f)
        )
        val boundary = MatterSurfaceTopology(
            4,
            intArrayOf(0, 2, 1, 0, 1, 3, 0, 3, 2, 1, 2, 3)
        )
        return MatterTetrahedralMesh(positions, intArrayOf(0, 1, 2, 3), boundary)
    }

    private fun volume(mesh: MatterTetrahedralMesh, state: MatterState): Float =
        abs(MatterTetrahedralMesh.signedTetVolume(
            state.positions[0], state.positions[1], state.positions[2], state.positions[3]
        ))

    @Test
    fun zeroInputPreservesRestState() {
        val mesh = mesh()
        val state = mesh.initialState()
        val next = TetrahedralMatterSolver().step(mesh, state, emptyList(), 1f / 60f)
        assertEquals(state.positions, next.positions)
        assertEquals(state.velocities, next.velocities)
    }

    @Test
    fun contactDeformsVolumetricBoundaryWithoutNonFiniteValues() {
        val mesh = mesh()
        val state = mesh.initialState()
        val contact = MatterContact(mesh.positions[0], radius = 1.8f, pressure = 1f)
        val next = TetrahedralMatterSolver().step(mesh, state, listOf(contact), 1f / 30f)
        assertTrue(next.positions.indices.any { next.positions[it] != state.positions[it] })
        assertTrue(next.positions.all { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() })
        assertTrue(next.positions.indices.all {
            (next.positions[it] - mesh.positions[it]).length() <= 0.3501f
        })
    }

    @Test
    fun volumeConstraintKeepsDisturbedElementBounded() {
        val mesh = mesh()
        val solver = TetrahedralMatterSolver()
        val pressed = solver.step(
            mesh, mesh.initialState(),
            listOf(MatterContact(mesh.positions[0], radius = 1.8f, pressure = 1f)),
            1f / 30f
        )
        val restVolume = volume(mesh, mesh.initialState())
        val deformedVolume = volume(mesh, pressed)
        assertTrue("The volume constraint should limit element volume drift",
            abs(deformedVolume - restVolume) / restVolume < 0.2f)
    }

    @Test
    fun tetrahedralTopologyBuildsSixUniqueEdges() {
        assertEquals(6, mesh().edges.size)
    }
}
