package com.bratai.assistant.graphics.matter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SurfaceFieldMatterSolverTest {
    private fun tetrahedron(): MatterRestSurface {
        val positions = listOf(
            MatterVector3(1f, 1f, 1f),
            MatterVector3(-1f, -1f, 1f),
            MatterVector3(-1f, 1f, -1f),
            MatterVector3(1f, -1f, -1f)
        )
        val triangles = intArrayOf(0, 2, 1, 0, 1, 3, 0, 3, 2, 1, 2, 3)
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
    fun contactMovesBoundaryInwardWithoutAnAuthoredRaisedRing() {
        val rest = tetrahedron()
        val contact = MatterContact(rest.positions[0], 1.5f, 16f)
        val next = SurfaceFieldMatterSolver().step(rest, rest.initialState(), listOf(contact), 1f / 30f)
        assertTrue(next.positions.indices.any { next.positions[it] != rest.positions[it] })
        val inward = (next.positions[0] - rest.positions[0]).dot(rest.normals[0])
        assertTrue("The contacted node should move inward", inward < 0f)
    }

    @Test
    fun releasedBodyRetainsStateAndDissipatesMotion() {
        val rest = tetrahedron()
        val solver = SurfaceFieldMatterSolver()
        val pressed = solver.step(
            rest, rest.initialState(),
            listOf(MatterContact(rest.positions[0], 1.5f, 16f)), 1f / 30f
        )
        val released = solver.step(rest, pressed, emptyList(), 1f / 60f)
        assertTrue(released.positions != rest.positions)
        var state = released
        repeat(1200) { state = solver.step(rest, state, emptyList(), 1f / 120f) }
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
        assertEquals(6, tetrahedron().topology.edges.size)
    }

    @Test
    fun largeFrameDeltaRemainsFiniteAndBounded() {
        val rest = tetrahedron()
        val next = SurfaceFieldMatterSolver().step(
            rest, rest.initialState(),
            listOf(MatterContact(rest.positions[0], 1.5f, 16f)), 0.1f
        )
        assertTrue(next.positions.all { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() })
        assertTrue(next.positions.indices.all {
            (next.positions[it] - rest.positions[it]).length() <= 0.2801f
        })
    }
}
