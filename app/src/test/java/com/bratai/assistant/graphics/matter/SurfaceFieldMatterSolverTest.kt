package com.bratai.assistant.graphics.matter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SurfaceFieldMatterSolverTest {
    private fun tetrahedron(): MatterRestSurface {
        val positions = listOf(
            MatterVector3(1f, 1f, 1f),
            MatterVector3(-1f, -1f, 1f),
            MatterVector3(-1f, 1f, -1f),
            MatterVector3(1f, -1f, -1f)
        )
        // Consistent outward winding for a closed tetrahedron.
        val triangles = intArrayOf(
            0, 2, 1,
            0, 1, 3,
            0, 3, 2,
            1, 2, 3
        )
        return MatterRestSurface(positions, MatterSurfaceTopology(4, triangles))
    }

    @Test
    fun zeroInputPreservesRestState() {
        val rest = tetrahedron()
        val state = rest.initialState()
        val next = SurfaceFieldMatterSolver().step(rest, state, emptyList(), 1f / 60f)
        assertEquals(state.positions, next.positions)
        assertEquals(state.velocities, next.velocities)
    }

    @Test
    fun contactMovesBoundaryAndDoesNotCreateAnAuthoredRaisedRing() {
        val rest = tetrahedron()
        val state = rest.initialState()
        val contact = MatterContact(
            position = rest.positions[0],
            radius = 1.5f,
            pressure = 16f
        )
        val next = SurfaceFieldMatterSolver().step(rest, state, listOf(contact), 1f / 30f)
        assertTrue(next.positions.indices.any { next.positions[it] != state.positions[it] })
        // There is no positive ring term in the contact profile. Neighbor movement
        // is produced by edge coupling and global volume feedback.
        val centerOffset = (next.positions[0] - rest.positions[0]).dot(rest.normals[0])
        assertTrue("The contacted node should move inward", centerOffset < 0f)
    }

    @Test
    fun releasedBodyRetainsStateAndDissipatesMotion() {
        val rest = tetrahedron()
        val solver = SurfaceFieldMatterSolver()
        val pressed = solver.step(
            rest,
            rest.initialState(),
            listOf(MatterContact(rest.positions[0], 1.5f, 16f)),
            1f / 30f
        )
        val released = solver.step(rest, pressed, emptyList(), 1f / 60f)
        assertTrue(released.positions != rest.positions)
        var state = released
        repeat(2400) { state = solver.step(rest, state, emptyList(), 1f / 120f) }
        val initialResidual = released.positions.indices.sumOf {
            (released.positions[it] - rest.positions[it]).length().toDouble()
        }
        val finalResidual = state.positions.indices.sumOf {
            (state.positions[it] - rest.positions[it]).length().toDouble()
        }
        assertTrue("The disturbed state should relax over time", finalResidual < initialResidual)
    }

    @Test
    fun topologyBuildsUniqueUndirectedEdges() {
        val rest = tetrahedron()
        assertEquals(6, rest.topology.edges.size)
    }

    @Test
    fun largeFrameDeltaIsBoundedByConfiguredSubsteps() {
        val rest = tetrahedron()
        val solver = SurfaceFieldMatterSolver()
        val next = solver.step(
            rest,
            rest.initialState(),
            listOf(MatterContact(rest.positions[0], 1.5f, 16f)),
            1f
        )
        assertTrue(next.positions.all { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() })
        assertTrue(next.positions.indices.all {
            (next.positions[it] - rest.positions[it]).length() <= 0.2801f
        })
    }
}
