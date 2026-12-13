package com.bratai.assistant.graphics.core

/**
 * Bounds the final radial deformation relative to the reference sphere.
 *
 * Values are fractions of the base radius. This is a safety envelope, not a proof
 * against self-intersection or excessive curvature.
 */
data class SphericalShapeConstraints(
    val maximumInwardDeviation: Float = 0.18f,
    val maximumOutwardDeviation: Float = 0.12f
) {
    init {
        require(maximumInwardDeviation.isFinite() && maximumInwardDeviation in 0f..0.95f) {
            "Maximum inward deviation must be within 0..0.95"
        }
        require(maximumOutwardDeviation.isFinite() && maximumOutwardDeviation in 0f..1f) {
            "Maximum outward deviation must be within 0..1"
        }
    }

    fun constrainRadialDisplacement(displacement: Float): Float {
        require(displacement.isFinite()) { "Radial displacement must be finite" }
        return displacement.coerceIn(-maximumInwardDeviation, maximumOutwardDeviation)
    }
}

/**
 * Pure shape-combination boundary for the Organic Geometry mechanism.
 *
 * Inputs are normalized radial contributions (fractions of the base radius).
 * The final combined result is constrained after summation.
 */
object ShapeDynamicsEvaluator {
    fun combineRadialContributions(
        contributions: Iterable<Float>,
        constraints: SphericalShapeConstraints = SphericalShapeConstraints()
    ): Float {
        var combined = 0f
        contributions.forEach { contribution ->
            require(contribution.isFinite()) { "Shape contribution must be finite" }
            combined += contribution
        }
        require(combined.isFinite()) { "Combined shape contribution overflowed" }
        return constraints.constrainRadialDisplacement(combined)
    }

    /**
     * Applies a localized, volume-redistributing contact field over the actual surface.
     *
     * The central contact footprint moves inward. A smooth annular shoulder moves
     * outward around it, approximating displaced material without treating vertices
     * or triangles as independent pieces. Distances are measured along mesh edges;
     * UV seam duplicates are connected by SurfaceTopology.
     *
     * This is a deterministic quasi-static deformation field, not a full continuum
     * mechanics solver. Its parameters are bounded by the shape safety envelope.
     */
    fun applySurfaceContact(
        mesh: IndexedOrbMesh,
        contact: SurfaceContact,
        elapsedSeconds: Double,
        baseRadius: Float = 1f,
        constraints: SphericalShapeConstraints = SphericalShapeConstraints()
    ): IndexedOrbMesh {
        require(elapsedSeconds.isFinite() && elapsedSeconds >= 0.0)
        require(baseRadius.isFinite() && baseRadius > 0f)
        val strength = contact.strengthAt(elapsedSeconds)
        if (strength <= 0f) return mesh

        val indices = mesh.topology.triangleIndices()
        require(contact.triangleIndex in 0 until mesh.triangleCount) {
            "Contact triangle is not part of this mesh topology"
        }
        val offset = contact.triangleIndex * 3
        val aIndex = indices[offset]
        val bIndex = indices[offset + 1]
        val cIndex = indices[offset + 2]
        val a = mesh.positionAt(aIndex)
        val b = mesh.positionAt(bIndex)
        val c = mesh.positionAt(cIndex)
        val contactPoint = weightedPoint(
            a, b, c,
            contact.barycentricA,
            contact.barycentricB,
            contact.barycentricC
        )
        val distances = geodesicDistances(
            mesh, contactPoint, aIndex, bIndex, cIndex, contact.radius
        )
        val vertexData = mesh.copyVertexData()

        for (vertex in 0 until mesh.vertexCount) {
            val distance = distances[vertex]
            if (!distance.isFinite() || distance >= contact.radius) continue
            val normalizedDistance = (distance / contact.radius).coerceIn(0f, 1f)

            // Broad, smooth compression core plus a raised shoulder. The shoulder
            // peaks outside the central 40% and fades before the contact boundary.
            val coreInfluence = 1f - smoothStep(normalizedDistance)
            val shoulderRise = smoothStep(((normalizedDistance - 0.38f) / 0.22f).coerceIn(0f, 1f))
            val shoulderFall = 1f - smoothStep(((normalizedDistance - 0.78f) / 0.22f).coerceIn(0f, 1f))
            val shoulderInfluence = shoulderRise * shoulderFall
            val contactContribution = (
                -contact.maximumIndentation * coreInfluence +
                    contact.maximumIndentation * contact.shoulderExpansion * shoulderInfluence
                ) * strength
            if (kotlin.math.abs(contactContribution) <= 1e-7f) continue

            val position = mesh.positionAt(vertex)
            val length = vectorLength(position)
            if (length <= 1e-8f) continue
            val baseDisplacement = length / baseRadius - 1f
            val finalDisplacement = constraints.constrainRadialDisplacement(
                baseDisplacement + contactContribution
            )
            val finalRadius = baseRadius * (1f + finalDisplacement)
            val scale = finalRadius / length
            val vertexOffset = vertex * IndexedOrbMesh.FLOATS_PER_VERTEX
            vertexData[vertexOffset + IndexedOrbMesh.POSITION_OFFSET] = position.x * scale
            vertexData[vertexOffset + IndexedOrbMesh.POSITION_OFFSET + 1] = position.y * scale
            vertexData[vertexOffset + IndexedOrbMesh.POSITION_OFFSET + 2] = position.z * scale

            // The preview material is unlit. A geometry-derived normal rebuild is
            // required before introducing lit surface shading.
            vertexData[vertexOffset + IndexedOrbMesh.NORMAL_OFFSET] = position.x / length
            vertexData[vertexOffset + IndexedOrbMesh.NORMAL_OFFSET + 1] = position.y / length
            vertexData[vertexOffset + IndexedOrbMesh.NORMAL_OFFSET + 2] = position.z / length
        }

        return IndexedOrbMesh.create(
            vertexData = vertexData,
            indexData = mesh.copyIndices(),
            latitudeSegments = mesh.latitudeSegments,
            longitudeSegments = mesh.longitudeSegments,
            topology = mesh.topology
        )
    }

