package com.bratai.assistant.graphics.core

import kotlin.math.abs
import kotlin.math.exp

/**
 * Camera-owned distance control. It changes only the camera position relative to
 * the scene target; it never scales scene objects or modifies projection parameters.
 *
 * Call zoomBy() from pinch input and update() once per rendered frame to apply
 * a frame-rate-independent smooth transition.
 */
class CameraDistanceController(
    initialDistance: Float = 4.2f,
    val minimumDistance: Float = 1.65f,
    val maximumDistance: Float = 9.0f,
    private val smoothingRate: Float = 14f
) {
    var currentDistance: Float = initialDistance
        private set

    var targetDistance: Float = initialDistance
        private set

    init {
        require(minimumDistance.isFinite() && minimumDistance > 0f)
        require(maximumDistance.isFinite() && maximumDistance > minimumDistance)
        require(initialDistance.isFinite() && initialDistance in minimumDistance..maximumDistance)
        require(smoothingRate.isFinite() && smoothingRate > 0f)
    }

    /** scaleFactor > 1 means fingers spread and the camera moves closer. */
    fun zoomBy(scaleFactor: Float) {
        require(scaleFactor.isFinite() && scaleFactor > 0f)
        targetDistance = (targetDistance / scaleFactor).coerceIn(minimumDistance, maximumDistance)
    }

    /** Returns the smoothed camera distance after applying this frame's delta. */
    fun update(deltaSeconds: Double): Float {
        require(deltaSeconds.isFinite() && deltaSeconds >= 0.0)
        if (deltaSeconds == 0.0 || currentDistance == targetDistance) return currentDistance

        val alpha = (1.0 - exp(-smoothingRate * deltaSeconds)).toFloat().coerceIn(0f, 1f)
        currentDistance += (targetDistance - currentDistance) * alpha
        if (abs(targetDistance - currentDistance) < 0.0005f) {
            currentDistance = targetDistance
        }
        return currentDistance
    }
}
