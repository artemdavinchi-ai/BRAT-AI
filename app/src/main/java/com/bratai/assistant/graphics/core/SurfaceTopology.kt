package com.bratai.assistant.graphics.core

/**
 * Immutable, backend-neutral connectivity for a sampled surface.
 *
 * The UV seam is welded logically: duplicated seam vertices remain separate for
 * rendering/UV interpolation, but are neighbors for surface-distance propagation.
 */
class SurfaceTopology private constructor(
    val vertexCount: Int,
    val triangleCount: Int,
    val topologyRevision: Long,
    private val indices: IntArray,
    private val vertexNeighbors: Array<IntArray>,
    private val seamVertexPairs: List<Pair<Int, Int>>
) {
    internal fun triangleIndices(): IntArray = indices
    internal fun seamPairs(): List<Pair<Int, Int>> = seamVertexPairs
    internal fun neighborsAt(vertexIndex: Int): IntArray {
        require(vertexIndex in 0 until vertexCount)
        return vertexNeighbors[vertexIndex]
    }

    companion object {
        internal fun create(
            vertexCount: Int,
            indices: IntArray,
            seamPairs: List<Pair<Int, Int>>,
            topologyRevision: Long
        ): SurfaceTopology {
            require(vertexCount > 0)
            require(indices.isNotEmpty() && indices.size % 3 == 0)
            require(indices.all { it in 0 until vertexCount })
            val adjacency = Array(vertexCount) { LinkedHashSet<Int>() }
            fun connect(a: Int, b: Int) {
                if (a == b) return
                adjacency[a].add(b)
                adjacency[b].add(a)
            }
            for (offset in indices.indices step 3) {
                val a = indices[offset]
                val b = indices[offset + 1]
                val c = indices[offset + 2]
                connect(a, b)
                connect(b, c)
                connect(c, a)
            }
            seamPairs.forEach { (a, b) ->
                require(a in 0 until vertexCount && b in 0 until vertexCount)
                connect(a, b)
            }
            return SurfaceTopology(
                vertexCount = vertexCount,
                triangleCount = indices.size / 3,
                topologyRevision = topologyRevision,
                indices = indices.copyOf(),
                vertexNeighbors = Array(vertexCount) { adjacency[it].toIntArray() },
                seamVertexPairs = seamPairs.toList()
            )
        }
    }
}
