package com.bratai.assistant.graphics.core

/**
 * Immutable hand-off boundary between BRAT-owned scene preparation and a renderer.
 * This initial contract deliberately carries semantic scene data, not GPU resources.
 */
data class GraphicsFramePacket(
    val time: GraphicsFrameTime,
    val visualState: GraphicsStateSnapshot,
    val viewport: ViewportSize,
    val safeInsets: InsetsPx = InsetsPx(),
    val camera: CameraModel = CameraModel(),
    val qualityTier: GraphicsQualityTier = GraphicsQualityTier.BALANCED,
    val objects: List<ResolvedSceneObject>
) {
    init {
        require(safeInsets.left + safeInsets.right < viewport.widthPx)
        require(safeInsets.top + safeInsets.bottom < viewport.heightPx)
        require(objects.map { it.id }.toSet().size == objects.size) {
            "Scene object IDs must be unique within a frame"
        }
    }
}

/**
 * Resolved object data for a single frame. The visual parameter bundle remains
 * backend-neutral and can later be expanded with typed per-object components.
 */
data class ResolvedSceneObject(
    val id: SceneObjectId,
    val sceneLayer: SceneLayer,
    val worldTransform: Transform3D,
    val visible: Boolean = true,
    val renderOrder: Int = 0,
    val orbParameters: LivingOrbParameters? = null
)
