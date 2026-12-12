package com.bratai.assistant.graphics.core

/**
 * Backend-neutral scene graph descriptions. Parent-child relationships are logical;
 * a later transform resolver computes world transforms without mutating these nodes.
 */
data class SceneNode(
    val id: SceneObjectId,
    val parentId: SceneObjectId? = null,
    val localTransform: Transform3D = Transform3D.IDENTITY,
    val sceneLayer: SceneLayer = SceneLayer.MIDGROUND,
    val visible: Boolean = true,
    val renderOrder: Int = 0
) {
    init {
        require(parentId != id) { "A scene node cannot parent itself" }
    }
}

data class ViewportSize(
    val widthPx: Int,
    val heightPx: Int,
    val density: Float = 1f
) {
    init {
        require(widthPx > 0 && heightPx > 0)
        require(density.isFinite() && density > 0f)
    }

    val aspectRatio: Float
        get() = widthPx.toFloat() / heightPx.toFloat()
}

data class InsetsPx(
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0
) {
    init {
        require(left >= 0 && top >= 0 && right >= 0 && bottom >= 0)
    }
}

/** Screen-space allocation request. Fractions are relative to the usable viewport. */
data class OrbLayoutRequest(
    val targetAreaFraction: Float = 0.225f,
    val preferredDiameterIncrease: Float = 0.18f,
    val horizontalAnchor: ScreenAnchor = ScreenAnchor.CENTER,
    val verticalAnchor: ScreenAnchor = ScreenAnchor.CENTER,
    val offsetFractionX: Float = 0f,
    val offsetFractionY: Float = 0f,
    val minimumMarginFraction: Float = 0.04f
) {
    init {
        require(targetAreaFraction.isFinite() && targetAreaFraction in 0.05f..0.5f)
        require(preferredDiameterIncrease.isFinite() && preferredDiameterIncrease in 0f..0.5f)
        require(offsetFractionX.isFinite() && offsetFractionY.isFinite())
        require(minimumMarginFraction.isFinite() && minimumMarginFraction in 0f..0.2f)
    }
}

enum class ScreenAnchor {
    START,
    CENTER,
    END
}

/** Resolved screen-space rectangle, in physical pixels. */
data class ViewportRect(
    val leftPx: Float,
    val topPx: Float,
    val widthPx: Float,
    val heightPx: Float
) {
    init {
        require(leftPx.isFinite() && topPx.isFinite())
        require(widthPx.isFinite() && heightPx.isFinite())
        require(widthPx > 0f && heightPx > 0f)
    }
}

/** Camera intent only. Projection matrix construction belongs to the spatial resolver. */
data class CameraModel(
    val position: Vector3 = Vector3(0f, 0f, 3f),
    val orientation: Quaternion = Quaternion.IDENTITY,
    val verticalFovDegrees: Float = 45f,
    val nearPlane: Float = 0.05f,
    val farPlane: Float = 100f
) {
    init {
        require(verticalFovDegrees.isFinite() && verticalFovDegrees in 1f..179f)
        require(nearPlane.isFinite() && nearPlane > 0f)
        require(farPlane.isFinite() && farPlane > nearPlane)
    }
}
