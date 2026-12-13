package com.bratai.assistant.graphics.core

/**
 * Backend-neutral, immutable parameter contract for the BRAT Living Orb.
 *
 * These values describe visual intent only. They are not Filament materials,
 * GPU resources, render passes or Android UI types.
 */
data class LivingOrbParameters(
    val geometry: OrbGeometryParameters = OrbGeometryParameters(),
    val liquid: LiquidOpticsParameters = LiquidOpticsParameters(),
    val reflections: ReflectionParameters = ReflectionParameters(),
    val glow: VolumetricGlowParameters = VolumetricGlowParameters(),
    val motion: LivingMotionParameters = LivingMotionParameters(),
    val atmosphere: AtmosphericDepthParameters = AtmosphericDepthParameters(),
    val reactivity: ReactiveDynamicsParameters = ReactiveDynamicsParameters()
)

/** Normalized shape/deformation controls; amplitudes are fractions of orb radius. */
data class OrbGeometryParameters(
    val organicity: Float = 0.18f,
    val primaryDeformation: Float = 0.035f,
    val secondaryDeformation: Float = 0.012f,
    val silhouetteStability: Float = 0.82f,
    val shapeConstraints: SphericalShapeConstraints = SphericalShapeConstraints()
) {
    init {
        requireUnit(organicity, "organicity")
        requireUnit(primaryDeformation, "primaryDeformation")
        requireUnit(secondaryDeformation, "secondaryDeformation")
        requireUnit(silhouetteStability, "silhouetteStability")
    }
}

/**
 * Optical density controls for a hollow, layered body.
 * Cavity openness is deliberately explicit so glow cannot silently fill the center.
 */
data class LiquidOpticsParameters(
    val cavityOpenness: Float = 0.88f,
    val innerMembraneOpacity: Float = 0.24f,
    val bodyOpacity: Float = 0.38f,
    val outerSkinOpacity: Float = 0.16f,
    val absorption: Float = 0.22f,
    val transmission: Float = 0.78f,
    val thicknessVariation: Float = 0.42f
) {
    init {
        requireUnit(cavityOpenness, "cavityOpenness")
        requireUnit(innerMembraneOpacity, "innerMembraneOpacity")
        requireUnit(bodyOpacity, "bodyOpacity")
        requireUnit(outerSkinOpacity, "outerSkinOpacity")
        requireUnit(absorption, "absorption")
        requireUnit(transmission, "transmission")
        requireUnit(thicknessVariation, "thicknessVariation")
    }
}

/** View-dependent reflection intent, independent of any particular shader model. */
data class ReflectionParameters(
    val broadHighlightIntensity: Float = 0.62f,
    val sharpHighlightIntensity: Float = 0.34f,
    val fresnelPower: Float = 3.2f,
    val roughness: Float = 0.24f,
    val environmentReflection: Float = 0.58f
) {
    init {
        requireUnit(broadHighlightIntensity, "broadHighlightIntensity")
        requireUnit(sharpHighlightIntensity, "sharpHighlightIntensity")
        require(fresnelPower.isFinite() && fresnelPower in 0.25f..12f)
        requireUnit(roughness, "roughness")
        requireUnit(environmentReflection, "environmentReflection")
    }
}

/** Internal emission and scattering intent. Bloom remains a restrained output contribution. */
data class VolumetricGlowParameters(
    val internalEmission: Float = 0.32f,
    val scattering: Float = 0.28f,
    val bloomContribution: Float = 0.16f,
    val cavityProtection: Float = 0.92f
) {
    init {
        requireUnit(internalEmission, "internalEmission")
        requireUnit(scattering, "scattering")
        requireUnit(bloomContribution, "bloomContribution")
        requireUnit(cavityProtection, "cavityProtection")
    }
}

/** Continuous motion controls. All phases are evaluated from the shared GraphicsClock. */
data class LivingMotionParameters(
    val breathingAmplitude: Float = 0.018f,
    val flowSpeed: Float = 0.16f,
    val driftSpeed: Float = 0.035f,
    val stateResponse: Float = 0.42f
) {
    init {
        requireUnit(breathingAmplitude, "breathingAmplitude")
        requireUnit(flowSpeed, "flowSpeed")
        requireUnit(driftSpeed, "driftSpeed")
        requireUnit(stateResponse, "stateResponse")
    }
}

/** Environmental depth controls; these must never introduce a screen-space rectangle. */
data class AtmosphericDepthParameters(
    val hazeDensity: Float = 0.08f,
    val particleDensity: Float = 0.06f,
    val shadowStrength: Float = 0.18f,
    val backgroundSeparation: Float = 0.72f
) {
    init {
        requireUnit(hazeDensity, "hazeDensity")
        requireUnit(particleDensity, "particleDensity")
        requireUnit(shadowStrength, "shadowStrength")
        requireUnit(backgroundSeparation, "backgroundSeparation")
    }
}

/** Runtime-to-visual influence limits. This layer consumes state; it never owns assistant logic. */
data class ReactiveDynamicsParameters(
    val audioInfluence: Float = 0.28f,
    val stateInfluence: Float = 0.72f,
    val maximumTransient: Float = 0.35f
) {
    init {
        requireUnit(audioInfluence, "audioInfluence")
        requireUnit(stateInfluence, "stateInfluence")
        requireUnit(maximumTransient, "maximumTransient")
    }
}

enum class GraphicsQualityTier {
    LOW,
    BALANCED,
    HIGH,
    ULTRA
}

private fun requireUnit(value: Float, name: String) {
    require(value.isFinite() && value in 0f..1f) {
        "$name must be finite and within 0..1"
    }
}
