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
    /**
     * Resolved square allocation for the orb in physical screen pixels.
     * It is derived once per immutable frame from the viewport and current system insets.
     */
    val orbViewport: ViewportRect = OrbViewportLayoutResolver.resolve(
        viewport = viewport,
        safeInsets = safeInsets
    )

    init {
        require(safeInsets.left + safeInsets.right < viewport.widthPx)
        require(safeInsets.top + safeInsets.bottom < viewport.heightPx)
        require(objects.map { it.id }.toSet().size == objects.size) {
            "Scene object IDs must be unique within a frame"
        }
    }
}

/**
 * Resolved object data for a single frame. World matrices preserve the full
 * parent-composed transform, including cases that cannot be represented as TRS.
 */
data class ResolvedSceneObject(
    val id: SceneObjectId,
    val sceneLayer: SceneLayer,
    val worldTransform: Matrix4x4,
    val visible: Boolean = true,
    val renderOrder: Int = 0,
    val orbParameters: LivingOrbParameters? = null,
    val surfaceContact: SurfaceContact? = null,
    /** Completed backend-neutral geometry; renderers upload it without simulating it. */
    val orbMesh: IndexedOrbMesh? = null
)
