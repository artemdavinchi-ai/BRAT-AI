package com.bratai.assistant.graphics.core

/**
 * Immutable column-major 4x4 matrix. Values are stored in a List to prevent
 * callers from mutating a frame's resolved spatial data.
 */
class Matrix4x4 private constructor(private val elements: List<Float>) {
    init {
        require(elements.size == 16 && elements.all { it.isFinite() })
    }

    operator fun get(row: Int, column: Int): Float {
        require(row in 0..3 && column in 0..3)
        return elements[column * 4 + row]
    }

    operator fun times(other: Matrix4x4): Matrix4x4 {
        val result = MutableList(16) { 0f }
        for (column in 0..3) {
            for (row in 0..3) {
                var value = 0f
                for (k in 0..3) value += this[row, k] * other[k, column]
                result[column * 4 + row] = value
            }
        }
        return Matrix4x4(result)
    }

    /** Applies this matrix to a point, including homogeneous perspective divide. */
    fun transformPoint(point: Vector3): Vector3 {
        val x = this[0, 0] * point.x + this[0, 1] * point.y +
            this[0, 2] * point.z + this[0, 3]
        val y = this[1, 0] * point.x + this[1, 1] * point.y +
            this[1, 2] * point.z + this[1, 3]
        val z = this[2, 0] * point.x + this[2, 1] * point.y +
            this[2, 2] * point.z + this[2, 3]
        val w = this[3, 0] * point.x + this[3, 1] * point.y +
            this[3, 2] * point.z + this[3, 3]
        require(w.isFinite() && kotlin.math.abs(w) > 1e-8f) {
            "Point transformed to an invalid homogeneous coordinate"
        }
        return Vector3(x / w, y / w, z / w)
    }

    override fun equals(other: Any?): Boolean =
        other is Matrix4x4 && elements == other.elements

    override fun hashCode(): Int = elements.hashCode()

    companion object {
        /** Creates an immutable matrix from 16 column-major values. */
        fun fromColumnMajor(values: FloatArray): Matrix4x4 {
            require(values.size == 16 && values.all { it.isFinite() })
            return Matrix4x4(values.toList())
        }

        val IDENTITY = Matrix4x4(
            listOf(
                1f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f,
                0f, 0f, 1f, 0f,
                0f, 0f, 0f, 1f
            )
        )

        /**
         * Builds T(position) * T(pivot) * R * S * T(-pivot).
         * Quaternion input is normalized here, not mutated in the model.
         */
        fun fromTransform(transform: Transform3D): Matrix4x4 {
            val q = transform.rotation
            val length = kotlin.math.sqrt(
                q.x * q.x + q.y * q.y + q.z * q.z + q.w * q.w
            )
            val x = q.x / length
            val y = q.y / length
            val z = q.z / length
            val w = q.w / length

            val sx = transform.scale.x
            val sy = transform.scale.y
            val sz = transform.scale.z

            val r00 = 1f - 2f * (y * y + z * z)
            val r01 = 2f * (x * y - z * w)
            val r02 = 2f * (x * z + y * w)
            val r10 = 2f * (x * y + z * w)
            val r11 = 1f - 2f * (x * x + z * z)
            val r12 = 2f * (y * z - x * w)
            val r20 = 2f * (x * z - y * w)
            val r21 = 2f * (y * z + x * w)
            val r22 = 1f - 2f * (x * x + y * y)

            val px = transform.pivot.x
            val py = transform.pivot.y
            val pz = transform.pivot.z
            val tx = transform.position.x + px -
                (r00 * sx * px + r01 * sy * py + r02 * sz * pz)
            val ty = transform.position.y + py -
                (r10 * sx * px + r11 * sy * py + r12 * sz * pz)
            val tz = transform.position.z + pz -
                (r20 * sx * px + r21 * sy * py + r22 * sz * pz)

            return Matrix4x4(
                listOf(
                    r00 * sx, r10 * sx, r20 * sx, 0f,
                    r01 * sy, r11 * sy, r21 * sy, 0f,
                    r02 * sz, r12 * sz, r22 * sz, 0f,
                    tx, ty, tz, 1f
                )
            )
        }
    }
}
