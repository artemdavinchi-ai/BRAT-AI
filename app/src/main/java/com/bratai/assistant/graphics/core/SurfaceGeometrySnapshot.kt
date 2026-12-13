package com.bratai.assistant.graphics.core

import kotlin.math.max
import kotlin.math.min

/**
 * Immutable CPU-side snapshot of the exact indexed surface used for a rendered geometry
 * revision. Positions and bounds are object-local; topology and positions are captured
 * together so hit testing can never mix frames.
 */
class SurfaceGeometrySnapshot private constructor(
    val geometryRevision: Long,
    val simulationTimeSeconds: Double,
    private val positions: FloatArray,
    val topology: SurfaceTopology,
    val bounds: SurfaceBounds
) {
    val vertexCount: Int get() = positions.size / 3
    val triangleCount: Int get() = topology.triangleCount
    val topologyRevision: Long get() = topology.topologyRevision

    fun positionAt(index: Int): Vector3 {
        require(index in 0 until vertexCount)
        val offset = index * 3
        return Vector3(positions[offset], positions[offset + 1], positions[offset + 2])
    }

    fun copyIndices(): IntArray = topology.triangleIndices().copyOf()

    companion object {
        fun fromMesh(
            mesh: IndexedOrbMesh,
            geometryRevision: Long,
            simulationTimeSeconds: Double
        ): SurfaceGeometrySnapshot {
            require(geometryRevision > 0L)
            require(simulationTimeSeconds.isFinite() && simulationTimeSeconds >= 0.0)
            val positions = FloatArray(mesh.vertexCount * 3)
            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            var maxZ = Float.NEGATIVE_INFINITY
            for (i in 0 until mesh.vertexCount) {
                val p = mesh.positionAt(i)
                val offset = i * 3
                positions[offset] = p.x
                positions[offset + 1] = p.y
                positions[offset + 2] = p.z
                minX = min(minX, p.x); minY = min(minY, p.y); minZ = min(minZ, p.z)
                maxX = max(maxX, p.x); maxY = max(maxY, p.y); maxZ = max(maxZ, p.z)
            }
            return SurfaceGeometrySnapshot(
                geometryRevision,
                simulationTimeSeconds,
                positions,
                mesh.topology,
                SurfaceBounds(
                    Vector3(minX, minY, minZ),
                    Vector3(maxX, maxY, maxZ)
                )
            )
        }
    }

    internal fun triangleIndices(): IntArray = topology.triangleIndices()
}

/** Exact axis-aligned bounds of the sampled mesh vertices in object-local space. */
data class SurfaceBounds(val minimum: Vector3, val maximum: Vector3) {
    init {
        require(minimum.x <= maximum.x && minimum.y <= maximum.y && minimum.z <= maximum.z)
    }
}

/** A ray/surface intersection expressed in the surface's local coordinate space. */
data class SurfaceRayHit(
    val localPosition: Vector3,
    val localNormal: Vector3,
    val triangleIndex: Int,
    val distanceLocal: Float,
    val barycentricA: Float,
    val barycentricB: Float,
    val barycentricC: Float
) {
    init {
        require(triangleIndex >= 0)
        require(distanceLocal.isFinite() && distanceLocal >= 0f)
        require(barycentricA.isFinite() && barycentricB.isFinite() && barycentricC.isFinite())
        require(kotlin.math.abs(barycentricA + barycentricB + barycentricC - 1f) <= 0.002f)
    }
}

/**
 * Optional renderer capability exposing the latest geometry snapshot actually uploaded
 * for display. The contract is backend-neutral; interaction code never queries GPU APIs.
 */
interface SurfaceGeometrySnapshotProvider {
    val currentSurfaceGeometry: SurfaceGeometrySnapshot?
}
