package com.bratai.assistant.graphics.matter

import kotlin.math.sqrt

/** Renderer-independent vector used by the matter simulation. */
data class MatterVector3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(other: MatterVector3) = MatterVector3(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: MatterVector3) = MatterVector3(x - other.x, y - other.y, z - other.z)
    operator fun times(scale: Float) = MatterVector3(x * scale, y * scale, z * scale)
    operator fun div(scale: Float) = MatterVector3(x / scale, y / scale, z / scale)
    fun dot(other: MatterVector3) = x * other.x + y * other.y + z * other.z
    fun cross(other: MatterVector3) = MatterVector3(
        y * other.z - z * other.y,
        z * other.x - x * other.z,
        x * other.y - y * other.x
    )
    fun lengthSquared() = dot(this)
    fun length() = sqrt(lengthSquared())
    fun normalized(): MatterVector3 {
        val magnitude = length()
        return if (magnitude > 1e-8f) this / magnitude else ZERO
    }
    fun clampedLength(maximum: Float): MatterVector3 {
        val magnitude = length()
        return if (magnitude > maximum && magnitude > 1e-8f) this * (maximum / magnitude) else this
    }

    companion object {
        val ZERO = MatterVector3(0f, 0f, 0f)
    }
}

/**
 * Immutable surface connectivity. Render UV seam pairs are linked for dynamics while
 * remaining duplicated in the render mesh for correct texture interpolation.
 */
class MatterSurfaceTopology(
    val nodeCount: Int,
    triangles: IntArray,
    seamPairs: List<Pair<Int, Int>> = emptyList()
) {
    private val triangleData = triangles.copyOf()
    internal val triangles: IntArray get() = triangleData
    val edges: List<Pair<Int, Int>>
    internal val seamPairs: List<Pair<Int, Int>> = seamPairs.toList()

    init {
        require(nodeCount >= 3)
        require(triangleData.isNotEmpty() && triangleData.size % 3 == 0)
        require(triangleData.all { it in 0 until nodeCount })
        val uniqueEdges = LinkedHashSet<Long>()
        fun addEdge(a: Int, b: Int) {
            require(a in 0 until nodeCount && b in 0 until nodeCount)
            if (a == b) return
            val low = minOf(a, b)
            val high = maxOf(a, b)
            uniqueEdges += (low.toLong() shl 32) or (high.toLong() and 0xffffffffL)
        }
        for (i in triangleData.indices step 3) {
            val a = triangleData[i]
            val b = triangleData[i + 1]
            val c = triangleData[i + 2]
            require(a != b && b != c && c != a)
            addEdge(a, b)
            addEdge(b, c)
            addEdge(c, a)
        }
        this.seamPairs.forEach { (a, b) ->
            require(a != b)
            addEdge(a, b)
        }
        edges = uniqueEdges.map { (it ushr 32).toInt() to it.toInt() }
    }
}

/** Rest geometry and material weights; dynamic state is held separately. */
class MatterRestSurface(
    positions: List<MatterVector3>,
    val topology: MatterSurfaceTopology,
    masses: FloatArray = FloatArray(positions.size) { 1f }
) {
    val positions: List<MatterVector3> = positions.toList()
    internal val masses: FloatArray = masses.copyOf()
    val normals: List<MatterVector3>
    internal val edgeWeights: FloatArray
    internal val signedRestVolume: Float

    init {
        require(this.positions.size == topology.nodeCount)
        require(this.positions.all { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() })
        require(this.masses.size == this.positions.size)
        require(this.masses.all { it.isFinite() && it > 0f })

        val accumulated = MutableList(this.positions.size) { MatterVector3.ZERO }
        for (i in topology.triangles.indices step 3) {
            val a = topology.triangles[i]
            val b = topology.triangles[i + 1]
            val c = topology.triangles[i + 2]
            val face = (this.positions[b] - this.positions[a]).cross(this.positions[c] - this.positions[a])
            accumulated[a] = accumulated[a] + face
            accumulated[b] = accumulated[b] + face
            accumulated[c] = accumulated[c] + face
        }
        // Weld normals across duplicated UV seam samples without welding render vertices.
        topology.seamPairs.forEach { (a, b) ->
            val sum = accumulated[a] + accumulated[b]
            accumulated[a] = sum
            accumulated[b] = sum
        }
        normals = accumulated.map { it.normalized() }

        val lengths = topology.edges.map { (a, b) ->
            (this.positions[b] - this.positions[a]).length()
        }
        val nonZero = lengths.filter { it > 1e-7f }
        val averageLength = if (nonZero.isEmpty()) 1f else nonZero.average().toFloat()
        edgeWeights = FloatArray(lengths.size) { index ->
            val length = lengths[index]
            if (length <= 1e-7f) 1f else (averageLength / length).coerceIn(0.25f, 4f)
        }

        signedRestVolume = signedVolume(this.positions, topology.triangles)
    }

    fun initialState() = MatterState(
        positions = positions,
        velocities = List(positions.size) { MatterVector3.ZERO }
    )

    private fun signedVolume(points: List<MatterVector3>, triangles: IntArray): Float {
        var volume = 0f
        for (i in triangles.indices step 3) {
            val a = points[triangles[i]]
            val b = points[triangles[i + 1]]
            val c = points[triangles[i + 2]]
            volume += a.dot(b.cross(c)) / 6f
        }
        return volume
    }
}

/** Dynamic positions and velocities in object-local coordinates. */
data class MatterState(
    val positions: List<MatterVector3>,
    val velocities: List<MatterVector3>
) {
    init {
        require(positions.isNotEmpty() && positions.size == velocities.size)
    }
}

/** Inward pressure stimulus anchored in object-local coordinates. */
data class MatterContact(
    val position: MatterVector3,
    val radius: Float,
    val pressure: Float
) {
    init {
        require(position.x.isFinite() && position.y.isFinite() && position.z.isFinite())
        require(radius.isFinite() && radius > 0f)
        require(pressure.isFinite() && pressure >= 0f)
    }
}

/** Calibrated starting parameters for the first integrated surface-matter solver. */
data class MatterMaterial(
    val cohesion: Float = 10f,
    val viscosity: Float = 2.2f,
    val shapeMemory: Float = 1.8f,
    val volumeStiffness: Float = 18f,
    val maximumDisplacement: Float = 0.28f,
    val maximumSubstepSeconds: Float = 1f / 120f,
    val maximumSubsteps: Int = 12
) {
    init {
        require(cohesion >= 0f && cohesion.isFinite())
        require(viscosity >= 0f && viscosity.isFinite())
        require(shapeMemory >= 0f && shapeMemory.isFinite())
        require(volumeStiffness >= 0f && volumeStiffness.isFinite())
        require(maximumDisplacement > 0f && maximumDisplacement.isFinite())
        require(maximumSubstepSeconds > 0f && maximumSubstepSeconds.isFinite())
        require(maximumSubsteps > 0)
    }
}
