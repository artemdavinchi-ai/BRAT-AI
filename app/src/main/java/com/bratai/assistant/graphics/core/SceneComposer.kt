package com.bratai.assistant.graphics.core

/**
 * Deterministically assembles immutable scene input into one renderer-facing frame.
 *
 * This class owns composition only: it does not simulate geometry, evaluate materials,
 * create GPU resources, or make assistant/runtime decisions.
 */
class SceneComposer(
    private val transformResolver: TransformResolver = TransformResolver()
) {
    fun compose(
        time: GraphicsFrameTime,
        visualState: GraphicsStateSnapshot,
        viewport: ViewportSize,
        nodes: List<SceneNode>,
        safeInsets: InsetsPx = InsetsPx(),
        camera: CameraModel = CameraModel(),
        qualityTier: GraphicsQualityTier = GraphicsQualityTier.BALANCED,
        orbParametersById: Map<SceneObjectId, LivingOrbParameters> = emptyMap()
    ): GraphicsFramePacket {
        // Snapshot caller-owned collections before resolving to avoid observing later mutations.
        val nodeSnapshot = nodes.toList()
        val parameterSnapshot = orbParametersById.toMap()
        val worldTransforms = transformResolver.resolve(nodeSnapshot)
        val visibility = resolveVisibility(nodeSnapshot)

        val resolvedObjects = nodeSnapshot
            .map { node ->
                ResolvedSceneObject(
                    id = node.id,
                    sceneLayer = node.sceneLayer,
                    worldTransform = worldTransforms.getValue(node.id),
                    visible = visibility.getValue(node.id),
                    renderOrder = node.renderOrder,
                    orbParameters = parameterSnapshot[node.id]
                )
            }
            .sortedWith(
                compareBy<ResolvedSceneObject> { it.sceneLayer.ordinal }
                    .thenBy { it.renderOrder }
                    .thenBy { it.id.value }
            )

        return GraphicsFramePacket(
            time = time,
            visualState = visualState,
            viewport = viewport,
            safeInsets = safeInsets,
            camera = camera,
            qualityTier = qualityTier,
            objects = resolvedObjects.toList()
        )
    }

    private fun resolveVisibility(nodes: List<SceneNode>): Map<SceneObjectId, Boolean> {
        val byId = nodes.associateBy { it.id }
        val resolved = HashMap<SceneObjectId, Boolean>()

        fun isVisible(id: SceneObjectId): Boolean {
            resolved[id]?.let { return it }
            val node = byId.getValue(id)
            val parentVisible = node.parentId?.let(::isVisible) ?: true
            return (node.visible && parentVisible).also { resolved[id] = it }
        }

        nodes.forEach { isVisible(it.id) }
        return resolved.toMap()
    }
}
