package com.bratai.assistant.graphics.core

/**
 * Backend-neutral description of one logical point on a rendered surface.
 *
 * All vector values are expressed in object-local space. This contract deliberately
 * contains no UV requirement and no renderer/GPU types. UVs belong to an optional
 * mapping owned by a mesh or material layer, not to the geometric surface itself.
 *
 * [positionLocal] is the deformed position for this frame; [restPositionLocal] is
 * the undeformed reference position. [geometricNormalLocal] describes the actual
 * deformed surface, while [surfaceDirectionLocal] identifies the radial sample
 * direction used by the current organic-sphere geometry implementation.
 */
interface SurfaceData {
    /** Explicit availability of the semantic attributes exposed by this sample. */
    val capabilities: SurfaceDataCapabilities
    val positionLocal: Vector3
    val restPositionLocal: Vector3
    val geometricNormalLocal: Vector3
    val surfaceDirectionLocal: Vector3
    val displacement: Float
    val elapsedSeconds: Double

    /**
     * Optional local tangent frame for layers that need directional surface data.
     * It is not synthesized from UVs and may be absent when the geometry backend
     * cannot provide a stable frame at a sample.
     */
    val tangentFrameLocal: SurfaceTangentFrame?
}

/**
 * Orthonormal tangent/bitangent pair in object-local space.
 * The surface normal is supplied separately by [SurfaceData.geometricNormalLocal].
 */
data class SurfaceTangentFrame(
    val tangent: Vector3,
    val bitangent: Vector3
) {
    init {
        val tangentLength = lengthSquared(tangent)
        val bitangentLength = lengthSquared(bitangent)
        val orthogonality = dot(tangent, bitangent)
        require(kotlin.math.abs(tangentLength - 1f) <= FRAME_EPSILON) {
            "Tangent must be normalized"
        }
        require(kotlin.math.abs(bitangentLength - 1f) <= FRAME_EPSILON) {
            "Bitangent must be normalized"
        }
        require(kotlin.math.abs(orthogonality) <= FRAME_EPSILON) {
            "Tangent and bitangent must be orthogonal"
        }
    }

    private companion object {
        const val FRAME_EPSILON = 0.002f

        fun lengthSquared(value: Vector3) =
            value.x * value.x + value.y * value.y + value.z * value.z

        fun dot(a: Vector3, b: Vector3) =
            a.x * b.x + a.y * b.y + a.z * b.z
    }
}
