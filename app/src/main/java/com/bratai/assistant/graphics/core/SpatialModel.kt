package com.bratai.assistant.graphics.core

/**
 * Backend-neutral spatial primitives. These contracts describe intent only;
 * matrix evaluation and GPU upload belong to renderer adapters.
 */
data class Vector3(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f
) {
    init {
        require(x.isFinite() && y.isFinite() && z.isFinite())
    }

    companion object {
        val ZERO = Vector3()
        val ONE = Vector3(1f, 1f, 1f)
    }
}

/** Quaternion components are stored as x/y/z/w and normalized by consumers. */
data class Quaternion(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
    val w: Float = 1f
) {
    init {
        require(x.isFinite() && y.isFinite() && z.isFinite() && w.isFinite())
        require(x * x + y * y + z * z + w * w > 1e-12f) {
            "Rotation quaternion must not be zero"
        }
    }

    companion object {
        val IDENTITY = Quaternion()
    }
}

/** Local transform relative to parent; deformation is deliberately not part of this type. */
data class Transform3D(
    val position: Vector3 = Vector3.ZERO,
    val rotation: Quaternion = Quaternion.IDENTITY,
    val scale: Vector3 = Vector3.ONE,
    val pivot: Vector3 = Vector3.ZERO
) {
    init {
        require(scale.x > 0f && scale.y > 0f && scale.z > 0f) {
            "Transform scale components must be positive"
        }
    }

    companion object {
        val IDENTITY = Transform3D()
    }
}

enum class CoordinateSpace {
    LOCAL,
    WORLD,
    VIEW,
    CLIP,
    SCREEN
}

/** Stable logical identity; not a renderer entity or GPU handle. */
@JvmInline
value class SceneObjectId(val value: String) {
    init {
        require(value.isNotBlank())
    }
}
