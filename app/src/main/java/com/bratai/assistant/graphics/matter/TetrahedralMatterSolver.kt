package com.bratai.assistant.graphics.matter

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Coarse tetrahedral volume mesh. Boundary triangles are used only to map
 * surface contacts and expose the render boundary; the simulated state includes
 * every interior and boundary node.
 */
class MatterTetrahedralMesh(
    positions: List<MatterVector3>,
    tetrahedra: IntArray,
    val boundary: MatterSurfaceTopology,
    masses: FloatArray = FloatArray(positions.size) { 1f }
) {
    val positions: List<MatterVector3> = positions.toList()
    val tetrahedra: IntArray = tetrahedra.copyOf()
    val masses: FloatArray = masses.copyOf()
    val edges: List<Pair<Int, Int>>
    internal val boundaryNormals: List<MatterVector3>
    internal val boundaryNodeIndices: Set<Int>
    private val restVolumes: FloatArray

    init {
        require(positions.size == boundary.nodeCount)
        require(tetrahedra.isNotEmpty() && tetrahedra.size % 4 == 0)
        require(tetrahedra.all { it in positions.indices })
        require(masses.size == positions.size && masses.all { it.isFinite() && it > 0f })
        val uniqueEdges = LinkedHashSet<Long>()
        val volumes = FloatArray(tetrahedra.size / 4)
        for (t in volumes.indices) {
            val a = tetrahedra[t * 4]
            val b = tetrahedra[t * 4 + 1]
            val c = tetrahedra[t * 4 + 2]
            val d = tetrahedra[t * 4 + 3]
            require(setOf(a, b, c, d).size == 4) { "A tetrahedron must have four distinct nodes" }
            fun addEdge(i: Int, j: Int) {
                val lo = minOf(i, j)
                val hi = maxOf(i, j)
                uniqueEdges += (lo.toLong() shl 32) or (hi.toLong() and 0xffffffffL)
            }
            addEdge(a, b); addEdge(a, c); addEdge(a, d)
            addEdge(b, c); addEdge(b, d); addEdge(c, d)
            volumes[t] = signedTetVolume(positions[a], positions[b], positions[c], positions[d])
            require(volumes[t].isFinite() && kotlin.math.abs(volumes[t]) > 1e-8f) {
                "Degenerate tetrahedron"
            }
        }
        restVolumes = volumes
        val normalSums = MutableList(positions.size) { MatterVector3.ZERO }
        for (i in boundary.triangles.indices step 3) {
            val a = boundary.triangles[i]
            val b = boundary.triangles[i + 1]
            val c = boundary.triangles[i + 2]
            val face = (positions[b] - positions[a]).cross(positions[c] - positions[a])
            normalSums[a] = normalSums[a] + face
            normalSums[b] = normalSums[b] + face
            normalSums[c] = normalSums[c] + face
        }
        boundaryNormals = normalSums.map { it.normalized() }
        boundaryNodeIndices = boundary.triangles.toSet()
        require(boundaryNodeIndices.isNotEmpty()) { "The boundary must contain surface nodes" }
        edges = uniqueEdges.map { (it ushr 32).toInt() to it.toInt() }
    }

    fun initialState() = MatterState(
        positions = positions,
        velocities = List(positions.size) { MatterVector3.ZERO }
    )

    internal fun restVolume(index: Int) = restVolumes[index]

    companion object {
        internal fun signedTetVolume(
            a: MatterVector3, b: MatterVector3, c: MatterVector3, d: MatterVector3
        ): Float = (b - a).dot((c - a).cross(d - a)) / 6f
    }
}

/** XPBD-style volumetric candidate. Parameters are experimental, not calibrated. */
data class MatterVolumeMaterial(
    val volumeCompliance: Float = 2e-7f,
    val edgeCompliance: Float = 2e-5f,
    val viscosity: Float = 2.5f,
    val contactAcceleration: Float = 22f,
    val maximumDisplacement: Float = 0.35f,
    val iterations: Int = 6,
    val maximumSubstepSeconds: Float = 1f / 120f,
    val maximumSubsteps: Int = 8
) {
    init {
        require(volumeCompliance >= 0f && volumeCompliance.isFinite())
        require(edgeCompliance >= 0f && edgeCompliance.isFinite())
        require(viscosity >= 0f && viscosity.isFinite())
        require(contactAcceleration >= 0f && contactAcceleration.isFinite())
        require(maximumDisplacement > 0f && maximumDisplacement.isFinite())
        require(iterations > 0 && maximumSubstepSeconds > 0f && maximumSubstepSeconds.isFinite())
        require(maximumSubsteps > 0)
    }
}

