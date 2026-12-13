package com.bratai.assistant.graphics.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * CPU-side indexed triangle mesh for the Living Orb's outer organic surface.
 *
 * Vertex layout is interleaved: position.xyz, normal.xyz, uv.xy (8 floats).
 * The mesh owns its buffers and exposes defensive copies for renderer upload.
 * Seam vertices are duplicated for continuous UV mapping; poles are single vertices.
 */
class IndexedOrbMesh private constructor(
    private val vertexData: FloatArray,
    private val indexData: IntArray,
    val latitudeSegments: Int,
    val longitudeSegments: Int,
    internal val topology: SurfaceTopology
) {
    val vertexCount: Int
        get() = vertexData.size / FLOATS_PER_VERTEX

    val indexCount: Int
        get() = indexData.size

    val triangleCount: Int
        get() = indexData.size / 3

    /** Returns an interleaved copy: position.xyz, normal.xyz, uv.xy. */
    fun copyInterleavedVertices(): FloatArray = vertexData.copyOf()

    internal fun copyVertexData(): FloatArray = vertexData.copyOf()

    /** Returns a defensive copy of triangle indices. */
    fun copyIndices(): IntArray = indexData.copyOf()

    fun positionAt(vertexIndex: Int): Vector3 = vectorAt(vertexIndex, POSITION_OFFSET)

    fun normalAt(vertexIndex: Int): Vector3 = vectorAt(vertexIndex, NORMAL_OFFSET)

    /**
     * Rebuilds geometric vertex normals from the actual indexed surface.
     * UV seam duplicates are welded for accumulation, then receive the same normal.
     */
    internal fun withRecomputedNormals(): IndexedOrbMesh {
        val data = vertexData.copyOf()
        val accumulated = Array(vertexCount) { FloatArray(3) }
        fun accumulate(vertex: Int, nx: Float, ny: Float, nz: Float) {
            accumulated[vertex][0] += nx
            accumulated[vertex][1] += ny
            accumulated[vertex][2] += nz
        }
        for (offset in indexData.indices step 3) {
            val ia = indexData[offset]
            val ib = indexData[offset + 1]
            val ic = indexData[offset + 2]
            val a = positionAt(ia)
            val b = positionAt(ib)
            val c = positionAt(ic)
            val abx = b.x - a.x
            val aby = b.y - a.y
            val abz = b.z - a.z
            val acx = c.x - a.x
            val acy = c.y - a.y
            val acz = c.z - a.z
            val nx = aby * acz - abz * acy
            val ny = abz * acx - abx * acz
            val nz = abx * acy - aby * acx
            accumulate(ia, nx, ny, nz)
            accumulate(ib, nx, ny, nz)
            accumulate(ic, nx, ny, nz)
        }

        topology.seamPairs().forEach { (a, b) ->
            val x = accumulated[a][0] + accumulated[b][0]
            val y = accumulated[a][1] + accumulated[b][1]
            val z = accumulated[a][2] + accumulated[b][2]
            accumulated[a][0] = x
            accumulated[a][1] = y
            accumulated[a][2] = z
            accumulated[b][0] = x
            accumulated[b][1] = y
            accumulated[b][2] = z
        }

        for (vertex in 0 until vertexCount) {
            val normal = accumulated[vertex]
            val length = kotlin.math.sqrt(
                normal[0] * normal[0] + normal[1] * normal[1] + normal[2] * normal[2]
            )
            val fallback = normalAt(vertex)
            val nx = if (length > 1e-8f) normal[0] / length else fallback.x
            val ny = if (length > 1e-8f) normal[1] / length else fallback.y
            val nz = if (length > 1e-8f) normal[2] / length else fallback.z
            val target = vertex * FLOATS_PER_VERTEX + NORMAL_OFFSET
            data[target] = nx
            data[target + 1] = ny
            data[target + 2] = nz
        }

        return create(data, indexData, latitudeSegments, longitudeSegments, topology)
    }

    fun uvAt(vertexIndex: Int): Pair<Float, Float> {
        require(vertexIndex in 0 until vertexCount)
        val offset = vertexIndex * FLOATS_PER_VERTEX + UV_OFFSET
        return vertexData[offset] to vertexData[offset + 1]
    }

    private fun vectorAt(vertexIndex: Int, offsetInVertex: Int): Vector3 {
        require(vertexIndex in 0 until vertexCount)
        val offset = vertexIndex * FLOATS_PER_VERTEX + offsetInVertex
        return Vector3(vertexData[offset], vertexData[offset + 1], vertexData[offset + 2])
    }

    internal companion object {
        const val FLOATS_PER_VERTEX = 8
        const val POSITION_OFFSET = 0
        const val NORMAL_OFFSET = 3
        const val UV_OFFSET = 6

        fun create(
            vertexData: FloatArray,
            indexData: IntArray,
            latitudeSegments: Int,
            longitudeSegments: Int,
            topology: SurfaceTopology
        ) = IndexedOrbMesh(
            vertexData.copyOf(),
            indexData.copyOf(),
            latitudeSegments,
            longitudeSegments,
            topology
        )
    }
}

/**
 * Builds a closed UV-mapped sphere topology and samples every vertex from the
 * backend-neutral OrganicGeometryEvaluator. No renderer or GPU API is involved.
 */
object OrganicOrbMeshGenerator {
    private const val MIN_SEGMENTS = 3
    private const val MAX_SEGMENTS = 512
    private val topologyCache = java.util.concurrent.ConcurrentHashMap<Long, SurfaceTopology>()