    private data class DistanceNode(val vertex: Int, val distance: Float)

    private fun geodesicDistances(
        mesh: IndexedOrbMesh,
        contactPoint: Vector3,
        aIndex: Int,
        bIndex: Int,
        cIndex: Int,
        maximumDistance: Float
    ): FloatArray {
        val distances = FloatArray(mesh.vertexCount) { Float.POSITIVE_INFINITY }
        val queue = java.util.PriorityQueue<DistanceNode>(compareBy { it.distance })

        fun seed(vertex: Int) {
            val distance = vectorDistance(contactPoint, mesh.positionAt(vertex))
            if (distance < distances[vertex] && distance <= maximumDistance) {
                distances[vertex] = distance
                queue.add(DistanceNode(vertex, distance))
            }
        }
        seed(aIndex)
        seed(bIndex)
        seed(cIndex)

        while (queue.isNotEmpty()) {
            val current = queue.poll()
            if (current.distance != distances[current.vertex]) continue
            if (current.distance > maximumDistance) break
            mesh.topology.neighborsAt(current.vertex).forEach { neighbor ->
                val edgeLength = vectorDistance(
                    mesh.positionAt(current.vertex),
                    mesh.positionAt(neighbor)
                )
                val candidate = current.distance + edgeLength
                if (candidate < distances[neighbor] && candidate <= maximumDistance) {
                    distances[neighbor] = candidate
                    queue.add(DistanceNode(neighbor, candidate))
                }
            }
        }
        return distances
    }

    private fun weightedPoint(
        a: Vector3,
        b: Vector3,
        c: Vector3,
        wa: Float,
        wb: Float,
        wc: Float
    ) = Vector3(
        a.x * wa + b.x * wb + c.x * wc,
        a.y * wa + b.y * wb + c.y * wc,
        a.z * wa + b.z * wb + c.z * wc
    )

    private fun smoothStep(value: Float): Float = value * value * (3f - 2f * value)

    private fun vectorLength(value: Vector3): Float = kotlin.math.sqrt(
        value.x * value.x + value.y * value.y + value.z * value.z
    )

    private fun vectorDistance(a: Vector3, b: Vector3): Float = vectorLength(
        Vector3(a.x - b.x, a.y - b.y, a.z - b.z)
    )
}

/**
 * Declares how a visual component relates to the orb geometry.
 * This is a semantic contract, not a render-pass or mesh classification.
 */
enum class VisualLayerDomain {
    SURFACE_BOUND,
    GEOMETRY_REACTIVE,
    VOLUME_BOUND,
    WORLD_SPACE,
    VIEW_DEPENDENT,
    SCREEN_SPACE,
    STATE_COUPLED,
    INDEPENDENT
}

/**
 * States the minimum geometry coupling required by a visual component.
 * Surface-frame identity/revisions are mandatory only for direct surface consumers.
 */
enum class GeometryCoupling {
    DIRECT_SURFACE,
    DERIVED_GEOMETRY,
    ORB_STATE,
    NONE
}

/** Immutable declaration used by future layer registration and composition validation. */
data class VisualLayerContract(
    val layerId: String,
    val domains: Set<VisualLayerDomain>,
    val geometryCoupling: GeometryCoupling
) {
    init {
        require(layerId.isNotBlank())
        require(domains.isNotEmpty())
        require(
            (geometryCoupling == GeometryCoupling.DIRECT_SURFACE) ==
                (VisualLayerDomain.SURFACE_BOUND in domains)
        ) {
            "Direct surface coupling must be declared exactly by the surface-bound domain"
        }
        require(
            geometryCoupling != GeometryCoupling.DERIVED_GEOMETRY ||
                VisualLayerDomain.GEOMETRY_REACTIVE in domains
        ) {
            "Derived geometry coupling requires the geometry-reactive domain"
        }
        require(
            geometryCoupling != GeometryCoupling.ORB_STATE ||
                VisualLayerDomain.STATE_COUPLED in domains
        ) {
            "Orb-state coupling requires the state-coupled domain"
        }
    }
}
