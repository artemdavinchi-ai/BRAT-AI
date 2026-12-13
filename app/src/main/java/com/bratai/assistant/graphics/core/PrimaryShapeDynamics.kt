package com.bratai.assistant.graphics.core

import kotlin.math.exp
import kotlin.math.min

/** A sampled contact along a pointer path, retained until the next geometry tick. */
internal data class ContactTrailSample(
    val input: UserDeformationInput,
    val deltaSeconds: Float
) {
    init {
        require(deltaSeconds.isFinite() && deltaSeconds in 0f..0.25f)
    }
}

/**
 * Stateful primary body-response mechanism.
 *
 * The user layer supplies the current target field; this mechanism owns displacement,
 * velocity, a bounded residual contact trail and recovery. The trail is a
 * short-lived memory of where the surface was pressed, not a second render mesh or
 * a volumetric matter solver.
 */
class PrimaryShapeDynamics(
    private val stiffness: Float = 22f,
    private val damping: Float = 8.5f,
    private val maximumSubstepSeconds: Float = 1f / 120f,
    private val maximumDisplacement: Float = 0.18f,
    private val trailDepositRate: Float = 2.4f,
    private val trailDecaySeconds: Float = 1.25f,
    private val maximumTrailDisplacement: Float = 0.075f
) {
    private var topologyRevision: Long = Long.MIN_VALUE
    private var displacement = FloatArray(0)
    private var velocity = FloatArray(0)
    private var residualTrail = FloatArray(0)

    init {
        require(stiffness.isFinite() && stiffness > 0f)
        require(damping.isFinite() && damping > 0f)
        require(maximumSubstepSeconds.isFinite() && maximumSubstepSeconds in 0.001f..0.05f)
        require(maximumDisplacement.isFinite() && maximumDisplacement in 0.01f..0.5f)
        require(trailDepositRate.isFinite() && trailDepositRate in 0f..20f)
        require(trailDecaySeconds.isFinite() && trailDecaySeconds in 0.1f..10f)
        require(maximumTrailDisplacement.isFinite() &&
            maximumTrailDisplacement in 0f..maximumDisplacement)
    }

    /**
     * Advances persistent body state and returns a deformed copy of restMesh.
     *
     * A null userInput means no current pressure: velocity and residual trail continue
     * to evolve and recover. [trailSamples] preserves intermediate pointer samples when
     * geometry work is slower than input sampling.
     */
    @Synchronized
    fun advance(
        restMesh: IndexedOrbMesh,
        userInput: UserDeformationInput?,
        deltaSeconds: Float
    ): IndexedOrbMesh = advanceWithTrailSamples(
        restMesh, userInput, deltaSeconds, emptyList()
    )

    /** Internal entry point for the geometry runtime's buffered pointer path. */
    @Synchronized
    internal fun advanceWithTrailSamples(
        restMesh: IndexedOrbMesh,
        userInput: UserDeformationInput?,
        deltaSeconds: Float,
        trailSamples: List<ContactTrailSample>
    ): IndexedOrbMesh {
        require(deltaSeconds.isFinite() && deltaSeconds >= 0f)
        require(deltaSeconds <= 0.25f) {
            "Simulation delta must be bounded; pause/resume should reset the clock"
        }
        ensureTopology(restMesh)

        val field = UserDeformationEvaluator.evaluate(restMesh, userInput)
        check(field.topologyRevision == topologyRevision)

        val samples = if (trailSamples.isEmpty() && userInput != null) {
            listOf(ContactTrailSample(userInput, deltaSeconds))
        } else {
            trailSamples
        }
        depositResidualTrail(restMesh, samples)
        decayResidualTrail(deltaSeconds)

        val combinedTarget = FloatArray(restMesh.vertexCount) { index ->
            (field.targetNormalDisplacement[index] + residualTrail[index])
                .coerceIn(-maximumDisplacement, maximumDisplacement)
        }

        var remaining = deltaSeconds
        while (remaining > 0f) {
            val dt = min(remaining, maximumSubstepSeconds)
            integrate(combinedTarget, dt)
            remaining -= dt
        }
        return applyState(restMesh)
    }
    /** Clears momentum and deformation when the owning orb/runtime is destroyed. */
    @Synchronized
    fun reset() {
        topologyRevision = Long.MIN_VALUE
        displacement = FloatArray(0)
        velocity = FloatArray(0)
        residualTrail = FloatArray(0)
    }

    @Synchronized
    fun displacementAt(vertexIndex: Int): Float {
        require(vertexIndex in displacement.indices)
        return displacement[vertexIndex]
    }

    @Synchronized
    fun velocityAt(vertexIndex: Int): Float {
        require(vertexIndex in velocity.indices)
        return velocity[vertexIndex]
    }

    /** Current bounded residual indentation, exposed for deterministic core tests. */
    @Synchronized
    internal fun trailDisplacementAt(vertexIndex: Int): Float {
        require(vertexIndex in residualTrail.indices)
        return residualTrail[vertexIndex]
    }

    private fun ensureTopology(mesh: IndexedOrbMesh) {
        if (topologyRevision == mesh.topology.topologyRevision &&
            displacement.size == mesh.vertexCount
        ) return
        topologyRevision = mesh.topology.topologyRevision
        displacement = FloatArray(mesh.vertexCount)
        velocity = FloatArray(mesh.vertexCount)
        residualTrail = FloatArray(mesh.vertexCount)
    }

    private fun depositResidualTrail(
        mesh: IndexedOrbMesh,
        samples: List<ContactTrailSample>
    ) {
        if (trailDepositRate <= 0f || maximumTrailDisplacement <= 0f) return
        samples.forEach { sample ->
            if (sample.deltaSeconds <= 0f) return@forEach
            val field = UserDeformationEvaluator.evaluate(mesh, sample.input)
            for (i in residualTrail.indices) {
                // Preserve only the compressed core. The raised contact shoulder is
                // an instantaneous response and must not be stamped along the trail.
                val inward = min(field.targetNormalDisplacement[i], 0f)
                if (inward == 0f) continue
                residualTrail[i] = (residualTrail[i] +
                    inward * trailDepositRate * sample.deltaSeconds)
                    .coerceIn(-maximumTrailDisplacement, 0f)
            }
        }
    }

    private fun decayResidualTrail(deltaSeconds: Float) {
        if (deltaSeconds <= 0f || trailDecaySeconds <= 0f) return
        val retention = exp(-deltaSeconds.toDouble() / trailDecaySeconds.toDouble()).toFloat()
        for (i in residualTrail.indices) {
            residualTrail[i] *= retention
            if (kotlin.math.abs(residualTrail[i]) < 1e-6f) residualTrail[i] = 0f
        }
    }

    private fun integrate(target: FloatArray, dt: Float) {
        for (i in displacement.indices) {
            // Semi-implicit Euler: stable at the bounded 120 Hz integration step.
            val acceleration = stiffness * (target[i] - displacement[i]) - damping * velocity[i]
            velocity[i] += acceleration * dt
            displacement[i] = (displacement[i] + velocity[i] * dt)
                .coerceIn(-maximumDisplacement, maximumDisplacement)
        }
    }

    private fun applyState(restMesh: IndexedOrbMesh): IndexedOrbMesh {
        val data = restMesh.copyVertexData()
        for (i in 0 until restMesh.vertexCount) {
            val amount = displacement[i]
            if (kotlin.math.abs(amount) <= 1e-8f) continue
            val p = restMesh.positionAt(i)
            val n = restMesh.normalAt(i)
            val offset = i * IndexedOrbMesh.FLOATS_PER_VERTEX + IndexedOrbMesh.POSITION_OFFSET
            data[offset] = p.x + n.x * amount
            data[offset + 1] = p.y + n.y * amount
            data[offset + 2] = p.z + n.z * amount
        }
        return IndexedOrbMesh.create(
            vertexData = data,
            indexData = restMesh.copyIndices(),
            latitudeSegments = restMesh.latitudeSegments,
            longitudeSegments = restMesh.longitudeSegments,
            topology = restMesh.topology
        )
    }
}
