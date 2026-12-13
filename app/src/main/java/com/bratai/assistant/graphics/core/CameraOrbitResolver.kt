package com.bratai.assistant.graphics.core

import kotlin.math.cos
import kotlin.math.sin

/**
 * Resolves an orbit-camera pose relative to an arbitrary world-space target.
 * Yaw rotates around world +Y; pitch raises the camera above the XZ plane.
 * Distance is the orbit radius, not an absolute world-axis translation.
 */
object CameraOrbitResolver {
    fun resolve(yawRadians: Double, pitchRadians: Double, distance: Float,
        targetPosition: Vector3 = Vector3.ZERO): CameraModel {
        require(yawRadians.isFinite() && pitchRadians.isFinite())
        require(distance.isFinite() && distance > 0f)

        val halfYaw = yawRadians * 0.5
        val halfPitch = pitchRadians * 0.5
        val cy = cos(halfYaw).toFloat()
        val sy = sin(halfYaw).toFloat()
        val cp = cos(halfPitch).toFloat()
        val sp = sin(halfPitch).toFloat()

        // q = rotationY(yaw) * rotationX(-pitch).
        // At zero angles this is identity, matching a camera on target-relative +Z
        // looking down local -Z toward the target.
        val orientation = Quaternion(
            x = -cy * sp,
            y = sy * cp,
            z = sy * sp,
            w = cy * cp
        )
        val cosPitch = cos(pitchRadians)
        val relativePosition = Vector3(
            (sin(yawRadians) * cosPitch * distance).toFloat(),
            (sin(pitchRadians) * distance).toFloat(),
            (cos(yawRadians) * cosPitch * distance).toFloat()
        )
        val position = Vector3(
            targetPosition.x + relativePosition.x,
            targetPosition.y + relativePosition.y,
            targetPosition.z + relativePosition.z
        )
        return CameraModel(position = position, orientation = orientation)
    }
}
