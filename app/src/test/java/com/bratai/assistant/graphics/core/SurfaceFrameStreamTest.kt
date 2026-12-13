package com.bratai.assistant.graphics.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SurfaceFrameStreamTest {
    private val layout = SurfaceVertexLayout(
        strideFloats = 6,
        attributes = listOf(
            SurfaceVertexAttribute(SurfaceVertexSemantic.POSITION_LOCAL, 3, 0),
            SurfaceVertexAttribute(SurfaceVertexSemantic.GEOMETRIC_NORMAL_LOCAL, 3, 3)
        )
    )

    private fun topology(vertexCount: Int = 3, indices: IntArray = intArrayOf(0, 1, 2)) =
        SurfaceTopologyData(vertexCount, indices, SurfaceIndexFormat.UINT16)

    private fun frame(
        sequence: Long,
        geometryRevision: Long = sequence,
        topologyRevision: Long = 1L,
        vertexData: FloatArray = floatArrayOf(
            0f, 0f, 0f, 0f, 0f, 1f,
            1f, 0f, 0f, 0f, 0f, 1f,
            0f, 1f, 0f, 0f, 0f, 1f
        ),
        topologyData: SurfaceTopologyData? = if (sequence == 1L) topology() else null,
        vertexLayout: SurfaceVertexLayout = layout,
        descriptor: SurfaceTopologyDescriptor = topology().descriptor()
    ) = SurfaceFrame(
        surfaceId = "orb-main",
        frameSequence = sequence,
        simulationTimeSeconds = sequence / 60.0,
        topologyRevision = topologyRevision,
        geometryRevision = geometryRevision,
        vertexLayout = vertexLayout,
        vertexData = vertexData,
        topology = descriptor,
        topologyUpdate = topologyData
    )

    @Test
    fun firstFrameRequiresAndPublishesCompleteTopology() {
        val stream = SurfaceFrameStream()
        val accepted = stream.publish(frame(1L))

        assertTrue(accepted.topologyChanged)
        assertTrue(accepted.geometryChanged)
        assertNotNull(stream.currentFrame())
        assertEquals(1L, stream.currentFrame()!!.topologyRevision)
    }

    @Test
    fun deformationFrameReusesTopologyAndAdvancesOnlyGeometry() {
        val stream = SurfaceFrameStream()
        stream.publish(frame(1L))
        val moved = frame(
            sequence = 2L,
            vertexData = floatArrayOf(
                0f, 0f, 0.1f, 0f, 0f, 1f,
                1f, 0f, 0f, 0f, 0f, 1f,
                0f, 1f, 0f, 0f, 0f, 1f
            )
        )

        val accepted = stream.publish(moved)
        assertFalse(accepted.topologyChanged)
        assertTrue(accepted.geometryChanged)
        assertNull(accepted.frame.topologyUpdate)
        assertEquals(1L, accepted.frame.topologyRevision)
        assertEquals(2L, accepted.frame.geometryRevision)
    }

    @Test
    fun topologyChangeRequiresNewSnapshotAndNewGeometryRevision() {
        val stream = SurfaceFrameStream()
        stream.publish(frame(1L))
        val nextTopology = topology(
            vertexCount = 4,
            indices = intArrayOf(0, 1, 2, 0, 2, 3)
        )
        val nextLayout = SurfaceVertexLayout(
            strideFloats = 3,
            attributes = listOf(SurfaceVertexAttribute(
                SurfaceVertexSemantic.POSITION_LOCAL, 3, 0
            ))
        )
        val data = FloatArray(12)
        val changed = SurfaceFrame(
            surfaceId = "orb-main",
            frameSequence = 2L,
            simulationTimeSeconds = 2.0 / 60.0,
            topologyRevision = 2L,
            geometryRevision = 2L,
            vertexLayout = nextLayout,
            vertexData = data,
            topology = nextTopology.descriptor(),
            topologyUpdate = nextTopology
        )

        val accepted = stream.publish(changed)
        assertTrue(accepted.topologyChanged)
        assertTrue(accepted.geometryChanged)
        assertEquals(4, accepted.frame.vertexCount)
        assertEquals(6, accepted.frame.topology.indexCount)
    }

    @Test
    fun staleFrameSequenceIsRejected() {
        val stream = SurfaceFrameStream()
        stream.publish(frame(2L, topologyData = topology()))
        assertThrows(IllegalArgumentException::class.java) {
            stream.publish(frame(2L, geometryRevision = 2L))
        }
    }

    @Test
    fun topologyRevisionCannotAdvanceWithoutTopologyPayload() {
        val stream = SurfaceFrameStream()
        stream.publish(frame(1L))
        assertThrows(IllegalArgumentException::class.java) {
            stream.publish(frame(
                sequence = 2L,
                geometryRevision = 2L,
                topologyRevision = 2L
            ))
        }
    }

    @Test
    fun vertexLayoutCannotChangeUnderSameTopologyRevision() {
        val stream = SurfaceFrameStream()
        stream.publish(frame(1L))
        val changedLayout = SurfaceVertexLayout(
            strideFloats = 3,
            attributes = listOf(SurfaceVertexAttribute(
                SurfaceVertexSemantic.POSITION_LOCAL, 3, 0
            ))
        )
        assertThrows(IllegalArgumentException::class.java) {
            stream.publish(frame(
                sequence = 2L,
                vertexData = FloatArray(9),
                vertexLayout = changedLayout
            ))
        }
    }

    @Test
    fun vertexDataCannotChangeWithoutGeometryRevision() {
        val stream = SurfaceFrameStream()
        stream.publish(frame(1L))
        assertThrows(IllegalArgumentException::class.java) {
            stream.publish(frame(
                sequence = 2L,
                geometryRevision = 1L,
                vertexData = floatArrayOf(
                    0f, 0f, 0.1f, 0f, 0f, 1f,
                    1f, 0f, 0f, 0f, 0f, 1f,
                    0f, 1f, 0f, 0f, 0f, 1f
                )
            ))
        }
    }

    @Test
    fun frameAndTopologyDefensivelyCopyInputAndOutputArrays() {
        val vertices = floatArrayOf(
            0f, 0f, 0f, 0f, 0f, 1f,
            1f, 0f, 0f, 0f, 0f, 1f,
            0f, 1f, 0f, 0f, 0f, 1f
        )
        val indices = intArrayOf(0, 1, 2)
        val topology = topology(indices = indices)
        val frame = SurfaceFrame(
            surfaceId = "orb-main",
            frameSequence = 1L,
            simulationTimeSeconds = 0.0,
            topologyRevision = 1L,
            geometryRevision = 1L,
            vertexLayout = layout,
            vertexData = vertices,
            topology = topology.descriptor(),
            topologyUpdate = topology
        )

        vertices[0] = 99f
        indices[0] = 2
        val copiedVertices = frame.copyVertexData()
        copiedVertices[1] = 99f
        val copiedIndices = frame.topologyUpdate!!.copyIndices()
        copiedIndices[0] = 2

        assertEquals(0f, frame.copyVertexData()[0], 0f)
        assertArrayEquals(intArrayOf(0, 1, 2), frame.topologyUpdate!!.copyIndices())
    }

    @Test
    fun simulationTimeCannotMoveBackwards() {
        val stream = SurfaceFrameStream()
        stream.publish(frame(1L))
        val backwards = SurfaceFrame(
            surfaceId = "orb-main",
            frameSequence = 2L,
            simulationTimeSeconds = 0.0,
            topologyRevision = 1L,
            geometryRevision = 2L,
            vertexLayout = layout,
            vertexData = frame(1L).copyVertexData(),
            topology = topology().descriptor(),
            topologyUpdate = null
        )
        assertThrows(IllegalArgumentException::class.java) {
            stream.publish(backwards)
        }
    }
}
