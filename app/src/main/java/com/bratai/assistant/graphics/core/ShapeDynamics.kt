package com.bratai.assistant.graphics.core

/**
 * Bounds the final radial deformation relative to the reference sphere.
 *
 * Values are fractions of the base radius. This is a first safety envelope, not
 * a complete proof against self-intersection or excessive curvature.
 */
data class SphericalShapeConstraints(
    val maximumInwardDeviation: Float = 0.08f,
    val maximumOutwardDeviation: Float = 0.08f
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
 * The final combined result is constrained after summation: individually bounded
 * contributions must not be allowed to exceed the shape envelope when combined.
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
