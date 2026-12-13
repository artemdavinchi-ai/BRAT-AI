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
    val shoulderExpansion: Float = 0.42f,
    val contactTriangleIndex: Int? = null,
    val barycentricA: Float = 1f,
    val barycentricB: Float = 0f,
    val barycentricC: Float = 0f
) {
    init {
        require(radius.isFinite() && radius > 0f)
        require(indentation.isFinite() && indentation in 0f..0.25f)
        require(shoulderExpansion.isFinite() && shoulderExpansion in 0f..1f)
        require(contactTriangleIndex == null || contactTriangleIndex >= 0)
        require(barycentricA.isFinite() && barycentricB.isFinite() && barycentricC.isFinite())
        require(barycentricA >= 0f && barycentricB >= 0f && barycentricC >= 0f)
        require(kotlin.math.abs(barycentricA + barycentricB + barycentricC - 1f) <= 0.002f)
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

        val distances = if (input.contactTriangleIndex != null) {
            geodesicDistances(mesh, input)
        } else {
            geodesicDistances(mesh, nearestVertex(mesh, input.localPosition), input.radius)
        }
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

    private fun geodesicDistances(
        mesh: IndexedOrbMesh,
        input: UserDeformationInput
    ): FloatArray {
        val indices = mesh.topology.triangleIndices()
        val triangle = input.contactTriangleIndex
            ?: error("A contact triangle is required for barycentric anchoring")
        require(triangle in 0 until mesh.triangleCount) {
            "Contact triangle is not part of the rest-surface topology"
        }
        val offset = triangle * 3
        val aIndex = indices[offset]
        val bIndex = indices[offset + 1]
        val cIndex = indices[offset + 2]
        val a = mesh.positionAt(aIndex)
        val b = mesh.positionAt(bIndex)
        val c = mesh.positionAt(cIndex)
        val point = Vector3(
            a.x * input.barycentricA + b.x * input.barycentricB + c.x * input.barycentricC,
            a.y * input.barycentricA + b.y * input.barycentricB + c.y * input.barycentricC,
            a.z * input.barycentricA + b.z * input.barycentricB + c.z * input.barycentricC
        )
        return geodesicDistancesFromSeeds(
            mesh,
            listOf(aIndex, bIndex, cIndex),
            point,
            input.radius
        )
    }

    private fun geodesicDistances(
        mesh: IndexedOrbMesh,
        start: Int,
        limit: Float
    ): FloatArray = geodesicDistancesFromSeeds(
        mesh, listOf(start), mesh.positionAt(start), limit
    )

    private fun geodesicDistancesFromSeeds(
        mesh: IndexedOrbMesh,
        seeds: List<Int>,
        origin: Vector3,
        limit: Float
    ): FloatArray {
        val distances = FloatArray(mesh.vertexCount) { Float.POSITIVE_INFINITY }
        val queue = java.util.PriorityQueue<Node>(compareBy { it.distance })

        seeds.forEach { vertex ->
            val position = mesh.positionAt(vertex)
            val dx = position.x - origin.x
            val dy = position.y - origin.y
            val dz = position.z - origin.z
            val initialDistance = sqrt(dx * dx + dy * dy + dz * dz)
            if (initialDistance <= limit && initialDistance < distances[vertex]) {
                distances[vertex] = initialDistance
                queue.add(Node(vertex, initialDistance))
            }
        }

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
        shoulderExpansion = shoulderExpansion,
        contactTriangleIndex = triangleIndex,
        barycentricA = barycentricA,
        barycentricB = barycentricB,
        barycentricC = barycentricC
    )
}