class TetrahedralMatterSolver(
    private val material: MatterVolumeMaterial = MatterVolumeMaterial()
) {
    fun step(
        mesh: MatterTetrahedralMesh,
        state: MatterState,
        contacts: List<MatterContact>,
        deltaSeconds: Float
    ): MatterState {
        require(state.positions.size == mesh.positions.size)
        require(deltaSeconds.isFinite() && deltaSeconds >= 0f)
        if (deltaSeconds == 0f) return state
        val total = min(deltaSeconds, material.maximumSubstepSeconds * material.maximumSubsteps)
        val count = max(1, kotlin.math.ceil(total / material.maximumSubstepSeconds).toInt())
            .coerceAtMost(material.maximumSubsteps)
        val dt = total / count
        var current = state
        repeat(count) { current = stepOnce(mesh, current, contacts, dt) }
        return current
    }

    private fun stepOnce(
        mesh: MatterTetrahedralMesh,
        state: MatterState,
        contacts: List<MatterContact>,
        dt: Float
    ): MatterState {
        val n = mesh.positions.size
        val predicted = MutableList(n) { i ->
            var acceleration = MatterVector3.ZERO
            for (contact in contacts) {
                val distanceSquared = (mesh.positions[i] - contact.position).lengthSquared()
                val radiusSquared = contact.radius * contact.radius
                if (distanceSquared <= radiusSquared * 9f) {
                    val weight = exp((-0.5f * distanceSquared / radiusSquared).toDouble()).toFloat()
                    // Contact is a pressure stimulus on the sampled boundary. Interior
                    // nodes are not directly pushed; constraints transmit the load.
                    if (i in mesh.boundaryNodeIndices) {
                        acceleration += mesh.boundaryNormals[i] *
                            (-material.contactAcceleration * contact.pressure * weight)
                    }
                }
            }
            state.positions[i] + (state.velocities[i] + acceleration * dt) * dt
        }
        val previous = state.positions
        val inverseMass = FloatArray(n) { 1f / mesh.masses[it] }
        val volumeLambdas = FloatArray(mesh.tetrahedra.size / 4)
        val edgeLambdas = FloatArray(mesh.edges.size)
        val volumeAlpha = material.volumeCompliance / (dt * dt)
        val edgeAlpha = material.edgeCompliance / (dt * dt)

        repeat(material.iterations) {
            // Volume constraints couple all four nodes of each tetrahedron.
            for (t in volumeLambdas.indices) {
                val offset = t * 4
                val ia = mesh.tetrahedra[offset]
                val ib = mesh.tetrahedra[offset + 1]
                val ic = mesh.tetrahedra[offset + 2]
                val id = mesh.tetrahedra[offset + 3]
                val a = predicted[ia]; val b = predicted[ib]
                val c = predicted[ic]; val d = predicted[id]
                val gb = (c - a).cross(d - a) / 6f
                val gc = (d - a).cross(b - a) / 6f
                val gd = (b - a).cross(c - a) / 6f
                val ga = (gb + gc + gd) * -1f
                val constraint = MatterTetrahedralMesh.signedTetVolume(a, b, c, d) -
                    mesh.restVolume(t)
                val denominator = inverseMass[ia] * ga.lengthSquared() +
                    inverseMass[ib] * gb.lengthSquared() +
                    inverseMass[ic] * gc.lengthSquared() +
                    inverseMass[id] * gd.lengthSquared() + volumeAlpha
                if (denominator > 1e-12f) {
                    val deltaLambda = (-constraint - volumeAlpha * volumeLambdas[t]) / denominator
                    volumeLambdas[t] += deltaLambda
                    predicted[ia] = a + ga * (inverseMass[ia] * deltaLambda)
                    predicted[ib] = b + gb * (inverseMass[ib] * deltaLambda)
                    predicted[ic] = c + gc * (inverseMass[ic] * deltaLambda)
                    predicted[id] = d + gd * (inverseMass[id] * deltaLambda)
                }
            }

            // Edge constraints preserve coarse cohesion and prevent element collapse.
            for (e in mesh.edges.indices) {
                val (ia, ib) = mesh.edges[e]
                val delta = predicted[ib] - predicted[ia]
                val length = delta.length()
                if (length <= 1e-8f) continue
                val gradient = delta / length
                val restLength = (mesh.positions[ib] - mesh.positions[ia]).length()
                val constraint = length - restLength
                val denominator = inverseMass[ia] + inverseMass[ib] + edgeAlpha
                val deltaLambda = (-constraint - edgeAlpha * edgeLambdas[e]) / denominator
                edgeLambdas[e] += deltaLambda
                predicted[ia] = predicted[ia] - gradient * (inverseMass[ia] * deltaLambda)
                predicted[ib] = predicted[ib] + gradient * (inverseMass[ib] * deltaLambda)
            }
        }

        val damping = 1f / (1f + material.viscosity * dt)
        val positions = ArrayList<MatterVector3>(n)
        val velocities = ArrayList<MatterVector3>(n)
        for (i in 0 until n) {
            val offset = (predicted[i] - mesh.positions[i]).clampedLength(material.maximumDisplacement)
            val position = mesh.positions[i] + offset
            positions += position
            velocities += ((position - previous[i]) / dt) * damping
        }
        return MatterState(positions, velocities)
    }
}

