package com.bratai.assistant.graphics.core

import kotlin.math.sqrt

/**
 * User-level deformation command. It describes intent at the contact point;
 * it does not directly mutate the mesh or own material response.
 */
data class UserDeformationInput(
    val localPosition: Vector3,
    val radius: Float = 0.32f,
    val indentation: Float = 0.14f,
    val shoulderExpansion: Float = 0.42f
) {
    init {
        require(radius.isFinite() && radius > 0f)
        require(indentation.isFinite() && indentation in 0f..0.25f)
        require(shoulderExpansion.isFinite() && shoulderExpansion in 0f..1f)
    }
}

/** Spatial target field produced by the user-deformation layer. */
internal data class UserDeformationField(
    val topologyRevision: Long,
    val targetNormalDisplacement: FloatArray
)

/**
 * Converts a user command into a bounded target field over the stable surface
 * topology. This layer describes where/how the user wants to deform the body;
 * it deliberately knows nothing about stiffness, viscosity or recovery.
 */
internal object UserDeformationEvaluator {
    fun evaluate(mesh: IndexedOrbMesh, input: UserDeformationInput?): UserDeformationField {
        val target = FloatArray(mesh.vertexCount)
        if (input == null) return UserDeformationField(mesh.topology.topologyRevision, target)

        val anchor = nearestVertex(mesh, input.localPosition)
        val distances = geodesicDistances(mesh, anchor, input.radius)
        for (vertex in 0 until mesh.vertexCount) {
            val distance = distances[vertex]
            if (!distance.isFinite() || distance >= input.radius) continue
            val normalized = (distance / input.radius).coerceIn(0f, 1f)
            val core = 1f - smoothStep(normalized)
            val rise = smoothStep(((normalized - 0.38f) / 0.22f).coerceIn(0f, 1f))
            val fall = 1f - smoothStep(((normalized - 0.78f) / 0.22f).coerceIn(0f, 1f))
            val shoulder = rise * fall
            target[vertex] = -input.indentation * core +
                input.indentation * input.shoulderExpansion * shoulder
        }
        return UserDeformationField(mesh.topology.topologyRevision, target)
    }

    private fun nearestVertex(mesh: IndexedOrbMesh, point: Vector3): Int {
        var bestIndex = 0
        var bestDistance = Float.POSITIVE_INFINITY
        for (i in 0 until mesh.vertexCount) {
            val p = mesh.positionAt(i)
            val dx = p.x - point.x
            val dy = p.y - point.y
            val dz = p.z - point.z
            val distance = dx * dx + dy * dy + dz * dz
            if (distance < bestDistance) {
                bestDistance = distance
                bestIndex = i
            }
        }
        return bestIndex
    }

    private data class Node(val vertex: Int, val distance: Float)

    private fun geodesicDistances(mesh: IndexedOrbMesh, start: Int, limit: Float): FloatArray {
        val distances = FloatArray(mesh.vertexCount) { Float.POSITIVE_INFINITY }
        val queue = java.util.PriorityQueue<Node>(compareBy { it.distance })
        distances[start] = 0f
        queue.add(Node(start, 0f))
        while (queue.isNotEmpty()) {
            val current = queue.poll()
            if (current.distance != distances[current.vertex]) continue
            if (current.distance > limit) break
            for (neighbor in mesh.topology.neighborsAt(current.vertex)) {
                val a = mesh.positionAt(current.vertex)
                val b = mesh.positionAt(neighbor)
                val dx = a.x - b.x
                val dy = a.y - b.y
                val dz = a.z - b.z
                val candidate = current.distance + sqrt(dx * dx + dy * dy + dz * dz)
                if (candidate < distances[neighbor] && candidate <= limit) {
                    distances[neighbor] = candidate
                    queue.add(Node(neighbor, candidate))
                }
            }
        }
        return distances
    }

    private fun smoothStep(value: Float) = value * value * (3f - 2f * value)
}

/** Adapter from the existing pointer hit result to the user-level command. */
fun SurfaceContact.toUserDeformationInput(strength: Float = 1f): UserDeformationInput {
    require(strength.isFinite()) { "Contact strength must be finite" }
    return UserDeformationInput(
        localPosition = localPosition,
        radius = radius,
        indentation = maximumIndentation * strength.coerceIn(0f, 1f),
        shoulderExpansion = shoulderExpansion
    )
}
