package com.bratai.assistant.graphics.matter

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * First comparison candidate: a coupled surface-field solver.
 *
 * Unlike the legacy per-render-vertex target springs, contact applies a pressure
 * stimulus and neighboring nodes exchange deformation through edge coupling.
 * Closed-surface volume feedback is computed from signed mesh volume.
 *
 * This is an experimental shell approximation, not the final volumetric model.
 */
class SurfaceFieldMatterSolver(
    private val material: MatterMaterial = MatterMaterial()
) {
    fun step(
        rest: MatterRestSurface,
        state: MatterState,
        contacts: List<MatterContact>,
        deltaSeconds: Float
    ): MatterState {
        require(state.positions.size == rest.positions.size)
        require(deltaSeconds.isFinite() && deltaSeconds >= 0f)
        if (deltaSeconds == 0f) return state

        val totalTime = min(deltaSeconds, material.maximumSubstepSeconds * material.maximumSubsteps)
        val substeps = max(1, kotlin.math.ceil(totalTime / material.maximumSubstepSeconds).toInt())
            .coerceAtMost(material.maximumSubsteps)
        val h = totalTime / substeps
        var current = state
        repeat(substeps) { current = stepOnce(rest, current, contacts, h) }
        return current
    }

    private fun stepOnce(
        rest: MatterRestSurface,
        state: MatterState,
        contacts: List<MatterContact>,
        dt: Float
    ): MatterState {
        val count = rest.positions.size
        val forces = MutableList(count) { MatterVector3.ZERO }
        val displacement = List(count) { state.positions[it] - rest.positions[it] }

        // Neighbor coupling resists differences in displacement and velocity.
        // This is a connected field response, not an independent spring per vertex.
        for ((a, b) in rest.topology.edges) {
            val displacementDifference = displacement[b] - displacement[a]
            val velocityDifference = state.velocities[b] - state.velocities[a]
            val edgeForce = displacementDifference * material.cohesion +
                velocityDifference * material.viscosity
            forces[a] = forces[a] + edgeForce
            forces[b] = forces[b] - edgeForce
        }

        // Weak global shape memory prevents unbounded drift without prescribing
        // a local crater-shaped target profile.
        for (i in 0 until count) {
            forces[i] = forces[i] - displacement[i] * material.shapeMemory
        }

        // Signed-volume feedback distributes a correction over the whole boundary.
        val restVolume = signedVolume(rest.positions, rest.topology.triangles)
        if (kotlin.math.abs(restVolume) > 1e-7f && material.volumeStiffness > 0f) {
            val currentVolume = signedVolume(state.positions, rest.topology.triangles)
            val relativeError = (currentVolume - restVolume) / kotlin.math.abs(restVolume)
            val pressureScale = -material.volumeStiffness * relativeError
            val gradients = volumeGradients(state.positions, rest.topology.triangles)
            for (i in 0 until count) {
                forces[i] = forces[i] + gradients[i] * pressureScale
            }
        }

        // Contact contributes only inward pressure. No positive annular shoulder
        // is authored; any surrounding response emerges from coupled dynamics.
        for (contact in contacts) {
            val radiusSquared = contact.radius * contact.radius
            for (i in 0 until count) {
                val distanceSquared = (rest.positions[i] - contact.position).lengthSquared()
                if (distanceSquared > radiusSquared * 9f) continue
                val weight = exp((-0.5f * distanceSquared / radiusSquared).toDouble()).toFloat()
                val inward = rest.normals[i] * (-contact.pressure * weight)
                forces[i] = forces[i] + inward
            }
        }

        val nextPositions = ArrayList<MatterVector3>(count)
        val nextVelocities = ArrayList<MatterVector3>(count)
        for (i in 0 until count) {
            val acceleration = forces[i] / rest.masses[i]
            val velocity = (state.velocities[i] + acceleration * dt) *
                (1f / (1f + material.viscosity * dt))
            val offset = (displacement[i] + velocity * dt)
                .clampedLength(material.maximumDisplacement)
            nextPositions += rest.positions[i] + offset
            nextVelocities += velocity
        }
        return MatterState(nextPositions, nextVelocities)
    }

    private fun signedVolume(
        positions: List<MatterVector3>,
        triangles: IntArray
    ): Float {
        var volume = 0f
        for (i in triangles.indices step 3) {
            val a = positions[triangles[i]]
            val b = positions[triangles[i + 1]]
            val c = positions[triangles[i + 2]]
            volume += a.dot(b.cross(c)) / 6f
        }
        return volume
    }

    private fun volumeGradients(
        positions: List<MatterVector3>,
        triangles: IntArray
    ): List<MatterVector3> {
        val gradients = MutableList(positions.size) { MatterVector3.ZERO }
        for (i in triangles.indices step 3) {
            val ia = triangles[i]
            val ib = triangles[i + 1]
            val ic = triangles[i + 2]
            val a = positions[ia]
            val b = positions[ib]
            val c = positions[ic]
            gradients[ia] = gradients[ia] + b.cross(c) / 6f
            gradients[ib] = gradients[ib] + c.cross(a) / 6f
            gradients[ic] = gradients[ic] + a.cross(b) / 6f
        }
        return gradients
    }
}