    fun generate(
        latitudeSegments: Int = 48,
        longitudeSegments: Int = 64,
        elapsedSeconds: Double = 0.0,
        parameters: OrbGeometryParameters = OrbGeometryParameters(),
        baseRadius: Float = 1f,
        calculateNormals: Boolean = true,
        surfaceContact: SurfaceContact? = null
    ): IndexedOrbMesh {
        require(latitudeSegments in MIN_SEGMENTS..MAX_SEGMENTS) {
            "Latitude segments must be in $MIN_SEGMENTS..$MAX_SEGMENTS"
        }
        require(longitudeSegments in MIN_SEGMENTS..MAX_SEGMENTS) {
            "Longitude segments must be in $MIN_SEGMENTS..$MAX_SEGMENTS"
        }

        // Two unique poles plus latitudeSegments - 1 rings. Each ring duplicates
        // its longitude seam so UVs can span 0..1 without texture interpolation jumps.
        val ringVertexCount = longitudeSegments + 1
        val vertexCount = 2 + (latitudeSegments - 1) * ringVertexCount
        val indexCount = longitudeSegments * 6 * (latitudeSegments - 1)
        val vertices = FloatArray(vertexCount * IndexedOrbMesh.FLOATS_PER_VERTEX)
        val indices = IntArray(indexCount)
        var vertexCursor = 0

        fun putVertex(direction: Vector3, u: Float, v: Float) {
            val sample = OrganicGeometryEvaluator.evaluate(
                direction = direction,
                elapsedSeconds = elapsedSeconds,
                parameters = parameters,
                baseRadius = baseRadius,
                calculateNormal = calculateNormals
            )
            vertices[vertexCursor++] = sample.position.x
            vertices[vertexCursor++] = sample.position.y
            vertices[vertexCursor++] = sample.position.z
            vertices[vertexCursor++] = sample.normal.x
            vertices[vertexCursor++] = sample.normal.y
            vertices[vertexCursor++] = sample.normal.z
            vertices[vertexCursor++] = u
            vertices[vertexCursor++] = v
        }

        putVertex(Vector3(0f, 1f, 0f), 0.5f, 0f)

        for (latitude in 1 until latitudeSegments) {
            val v = latitude.toFloat() / latitudeSegments
            val theta = PI * v
            val sinTheta = sin(theta).toFloat()
            val cosTheta = cos(theta).toFloat()

            for (longitude in 0..longitudeSegments) {
                val u = longitude.toFloat() / longitudeSegments
                val phi = 2.0 * PI * u
                val direction = Vector3(
                    (cos(phi) * sinTheta).toFloat(),
                    cosTheta,
                    (sin(phi) * sinTheta).toFloat()
                )
                putVertex(direction, u, v)
            }
        }

        val bottomIndex = vertexCount - 1
        putVertex(Vector3(0f, -1f, 0f), 0.5f, 1f)

        var indexCursor = 0
        val firstRing = 1

        // Top cap: winding faces outwards.
        for (longitude in 0 until longitudeSegments) {
            val current = firstRing + longitude
            val next = current + 1
            indices[indexCursor++] = 0
            indices[indexCursor++] = next
            indices[indexCursor++] = current
        }

        // Middle bands: two outward-facing triangles per quad.
        for (latitude in 1 until latitudeSegments - 1) {
            val upperRing = firstRing + (latitude - 1) * ringVertexCount
            val lowerRing = upperRing + ringVertexCount
            for (longitude in 0 until longitudeSegments) {
                val upperCurrent = upperRing + longitude
                val upperNext = upperCurrent + 1
                val lowerCurrent = lowerRing + longitude
                val lowerNext = lowerCurrent + 1

                indices[indexCursor++] = upperCurrent
                indices[indexCursor++] = upperNext
                indices[indexCursor++] = lowerCurrent

                indices[indexCursor++] = upperNext
                indices[indexCursor++] = lowerNext
                indices[indexCursor++] = lowerCurrent
            }
        }

        // Bottom cap: winding faces outwards.
        val lastRing = firstRing + (latitudeSegments - 2) * ringVertexCount
        for (longitude in 0 until longitudeSegments) {
            val current = lastRing + longitude
            val next = current + 1
            indices[indexCursor++] = bottomIndex
            indices[indexCursor++] = current
            indices[indexCursor++] = next
        }

        check(vertexCursor == vertices.size)
        check(indexCursor == indices.size)
        val topologyKey = (latitudeSegments.toLong() shl 32) or (longitudeSegments.toLong() and 0xffffffffL)
        val topology = topologyCache.computeIfAbsent(topologyKey) {
            val seamPairs = (1 until latitudeSegments).map { latitude ->
                val start = firstRing + (latitude - 1) * ringVertexCount
                start to (start + longitudeSegments)
            }
            SurfaceTopology.create(
                vertexCount = vertexCount,
                indices = indices,
                seamPairs = seamPairs,
                topologyRevision = topologyKey
            )
        }
        val baseMesh = IndexedOrbMesh.create(
            vertices, indices, latitudeSegments, longitudeSegments, topology
        )
        return surfaceContact?.let { contact ->
            ShapeDynamicsEvaluator.applySurfaceContact(
                mesh = baseMesh,
                contact = contact,
                elapsedSeconds = elapsedSeconds,
                baseRadius = baseRadius,
                constraints = parameters.shapeConstraints
            )
        } ?: baseMesh
    }
}
