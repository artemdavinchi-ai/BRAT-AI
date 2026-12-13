package com.bratai.assistant.graphics.core

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Backend-neutral ray casting against the exact sampled triangle surface.
 *
 * The snapshot is published from the same immutable mesh revision that was uploaded
 * to the renderer. Bounds are used as broad phase; triangle intersection is narrow phase.
 */
object OrbHitTester {
    fun intersectSurface(
        screenX: Float,
        screenY: Float,
        viewport: ViewportSize,
        camera: CameraModel,
        worldTransform: Matrix4x4,
        surface: SurfaceGeometrySnapshot
    ): SurfaceRayHit? {
        require(screenX.isFinite() && screenY.isFinite())
        if (screenX !in 0f..viewport.widthPx.toFloat() ||
            screenY !in 0f..viewport.heightPx.toFloat()
        ) return null

        val cameraState = CameraSpatialResolver.resolve(camera, viewport)
        val forward = cameraState.forward
        val up = cameraState.up
        val right = cross(forward, up).normalized()
        val ndcX = (2f * screenX / viewport.widthPx) - 1f
        val ndcY = 1f - (2f * screenY / viewport.heightPx)
        val tanHalfFov = tan(Math.toRadians(camera.verticalFovDegrees.toDouble() / 2.0)).toFloat()
        val worldDirection = add(
            forward,
            add(
                multiply(right, ndcX * tanHalfFov * viewport.aspectRatio),
                multiply(up, ndcY * tanHalfFov)
            )
        ).normalized()

        val inverse = invert(worldTransform) ?: return null
        val localOrigin = inverse.transformPoint(camera.position)
        val worldRayPoint = add(camera.position, worldDirection)
        val localRayPoint = inverse.transformPoint(worldRayPoint)
        val localDirection = subtract(localRayPoint, localOrigin).normalized()

        if (!intersectsBounds(localOrigin, localDirection, surface.bounds)) return null

        val indices = surface.triangleIndices()
        var closest: SurfaceRayHit? = null
        for (triangle in indices.indices step 3) {
            val a = surface.positionAt(indices[triangle])
            val b = surface.positionAt(indices[triangle + 1])
            val c = surface.positionAt(indices[triangle + 2])
            val intersection = intersectTriangle(localOrigin, localDirection, a, b, c) ?: continue
            if (closest == null || intersection.distance < closest.distanceLocal) {
                val localPosition = add(localOrigin, multiply(localDirection, intersection.distance))
                var localNormal = cross(subtract(b, a), subtract(c, a)).normalized()
                if (dot(localNormal, localPosition) < 0f) localNormal = multiply(localNormal, -1f)
                closest = SurfaceRayHit(
                    localPosition = localPosition,
                    localNormal = localNormal,
                    triangleIndex = triangle / 3,
                    distanceLocal = intersection.distance,
                    barycentricA = 1f - intersection.u - intersection.v,
                    barycentricB = intersection.u,
                    barycentricC = intersection.v
                )
            }
        }
        return closest
    }

    fun hitsSurface(
        screenX: Float,
        screenY: Float,
        viewport: ViewportSize,
        camera: CameraModel,
        worldTransform: Matrix4x4,
        surface: SurfaceGeometrySnapshot
    ): Boolean = intersectSurface(
        screenX, screenY, viewport, camera, worldTransform, surface
    ) != null

    private fun intersectsBounds(origin: Vector3, direction: Vector3, bounds: SurfaceBounds): Boolean {
        var near = 0f
        var far = Float.POSITIVE_INFINITY
        val origins = floatArrayOf(origin.x, origin.y, origin.z)
        val directions = floatArrayOf(direction.x, direction.y, direction.z)
        val minimums = floatArrayOf(bounds.minimum.x, bounds.minimum.y, bounds.minimum.z)
        val maximums = floatArrayOf(bounds.maximum.x, bounds.maximum.y, bounds.maximum.z)
        for (axis in 0..2) {
            if (abs(directions[axis]) < 1e-8f) {
                if (origins[axis] < minimums[axis] || origins[axis] > maximums[axis]) return false
            } else {
                var t1 = (minimums[axis] - origins[axis]) / directions[axis]
                var t2 = (maximums[axis] - origins[axis]) / directions[axis]
                if (t1 > t2) { val swap = t1; t1 = t2; t2 = swap }
                near = maxOf(near, t1)
                far = minOf(far, t2)
                if (near > far) return false
            }
        }
        return far >= 0f
    }

    private data class TriangleIntersection(val distance: Float, val u: Float, val v: Float)

    private fun intersectTriangle(
        origin: Vector3,
        direction: Vector3,
        a: Vector3,
        b: Vector3,
        c: Vector3
    ): TriangleIntersection? {
        val edge1 = subtract(b, a)
        val edge2 = subtract(c, a)
        val p = cross(direction, edge2)
        val determinant = dot(edge1, p)
        if (abs(determinant) < 1e-8f) return null
        val inverseDeterminant = 1f / determinant
        val fromA = subtract(origin, a)
        val u = dot(fromA, p) * inverseDeterminant
        if (u < 0f || u > 1f) return null
        val q = cross(fromA, edge1)
        val v = dot(direction, q) * inverseDeterminant
        if (v < 0f || u + v > 1f) return null
        val distance = dot(edge2, q) * inverseDeterminant
        return if (distance >= 0f && distance.isFinite()) {
            TriangleIntersection(distance, u, v)
        } else null
    }

    /** Gauss-Jordan inverse; singular transforms are rejected as non-interactable. */
    private fun invert(matrix: Matrix4x4): Matrix4x4? {
        val rows = Array(4) { row ->
            FloatArray(8) { column ->
                when {
                    column < 4 -> matrix[row, column]
                    column - 4 == row -> 1f
                    else -> 0f
                }
            }
        }
        for (pivot in 0..3) {
            var best = pivot
            for (row in pivot + 1..3) {
                if (abs(rows[row][pivot]) > abs(rows[best][pivot])) best = row
            }
            if (abs(rows[best][pivot]) < 1e-9f) return null
            val swap = rows[pivot]
            rows[pivot] = rows[best]
            rows[best] = swap
            val divisor = rows[pivot][pivot]
            for (column in 0..7) rows[pivot][column] /= divisor
            for (row in 0..3) {
                if (row == pivot) continue
                val factor = rows[row][pivot]
                for (column in 0..7) rows[row][column] -= factor * rows[pivot][column]
            }
        }
        val values = FloatArray(16)
        for (row in 0..3) for (column in 0..3) {
            values[column * 4 + row] = rows[row][column + 4]
        }
        return Matrix4x4.fromColumnMajor(values)
    }

    private fun add(a: Vector3, b: Vector3) = Vector3(a.x + b.x, a.y + b.y, a.z + b.z)
    private fun subtract(a: Vector3, b: Vector3) = Vector3(a.x - b.x, a.y - b.y, a.z - b.z)
    private fun multiply(value: Vector3, scalar: Float) =
        Vector3(value.x * scalar, value.y * scalar, value.z * scalar)
    private fun dot(a: Vector3, b: Vector3) = a.x * b.x + a.y * b.y + a.z * b.z
    private fun cross(a: Vector3, b: Vector3) = Vector3(
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x
    )
    private fun Vector3.normalized(): Vector3 {
        val length = sqrt(dot(this, this))
        if (!length.isFinite() || length <= 1e-8f) return Vector3.ZERO
        return multiply(this, 1f / length)
    }
}
