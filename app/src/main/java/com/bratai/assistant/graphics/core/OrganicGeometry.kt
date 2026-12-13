package com.bratai.assistant.graphics.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Backend-neutral result of evaluating one point on the orb's deformed outer surface.
 *
 * Position is expressed in the orb's local space. Normal is a unit-length local-space
 * surface normal. Displacement is a signed fraction of the undeformed base radius.
 */
data class OrbSurfaceSample(
    val position: Vector3,
    val normal: Vector3,
    override val displacement: Float,
    override val restPositionLocal: Vector3,
    override val surfaceDirectionLocal: Vector3,
    override val elapsedSeconds: Double,
    override val tangentFrameLocal: SurfaceTangentFrame? = null
) : SurfaceData {
    override val positionLocal: Vector3
        get() = position

    override val geometricNormalLocal: Vector3
        get() = normal

    override val capabilities: SurfaceDataCapabilities
        get() = if (tangentFrameLocal == null) {
            SurfaceDataCapabilities.ORGANIC_ORB_SAMPLE
        } else {
            SurfaceDataCapabilities.ORGANIC_ORB_SAMPLE_WITH_TANGENT_FRAME
        }
}

/**
 * Deterministic CPU reference implementation for the Organic Geometry mechanism.
 *
 * The evaluator uses a small set of coherent low-frequency fields rather than random
 * per-vertex noise. Renderer backends can mirror the same field equations in shaders.
 * Geometry deformation is evaluated in local space and never changes scene transforms.
 */
object OrganicGeometryEvaluator {
    private const val NORMAL_STEP = 0.0015f

    /**
     * Evaluates the surface at [direction] on a sphere with [baseRadius].
     *
     * [elapsedSeconds] must come from the shared GraphicsClock. The function is pure:
     * equal inputs always produce equal samples and it owns no clock or mutable state.
     */
    fun evaluate(
        direction: Vector3,
        elapsedSeconds: Double,
        parameters: OrbGeometryParameters = OrbGeometryParameters(),
        baseRadius: Float = 1f,
        calculateNormal: Boolean = true
    ): OrbSurfaceSample {
        require(elapsedSeconds.isFinite() && elapsedSeconds >= 0.0 &&
            elapsedSeconds <= Float.MAX_VALUE.toDouble()
        ) {
            "Elapsed time must be finite, non-negative and representable as Float"
        }
        require(baseRadius.isFinite() && baseRadius > 0f && baseRadius <= Float.MAX_VALUE / 2f) {
            "Base radius must be finite, positive and leave room for deformation"
        }

        val unitDirection = normalize(direction)
        val time = elapsedSeconds.toFloat()
        val position = surfacePosition(unitDirection, time, parameters, baseRadius)
        val restPosition = multiply(unitDirection, baseRadius)

        // The current mobile material is UNLIT and does not consume normals.
        // Skip four finite-difference surface evaluations in that path. Lit materials
        // explicitly request the full geometric normal calculation.
        val normal = if (calculateNormal &&
            (parameters.primaryDeformation > 0f || parameters.secondaryDeformation > 0f)
        ) {
            val reference = if (abs(unitDirection.y) < 0.9f) {
                Vector3(0f, 1f, 0f)
            } else {
                Vector3(1f, 0f, 0f)
            }
            val tangentU = normalize(cross(reference, unitDirection))
            val tangentV = normalize(cross(unitDirection, tangentU))
            val plusU = surfacePosition(
                normalize(add(unitDirection, multiply(tangentU, NORMAL_STEP))),
                time, parameters, baseRadius
            )
            val minusU = surfacePosition(
                normalize(add(unitDirection, multiply(tangentU, -NORMAL_STEP))),
                time, parameters, baseRadius
            )
            val plusV = surfacePosition(
                normalize(add(unitDirection, multiply(tangentV, NORMAL_STEP))),
                time, parameters, baseRadius
            )
            val minusV = surfacePosition(
                normalize(add(unitDirection, multiply(tangentV, -NORMAL_STEP))),
                time, parameters, baseRadius
            )
            var computed = normalize(cross(subtract(plusU, minusU), subtract(plusV, minusV)))
            if (dot(computed, unitDirection) < 0f) computed = multiply(computed, -1f)
            computed
        } else {
            // Placeholder for explicitly unlit consumers; not a lighting normal.
            unitDirection
        }

        val displacement = positionLength(position) / baseRadius - 1f
        return OrbSurfaceSample(
            position = position,
            normal = normal,
            displacement = displacement,
            restPositionLocal = restPosition,
            surfaceDirectionLocal = unitDirection,
            elapsedSeconds = elapsedSeconds
        )
    }

    private fun surfacePosition(
        direction: Vector3,
        time: Float,
        parameters: OrbGeometryParameters,
        baseRadius: Float
    ): Vector3 {
        val primary = sin(
            (direction.x * 1.7f + direction.y * 1.15f - direction.z * 0.85f) * 2.2f +
                time * 0.31f
        ) * cos(
            (direction.y * 1.45f + direction.z * 1.1f) * 2.0f -
                time * 0.23f
        )
        val secondary = sin(
            (direction.x * 2.4f - direction.y * 1.8f + direction.z * 2.1f) * 2.6f +
                time * 0.47f
        )

        // Stability suppresses deformation without erasing the organic character.
        val organicScale = 0.35f + 0.65f * parameters.organicity
        val stabilityScale = 1f - 0.45f * parameters.silhouetteStability
        val primaryContribution =
            primary * parameters.primaryDeformation * organicScale * stabilityScale
        val secondaryContribution =
            secondary * parameters.secondaryDeformation * organicScale * stabilityScale
        // Constrain the combined result without allocating a collection per surface sample.
        val displacement = parameters.shapeConstraints.constrainRadialDisplacement(
            primaryContribution + secondaryContribution
        )

        val radius = baseRadius * (1f + displacement)
        return multiply(direction, radius)
    }

    private fun normalize(value: Vector3): Vector3 {
        val length = sqrt(dot(value, value))
        require(length.isFinite() && length > 1e-8f) {
            "Surface direction and tangent vectors must be non-zero"
        }
        return multiply(value, 1f / length)
    }

    private fun add(a: Vector3, b: Vector3) =
        Vector3(a.x + b.x, a.y + b.y, a.z + b.z)

    private fun subtract(a: Vector3, b: Vector3) =
        Vector3(a.x - b.x, a.y - b.y, a.z - b.z)

    private fun multiply(value: Vector3, scalar: Float) =
        Vector3(value.x * scalar, value.y * scalar, value.z * scalar)

    private fun cross(a: Vector3, b: Vector3) = Vector3(
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x
    )

    private fun dot(a: Vector3, b: Vector3): Float =
        a.x * b.x + a.y * b.y + a.z * b.z

    private fun positionLength(value: Vector3): Float = sqrt(dot(value, value))
}
