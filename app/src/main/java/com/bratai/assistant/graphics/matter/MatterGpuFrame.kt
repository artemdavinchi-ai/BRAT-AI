package com.bratai.assistant.graphics.matter

/**
 * Flat, renderer-independent snapshot of the accepted CPU matter model.
 *
 * Arrays are packed in explicit scalar order so the native Vulkan backend can upload
 * persistent SSBOs without depending on Kotlin object layout or renderer vertex formats.
 * This is a transfer contract only; it does not change the authoritative CPU solver.
 */
data class MatterGpuFrame(
    val nodeCount: Int,
    val edgeCount: Int,
    val triangleCount: Int,
    val contactCount: Int,
    val restPositions: FloatArray,
    val restNormals: FloatArray,
    val masses: FloatArray,
    val edgeIndices: IntArray,
    val edgeWeights: FloatArray,
    /** CSR adjacency: edgeOffsets[node..node+1] indexes edgeReferences. */
    val edgeOffsets: IntArray,
    val edgeReferences: IntArray,
    val triangleIndices: IntArray,
    /** CSR adjacency: triangleOffsets[node..node+1] indexes triangleReferences. */
    val triangleOffsets: IntArray,
    val triangleReferences: IntArray,
    val positions: FloatArray,
    val velocities: FloatArray,
    val contactPositionRadius: FloatArray,
    val contactPressure: FloatArray,
    val material: FloatArray,
    val maximumSubsteps: Int,
    val signedRestVolume: Float,
    val deltaSeconds: Float
) {
    init {
        require(nodeCount >= 3)
        require(edgeCount > 0)
        require(triangleCount > 0)
        require(contactCount >= 0)
        require(restPositions.size == nodeCount * VECTOR_COMPONENTS)
        require(restNormals.size == nodeCount * VECTOR_COMPONENTS)
        require(masses.size == nodeCount)
        require(edgeIndices.size == edgeCount * EDGE_COMPONENTS)
        require(edgeWeights.size == edgeCount)
        require(edgeOffsets.size == nodeCount + 1)
        require(edgeReferences.size == edgeCount * 2)
        require(edgeOffsets.first() == 0 && edgeOffsets.last() == edgeReferences.size)
        require((1 until edgeOffsets.size).all { edgeOffsets[it - 1] <= edgeOffsets[it] })
        require(edgeReferences.all { it in 0 until edgeCount })
        require(triangleIndices.size == triangleCount * TRIANGLE_COMPONENTS)
        require(triangleOffsets.size == nodeCount + 1)
        require(triangleReferences.size == triangleCount * 3)
        require(triangleOffsets.first() == 0 && triangleOffsets.last() == triangleReferences.size)
        require((1 until triangleOffsets.size).all { triangleOffsets[it - 1] <= triangleOffsets[it] })
        require(triangleReferences.all { it in 0 until triangleCount })
        require(positions.size == nodeCount * VECTOR_COMPONENTS)
        require(velocities.size == nodeCount * VECTOR_COMPONENTS)
        require(contactPositionRadius.size == contactCount * CONTACT_COMPONENTS)
        require(contactPressure.size == contactCount)
        require(material.size == MATERIAL_COMPONENTS)
        require(maximumSubsteps > 0)
        require(signedRestVolume.isFinite())
        require(deltaSeconds.isFinite() && deltaSeconds >= 0f)
        require(restPositions.all(Float::isFinite))
        require(restNormals.all(Float::isFinite))
        require(masses.all { it.isFinite() && it > 0f })
        require(edgeWeights.all { it.isFinite() && it >= 0f })
        require(positions.all(Float::isFinite))
        require(velocities.all(Float::isFinite))
        require(contactPositionRadius.all(Float::isFinite))
        require(contactPressure.all { it.isFinite() && it >= 0f })
        require(material.all { it.isFinite() && it >= 0f })
    }

    companion object {
        const val VECTOR_COMPONENTS = 3
        const val EDGE_COMPONENTS = 2
        const val TRIANGLE_COMPONENTS = 3
        const val CONTACT_COMPONENTS = 4
        const val MATERIAL_COMPONENTS = 6

        /**
         * Preserves the exact topology and material inputs consumed by
         * SurfaceFieldMatterSolver.stepOnce. No UV or renderer-specific data is included.
         */
        fun pack(
            rest: MatterRestSurface,
            state: MatterState,
            contacts: List<MatterContact>,
            material: MatterMaterial,
            deltaSeconds: Float
        ): MatterGpuFrame {
            val nodeCount = rest.positions.size
            require(state.positions.size == nodeCount)
            require(state.velocities.size == nodeCount)
            require(deltaSeconds.isFinite() && deltaSeconds >= 0f)

            fun flattenVectors(values: List<MatterVector3>) = FloatArray(values.size * 3).also { out ->
                values.forEachIndexed { index, value ->
                    val offset = index * 3
                    out[offset] = value.x
                    out[offset + 1] = value.y
                    out[offset + 2] = value.z
                }
            }

            val edges = rest.topology.edges
            val edgeIndices = IntArray(edges.size * 2)
            edges.forEachIndexed { index, edge ->
                edgeIndices[index * 2] = edge.first
                edgeIndices[index * 2 + 1] = edge.second
            }

            val triangles = rest.topology.triangles.copyOf()

            // Build compact per-node incidence lists once on the CPU. GPU force kernels
            // can now gather only adjacent edges/faces instead of scanning the whole mesh.
            val incidentEdges = Array(nodeCount) { ArrayList<Int>() }
            edges.forEachIndexed { edgeIndex, (a, b) ->
                incidentEdges[a].add(edgeIndex)
                incidentEdges[b].add(edgeIndex)
            }
            val edgeOffsets = IntArray(nodeCount + 1)
            val edgeReferences = IntArray(edges.size * 2)
            var edgeCursor = 0
            for (node in 0 until nodeCount) {
                edgeOffsets[node] = edgeCursor
                incidentEdges[node].forEach { edgeReferences[edgeCursor++] = it }
            }
            edgeOffsets[nodeCount] = edgeCursor

            val incidentTriangles = Array(nodeCount) { ArrayList<Int>() }
            for (triangleIndex in triangles.indices step 3) {
                val face = triangleIndex / 3
                incidentTriangles[triangles[triangleIndex]].add(face)
                incidentTriangles[triangles[triangleIndex + 1]].add(face)
                incidentTriangles[triangles[triangleIndex + 2]].add(face)
            }
            val triangleOffsets = IntArray(nodeCount + 1)
            val triangleReferences = IntArray(triangles.size)
            var triangleCursor = 0
            for (node in 0 until nodeCount) {
                triangleOffsets[node] = triangleCursor
                incidentTriangles[node].forEach { triangleReferences[triangleCursor++] = it }
            }
            triangleOffsets[nodeCount] = triangleCursor

            val contactData = FloatArray(contacts.size * 4)
            val pressureData = FloatArray(contacts.size)
            contacts.forEachIndexed { index, contact ->
                val offset = index * 4
                contactData[offset] = contact.position.x
                contactData[offset + 1] = contact.position.y
                contactData[offset + 2] = contact.position.z
                contactData[offset + 3] = contact.radius
                pressureData[index] = contact.pressure
            }

            return MatterGpuFrame(
                nodeCount = nodeCount,
                edgeCount = edges.size,
                triangleCount = triangles.size / 3,
                contactCount = contacts.size,
                restPositions = flattenVectors(rest.positions),
                restNormals = flattenVectors(rest.normals),
                masses = rest.masses.copyOf(),
                edgeIndices = edgeIndices,
                edgeWeights = rest.edgeWeights.copyOf(),
                edgeOffsets = edgeOffsets,
                edgeReferences = edgeReferences,
                triangleIndices = triangles,
                triangleOffsets = triangleOffsets,
                triangleReferences = triangleReferences,
                positions = flattenVectors(state.positions),
                velocities = flattenVectors(state.velocities),
                contactPositionRadius = contactData,
                contactPressure = pressureData,
                material = floatArrayOf(
                    material.cohesion,
                    material.viscosity,
                    material.shapeMemory,
                    material.volumeStiffness,
                    material.maximumDisplacement,
                    material.maximumSubstepSeconds
                ),
                maximumSubsteps = material.maximumSubsteps,
                signedRestVolume = rest.signedRestVolume,
                deltaSeconds = deltaSeconds
            )
        }
    }
}
