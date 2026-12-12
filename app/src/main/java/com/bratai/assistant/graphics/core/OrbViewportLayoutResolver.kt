package com.bratai.assistant.graphics.core

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Converts an area-based orb layout request into a safe, circular screen rect.
 * All output coordinates are physical pixels; density is retained by ViewportSize
 * for future dp-aware consumers but is not applied a second time here.
 */
object OrbViewportLayoutResolver {
    fun resolve(
        viewport: ViewportSize,
        safeInsets: InsetsPx = InsetsPx(),
        request: OrbLayoutRequest = OrbLayoutRequest()
    ): ViewportRect {
        require(safeInsets.left + safeInsets.right < viewport.widthPx)
        require(safeInsets.top + safeInsets.bottom < viewport.heightPx)

        val usableLeft = safeInsets.left.toFloat()
        val usableTop = safeInsets.top.toFloat()
        val usableWidth = (viewport.widthPx - safeInsets.left - safeInsets.right).toFloat()
        val usableHeight = (viewport.heightPx - safeInsets.top - safeInsets.bottom).toFloat()
        val margin = min(usableWidth, usableHeight) * request.minimumMarginFraction
        val maxDiameter = min(usableWidth, usableHeight) - 2f * margin
        require(maxDiameter > 0f) { "Viewport has no usable area for the orb" }

        val targetArea = usableWidth.toDouble() * usableHeight.toDouble() *
            request.targetAreaFraction.toDouble()
        val areaBasedDiameter = sqrt(4.0 * targetArea / PI).toFloat()
        val preferredDiameter = areaBasedDiameter * (1f + request.preferredDiameterIncrease)
        val diameter = preferredDiameter.coerceIn(1f, maxDiameter)

        fun anchorCenter(
            anchor: ScreenAnchor,
            start: Float,
            extent: Float,
            offsetFraction: Float
        ): Float {
            val base = when (anchor) {
                ScreenAnchor.START -> start + margin + diameter / 2f
                ScreenAnchor.CENTER -> start + extent / 2f
                ScreenAnchor.END -> start + extent - margin - diameter / 2f
            }
            return base + offsetFraction * extent
        }

        val rawCenterX = anchorCenter(
            request.horizontalAnchor, usableLeft, usableWidth, request.offsetFractionX
        )
        val rawCenterY = anchorCenter(
            request.verticalAnchor, usableTop, usableHeight, request.offsetFractionY
        )
        val minCenterX = usableLeft + margin + diameter / 2f
        val maxCenterX = usableLeft + usableWidth - margin - diameter / 2f
        val minCenterY = usableTop + margin + diameter / 2f
        val maxCenterY = usableTop + usableHeight - margin - diameter / 2f
        val centerX = rawCenterX.coerceIn(minCenterX, maxCenterX)
        val centerY = rawCenterY.coerceIn(minCenterY, maxCenterY)

        return ViewportRect(
            leftPx = centerX - diameter / 2f,
            topPx = centerY - diameter / 2f,
            widthPx = diameter,
            heightPx = diameter
        )
    }
}
