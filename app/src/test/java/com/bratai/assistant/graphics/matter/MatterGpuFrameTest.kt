package com.bratai.assistant.graphics.matter

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MatterGpuFrameTest {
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
    fun packsRestStateAndTopologyWithoutRendererAttributes() {
        val rest = tetrahedron()
        val frame = MatterGpuFrame.pack(
            rest, rest.initialState(),
            emptyList(), MatterMaterial(), 1f / 60f
        )

        assertEquals(4, frame.nodeCount)
        assertEquals(6, frame.edgeCount)
        assertEquals(4, frame.triangleCount)
        assertEquals(0, frame.contactCount)
        assertEquals(12, frame.restPositions.size)
        assertEquals(12, frame.restNormals.size)
        assertEquals(12, frame.edgeIndices.size)
        assertEquals(5, frame.edgeOffsets.size)
        assertEquals(12, frame.edgeReferences.size)
        assertEquals(12, frame.triangleIndices.size)
        assertEquals(5, frame.triangleOffsets.size)
        assertEquals(12, frame.triangleReferences.size)
        assertEquals(12, frame.edgeOffsets.last())
        assertEquals(12, frame.triangleOffsets.last())
        for (node in 0 until frame.nodeCount) {
            assertEquals(3, frame.edgeOffsets[node + 1] - frame.edgeOffsets[node])
            assertEquals(3, frame.triangleOffsets[node + 1] - frame.triangleOffsets[node])
        }
        assertTrue(frame.signedRestVolume.isFinite())
        assertEquals(12, frame.maximumSubsteps)
        assertEquals(6, frame.material.size)
        assertEquals(1f / 60f, frame.deltaSeconds, 0f)
        assertArrayEquals(frame.restPositions, frame.positions, 0f)
        assertTrue(frame.velocities.all { it == 0f })
    }

    @Test
    fun packsContactPositionRadiusAndPressureSeparately() {
        val rest = tetrahedron()
        val contact = MatterContact(MatterVector3(0.2f, -0.3f, 0.4f), 0.75f, 12f)
        val frame = MatterGpuFrame.pack(
            rest, rest.initialState(), listOf(contact), MatterMaterial(), 1f / 120f
        )

        assertEquals(1, frame.contactCount)
        assertArrayEquals(floatArrayOf(0.2f, -0.3f, 0.4f, 0.75f), frame.contactPositionRadius, 0f)
        assertArrayEquals(floatArrayOf(12f), frame.contactPressure, 0f)
    }

    @Test
    fun preservesDynamicStateForPersistentGpuSimulation() {
        val rest = tetrahedron()
        val initial = rest.initialState()
        val changed = MatterState(
            positions = initial.positions.mapIndexed { index, point ->
                if (index == 0) point + MatterVector3(0f, -0.1f, 0f) else point
            },
            velocities = initial.velocities.mapIndexed { index, velocity ->
                if (index == 0) MatterVector3(0f, -0.5f, 0f) else velocity
            }
        )
        val frame = MatterGpuFrame.pack(rest, changed, emptyList(), MatterMaterial(), 1f / 120f)

        assertEquals(0.9f, frame.positions[1], 0f)
        assertEquals(-0.5f, frame.velocities[1], 0f)
    }
}
