package com.bratai.assistant.graphics.core

/**
 * Semantic attributes that may be exposed by a backend-neutral surface sample.
 *
 * UV coordinates are intentionally excluded: they are optional mesh/material
 * mapping data, not an intrinsic property of a geometric surface sample.
 */
enum class SurfaceAttribute {
    POSITION_LOCAL,
    REST_POSITION_LOCAL,
    GEOMETRIC_NORMAL_LOCAL,
    SURFACE_DIRECTION_LOCAL,
    DISPLACEMENT,
    ELAPSED_SECONDS,
    TANGENT_FRAME_LOCAL
}

/**
 * Declares which semantic attributes are actually available on a surface sample.
 *
 * Consumers must check this declaration before requesting optional data. In
 * particular, an absent tangent frame must not be replaced with a fabricated
 * zero vector or a frame inferred from UV coordinates.
 */
class SurfaceDataCapabilities private constructor(
    attributes: Set<SurfaceAttribute>
) {
    private val available = attributes.toSet()

    fun supports(attribute: SurfaceAttribute): Boolean =
        attribute in available

    fun supportsAll(required: Set<SurfaceAttribute>): Boolean =
        available.containsAll(required)

    fun missing(required: Set<SurfaceAttribute>): Set<SurfaceAttribute> =
        required.filterNotTo(linkedSetOf()) { it in available }

    fun with(attribute: SurfaceAttribute): SurfaceDataCapabilities =
        SurfaceDataCapabilities(available + attribute)

    companion object {
        fun of(vararg attributes: SurfaceAttribute): SurfaceDataCapabilities =
            SurfaceDataCapabilities(attributes.toSet())

        /** Attributes guaranteed by the current organic geometry evaluator. */
        val ORGANIC_ORB_SAMPLE = of(
            SurfaceAttribute.POSITION_LOCAL,
            SurfaceAttribute.REST_POSITION_LOCAL,
            SurfaceAttribute.GEOMETRIC_NORMAL_LOCAL,
            SurfaceAttribute.SURFACE_DIRECTION_LOCAL,
            SurfaceAttribute.DISPLACEMENT,
            SurfaceAttribute.ELAPSED_SECONDS
        )

        /** Capability set for samples that also carry a valid tangent frame. */
        val ORGANIC_ORB_SAMPLE_WITH_TANGENT_FRAME =
            ORGANIC_ORB_SAMPLE.with(SurfaceAttribute.TANGENT_FRAME_LOCAL)
    }
}
