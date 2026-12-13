package com.bratai.assistant.graphics.matter

import kotlin.math.sqrt

/**
 * Small renderer-independent vector type for the experimental matter solver.
 * It deliberately does not depend on the production graphics math or renderer.
 */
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

/** Immutable triangle connectivity for a closed or open sampled surface. */
class MatterSurfaceTopology(
    val nodeCount: Int,
    triangles: IntArray
) {
    val triangles: IntArray = triangles.copyOf()
    val edges: List<Pair<Int, Int>>

    init {
        require(nodeCount >= 3)
        require(triangles.isNotEmpty() && triangles.size % 3 == 0)
        require(triangles.all { it in 0 until nodeCount })
        val uniqueEdges = LinkedHashSet<Long>()
        fun addEdge(a: Int, b: Int) {
            val low = minOf(a, b)
            val high = maxOf(a, b)
            uniqueEdges += (low.toLong() shl 32) or (high.toLong() and 0xffffffffL)
        }
        for (i in triangles.indices step 3) {
            val a = triangles[i]
            val b = triangles[i + 1]
            val c = triangles[i + 2]
            require(a != b && b != c && c != a)
            addEdge(a, b)
            addEdge(b, c)
            addEdge(c, a)
        }
        edges = uniqueEdges.map { (it ushr 32).toInt() to it.toInt() }
    }
}

/** Rest geometry is immutable input; simulation state is stored separately. */
class MatterRestSurface(
    positions: List<MatterVector3>,
    val topology: MatterSurfaceTopology,
    masses: FloatArray = FloatArray(positions.size) { 1f }
) {
    val positions: List<MatterVector3> = positions.toList()
    val masses: FloatArray = masses.copyOf()
    val normals: List<MatterVector3>

    init {
        require(positions.size == topology.nodeCount)
        require(masses.size == positions.size)
        require(masses.all { it.isFinite() && it > 0f })
        val accumulated = MutableList(positions.size) { MatterVector3.ZERO }
        for (i in topology.triangles.indices step 3) {
            val a = topology.triangles[i]
            val b = topology.triangles[i + 1]
            val c = topology.triangles[i + 2]
            val face = (positions[b] - positions[a]).cross(positions[c] - positions[a])
            accumulated[a] = accumulated[a] + face
            accumulated[b] = accumulated[b] + face
            accumulated[c] = accumulated[c] + face
        }
        normals = accumulated.map { it.normalized() }
    }

    fun initialState() = MatterState(
        positions = positions,
        velocities = List(positions.size) { MatterVector3.ZERO }
    )
}

/** Dynamic state has no renderer or UV data. */
data class MatterState(
    val positions: List<MatterVector3>,
    val velocities: List<MatterVector3>
) {
    init {
        require(positions.isNotEmpty() && positions.size == velocities.size)
    }
}

/**
 * Contact is a bounded pressure stimulus in model-local coordinates.
 * It has no built-in indentation profile or raised shoulder.
 */
data class MatterContact(
    val position: MatterVector3,
    val radius: Float,
    val pressure: Float
) {
    init {
        require(radius.isFinite() && radius > 0f)
        require(pressure.isFinite() && pressure >= 0f)
    }
}

/**
 * Parameters are intentionally few and dimensionally distinct.
 * Values are experimental starting points, not final material tuning.
 */
data class MatterMaterial(
    val cohesion: Float = 18f,
    val viscosity: Float = 5f,
    val shapeMemory: Float = 0.7f,
    val volumeStiffness: Float = 35f,
    val maximumDisplacement: Float = 0.28f,
    val maximumSubstepSeconds: Float = 1f / 120f,
    val maximumSubsteps: Int = 8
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
