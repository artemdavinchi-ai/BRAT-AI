package com.bratai.assistant.graphics.core

import kotlin.math.tan

/**
 * Backend-neutral camera basis and matrices.
 *
 * BRAT uses a right-handed world: camera-local forward is -Z and up is +Y.
 * Projection maps depth to the OpenGL-style normalized range [-1, 1].
 */
data class CameraSpatialState(
    val forward: Vector3,
    val up: Vector3,
    val view: Matrix4x4,
    val projection: Matrix4x4,
    val viewProjection: Matrix4x4
)

object CameraSpatialResolver {
    private val LOCAL_FORWARD = Vector3(0f, 0f, -1f)
    private val LOCAL_UP = Vector3(0f, 1f, 0f)

    fun resolve(camera: CameraModel, viewport: ViewportSize): CameraSpatialState {
        val forward = rotate(camera.orientation, LOCAL_FORWARD).normalized()
        val rawUp = rotate(camera.orientation, LOCAL_UP).normalized()
        val right = cross(forward, rawUp).normalized()
        val up = cross(right, forward).normalized()

        val position = camera.position
        val view = Matrix4x4.fromColumnMajor(
            floatArrayOf(
                right.x, up.x, -forward.x, 0f,
                right.y, up.y, -forward.y, 0f,
                right.z, up.z, -forward.z, 0f,
                -dot(right, position), -dot(up, position), dot(forward, position), 1f
            )
        )
        val f = 1f / tan(Math.toRadians(camera.verticalFovDegrees.toDouble() / 2.0)).toFloat()
        val aspect = viewport.aspectRatio
        val near = camera.nearPlane
        val far = camera.farPlane
        val projection = Matrix4x4.fromColumnMajor(
            floatArrayOf(
                f / aspect, 0f, 0f, 0f,
                0f, f, 0f, 0f,
                0f, 0f, (far + near) / (near - far), -1f,
                0f, 0f, (2f * far * near) / (near - far), 0f
            )
        )
        return CameraSpatialState(forward, up, view, projection, projection * view)
    }

    private fun rotate(q: Quaternion, v: Vector3): Vector3 {
        val length = kotlin.math.sqrt(q.x*q.x + q.y*q.y + q.z*q.z + q.w*q.w)
        val x = q.x / length
        val y = q.y / length
        val z = q.z / length
        val w = q.w / length
        val tx = 2f * (y * v.z - z * v.y)
        val ty = 2f * (z * v.x - x * v.z)
        val tz = 2f * (x * v.y - y * v.x)
        return Vector3(
            v.x + w * tx + (y * tz - z * ty),
            v.y + w * ty + (z * tx - x * tz),
            v.z + w * tz + (x * ty - y * tx)
        )
    }

    private fun dot(a: Vector3, b: Vector3) = a.x*b.x + a.y*b.y + a.z*b.z
    private fun cross(a: Vector3, b: Vector3) = Vector3(
        a.y*b.z - a.z*b.y,
        a.z*b.x - a.x*b.z,
        a.x*b.y - a.y*b.x
    )
    private fun Vector3.normalized(): Vector3 {
        val length = kotlin.math.sqrt(x*x + y*y + z*z)
        require(length.isFinite() && length > 1e-6f) { "Camera basis is degenerate" }
        return Vector3(x/length, y/length, z/length)
    }
}
