package com.bratai.assistant.graphics.core

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Coarse, backend-neutral ray test against an entity's spherical interaction bound.
 *
 * This is broad-phase hit testing only. It deliberately does not pretend to identify
 * an exact triangle or deformed-surface contact point. A later SurfaceData-backed
 * narrow phase can refine the hit without changing gesture arbitration.
 */
object OrbHitTester {
    fun hitsSphere(
        screenX: Float,
        screenY: Float,
        viewport: ViewportSize,
        camera: CameraModel,
        centerWorld: Vector3,
        radius: Float
    ): Boolean {
        require(screenX.isFinite() && screenY.isFinite())
        require(radius.isFinite() && radius > 0f)
        if (screenX !in 0f..viewport.widthPx.toFloat() ||
            screenY !in 0f..viewport.heightPx.toFloat()
        ) return false

        val cameraState = CameraSpatialResolver.resolve(camera, viewport)
        val forward = cameraState.forward
        val up = cameraState.up
        val right = cross(forward, up).normalized()

        val ndcX = (2f * screenX / viewport.widthPx) - 1f
        val ndcY = 1f - (2f * screenY / viewport.heightPx)
        val tanHalfFov = tan(Math.toRadians(camera.verticalFovDegrees / 2.0)).toFloat()
        val ray = add(
            forward,
            add(
                multiply(right, ndcX * tanHalfFov * viewport.aspectRatio),
                multiply(up, ndcY * tanHalfFov)
            )
        ).normalized()

        val originToCenter = subtract(camera.position, centerWorld)
        val b = dot(originToCenter, ray)
        val c = dot(originToCenter, originToCenter) - radius * radius
        val discriminant = b * b - c
        if (discriminant < 0f) return false
        val nearDistance = -b - sqrt(discriminant)
        val farDistance = -b + sqrt(discriminant)
        return farDistance >= 0f && (nearDistance >= 0f || farDistance >= 0f)
    }

    private fun add(a: Vector3, b: Vector3) =
        Vector3(a.x + b.x, a.y + b.y, a.z + b.z)

    private fun subtract(a: Vector3, b: Vector3) =
        Vector3(a.x - b.x, a.y - b.y, a.z - b.z)

    private fun multiply(value: Vector3, scalar: Float) =
        Vector3(value.x * scalar, value.y * scalar, value.z * scalar)

    private fun dot(a: Vector3, b: Vector3) =
        a.x * b.x + a.y * b.y + a.z * b.z

    private fun cross(a: Vector3, b: Vector3) = Vector3(
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x
    )

    private fun Vector3.normalized(): Vector3 {
        val length = sqrt(dot(this, this))
        require(length.isFinite() && length > 1e-8f)
        return multiply(this, 1f / length)
    }
}
