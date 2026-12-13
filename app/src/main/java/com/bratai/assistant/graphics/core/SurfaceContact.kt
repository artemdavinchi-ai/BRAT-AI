package com.bratai.assistant.graphics.core

/**
 * Runtime contact stimulus anchored to a triangle of the sampled surface.
 *
 * Barycentric coordinates keep the contact attached to the sampled material point.
 * Radius and indentation are local-space distances/fractions, not triangle counts.
 * Release uses a smooth, deliberately slower recovery envelope tuned for a viscous body.
 */
data class SurfaceContact(
    val triangleIndex: Int,
    val barycentricA: Float,
    val barycentricB: Float,
    val barycentricC: Float,
    val localPosition: Vector3,
    val radius: Float = 0.32f,
    val maximumIndentation: Float = 0.14f,
    val shoulderExpansion: Float = 0.42f,
    val releasedAtSeconds: Double? = null,
    val releaseDurationSeconds: Double = 0.95
) {
    init {
        require(triangleIndex >= 0)
        require(barycentricA.isFinite() && barycentricB.isFinite() && barycentricC.isFinite())
        require(barycentricA >= 0f && barycentricB >= 0f && barycentricC >= 0f)
        require(kotlin.math.abs(barycentricA + barycentricB + barycentricC - 1f) <= 0.002f)
        require(radius.isFinite() && radius > 0f)
        require(maximumIndentation.isFinite() && maximumIndentation in 0f..0.25f)
        require(shoulderExpansion.isFinite() && shoulderExpansion in 0f..1f)
        require(releasedAtSeconds == null || (releasedAtSeconds.isFinite() && releasedAtSeconds >= 0.0))
        require(releaseDurationSeconds.isFinite() && releaseDurationSeconds > 0.0)
    }

    fun releaseAt(elapsedSeconds: Double): SurfaceContact {
        require(elapsedSeconds.isFinite() && elapsedSeconds >= 0.0)
        return if (releasedAtSeconds == null) copy(releasedAtSeconds = elapsedSeconds) else this
    }

    fun strengthAt(elapsedSeconds: Double): Float {
        val release = releasedAtSeconds ?: return 1f
        val progress = ((elapsedSeconds - release) / releaseDurationSeconds).toFloat().coerceIn(0f, 1f)
        val smooth = progress * progress * (3f - 2f * progress)
        return 1f - smooth
    }
}
