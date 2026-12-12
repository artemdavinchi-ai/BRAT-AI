package com.bratai.assistant.graphics.core

/**
 * BRAT-owned semantic graphics layers. These describe responsibilities, not render passes.
 * The first five form the orb; the final two support its environment and reactivity.
 */
enum class GraphicsLayer(val group: LayerGroup) {
    ORGANIC_GEOMETRY(LayerGroup.ORB_CORE),
    LIQUID_MATERIAL(LayerGroup.ORB_CORE),
    DYNAMIC_REFLECTIONS(LayerGroup.ORB_CORE),
    VOLUMETRIC_GLOW(LayerGroup.ORB_CORE),
    LIVING_MOTION(LayerGroup.ORB_CORE),
    ATMOSPHERIC_DEPTH(LayerGroup.AUXILIARY),
    REACTIVE_DYNAMICS(LayerGroup.AUXILIARY)
}

enum class LayerGroup { ORB_CORE, AUXILIARY }

/** Semantic scene depth. These are not required to map one-to-one to GPU passes. */
enum class SceneLayer {
    BACKGROUND,
    MIDGROUND,
    FOREGROUND,
    STRATOSPHERE
}

enum class AssistantVisualState {
    IDLE,
    LISTENING,
    PROCESSING,
    SPEAKING,
    ERROR
}

data class GraphicsFrameTime(
    val elapsedSeconds: Double,
    val deltaSeconds: Double,
    val frameIndex: Long
) {
    init {
        require(elapsedSeconds >= 0.0)
        require(deltaSeconds >= 0.0)
        require(frameIndex >= 0L)
    }
}

data class GraphicsStateSnapshot(
    val state: AssistantVisualState = AssistantVisualState.IDLE,
    val audioLevel: Float = 0f
) {
    init {
        require(audioLevel.isFinite())
    }

    val normalizedAudioLevel: Float
        get() = audioLevel.coerceIn(0f, 1f)
}

/** Capability facts only. Quality decisions belong to a later quality governor. */
data class GraphicsDeviceCapabilities(
    val supportsVulkan: Boolean,
    val supportsOpenGles3: Boolean,
    val displayRefreshRateHz: Float,
    val maxTextureSize: Int
) {
    init {
        require(displayRefreshRateHz > 0f && displayRefreshRateHz.isFinite())
        require(maxTextureSize > 0)
        require(supportsVulkan || supportsOpenGles3) {
            "At least one supported graphics backend is required"
        }
    }
}
