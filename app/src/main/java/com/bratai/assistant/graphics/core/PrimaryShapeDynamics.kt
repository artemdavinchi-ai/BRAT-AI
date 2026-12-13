package com.bratai.assistant.graphics.core

import kotlin.math.max
import kotlin.math.min

/**
 * Stateful primary body-response mechanism.
 *
 * The user layer supplies a target field; this mechanism owns displacement,
 * velocity, inertia and recovery. It is independent of Android and Filament.
 * The current implementation is a damped viscoelastic surface approximation,
 * not a volumetric FEM solver.
 */
class PrimaryShapeDynamics(
    private val stiffness: Float = 22f,
    private val damping: Float = 8.5f,
    private val maximumSubstepSeconds: Float = 1f / 120f,
    private val maximumDisplacement: Float = 0.18f
) {
    private var topologyRevision: Long = Long.MIN_VALUE
    private var displacement = FloatArray(0)
    private var velocity = FloatArray(0)

    init {
        require(stiffness.isFinite() && stiffness > 0f)
        require(damping.isFinite() && damping > 0f)
        require(maximumSubstepSeconds.isFinite() && maximumSubstepSeconds in 0.001f..0.05f)
        require(maximumDisplacement.isFinite() && maximumDisplacement in 0.01f..0.5f)
    }

    /**
     * Advances the body's persistent state and returns a deformed copy of restMesh.
     * A null userInput means no new user pressure: the body continues to settle.
     */
    @Synchronized
    fun advance(
        restMesh: IndexedOrbMesh,
        userInput: UserDeformationInput?,
        deltaSeconds: Float
    ): IndexedOrbMesh {
        require(deltaSeconds.isFinite() && deltaSeconds >= 0f)
        require(deltaSeconds <= 0.25f) { "Simulation delta must be bounded; pause/resume should reset the clock" }
        ensureTopology(restMesh)
        val field = UserDeformationEvaluator.evaluate(restMesh, userInput)
        check(field.topologyRevision == topologyRevision)

        var remaining = deltaSeconds
        while (remaining > 0f) {
            val dt = min(remaining, maximumSubstepSeconds)
            integrate(field.targetNormalDisplacement, dt)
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

    private fun ensureTopology(mesh: IndexedOrbMesh) {
        if (topologyRevision == mesh.topology.topologyRevision &&
            displacement.size == mesh.vertexCount
        ) return
        topologyRevision = mesh.topology.topologyRevision
        displacement = FloatArray(mesh.vertexCount)
        velocity = FloatArray(mesh.vertexCount)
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
