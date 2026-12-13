package com.bratai.assistant.graphics.matter

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/** Timings for the most recently completed solver step; all values are wall-clock nanoseconds. */
data class MatterSolverPerformanceSnapshot(
    val substepCount: Int = 0,
    val edgesNanos: Long = 0L,
    val shapeMemoryNanos: Long = 0L,
    val volumeMeasureNanos: Long = 0L,
    val volumeGradientNanos: Long = 0L,
    val contactsNanos: Long = 0L,
    val integrationNanos: Long = 0L,
    val totalNanos: Long = 0L
)

/**
 * Coupled surface-field matter solver. Contact applies inward pressure; edge coupling,
 * shape memory and closed-surface volume feedback distribute the response.
 *
 * This is the first integrated mobile surface model, not a claim of full continuum FEM.
 */
class SurfaceFieldMatterSolver(
    private val material: MatterMaterial = MatterMaterial()
) {
    @Volatile
    var lastPerformanceSnapshot: MatterSolverPerformanceSnapshot = MatterSolverPerformanceSnapshot()
        private set

    private data class PreparedContact(
        val vertexIndices: IntArray,
        val gaussianWeights: FloatArray,
        val pressure: Float
    )

    private class TimingAccumulator {
        var substepCount = 0
        var edgesNanos = 0L
        var shapeMemoryNanos = 0L
        var volumeMeasureNanos = 0L
        var volumeGradientNanos = 0L
        var contactsNanos = 0L
        var integrationNanos = 0L
    }

    fun step(
        rest: MatterRestSurface,
        state: MatterState,
        contacts: List<MatterContact>,
        deltaSeconds: Float
    ): MatterState {
        require(state.positions.size == rest.positions.size)
        require(state.velocities.size == rest.positions.size)
        require(deltaSeconds.isFinite() && deltaSeconds >= 0f)
        if (deltaSeconds == 0f) {
            lastPerformanceSnapshot = MatterSolverPerformanceSnapshot()
            return state
        }

        val totalStart = System.nanoTime()
        // Keep the entire supplied frame interval; substep size remains bounded.
        val totalTime = min(
            deltaSeconds,
            material.maximumSubstepSeconds * material.maximumSubsteps
        )
        val substeps = max(
            1,
            ceil(totalTime / material.maximumSubstepSeconds).toInt()
        ).coerceAtMost(material.maximumSubsteps)
        val h = totalTime / substeps
        val timing = TimingAccumulator()
        // Contact influence depends only on the rest surface and this frame's contact
        // samples. Prepare it once, rather than repeating distance and exp() work
        // inside every physics substep.
        val contactPreparationStart = System.nanoTime()
        val preparedContacts = prepareContacts(rest, contacts)
        timing.contactsNanos += System.nanoTime() - contactPreparationStart

        var current = state
        repeat(substeps) {
            current = stepOnce(rest, current, preparedContacts, h, timing)
            timing.substepCount++
        }
        lastPerformanceSnapshot = MatterSolverPerformanceSnapshot(
            substepCount = timing.substepCount,
            edgesNanos = timing.edgesNanos,
            shapeMemoryNanos = timing.shapeMemoryNanos,
            volumeMeasureNanos = timing.volumeMeasureNanos,
            volumeGradientNanos = timing.volumeGradientNanos,
            contactsNanos = timing.contactsNanos,
            integrationNanos = timing.integrationNanos,
            totalNanos = System.nanoTime() - totalStart
        )
        return current
    }

    private fun stepOnce(
        rest: MatterRestSurface,
        state: MatterState,
        contacts: List<PreparedContact>,
        dt: Float,
        timing: TimingAccumulator
    ): MatterState {
        val count = rest.positions.size
        val forces = MutableList(count) { MatterVector3.ZERO }
        val displacement = List(count) { state.positions[it] - rest.positions[it] }

        // Equal-and-opposite coupling keeps the internal force sum balanced.
        var phaseStart = System.nanoTime()
        for (edgeIndex in rest.topology.edges.indices) {
            val (a, b) = rest.topology.edges[edgeIndex]
            val displacementDifference = displacement[b] - displacement[a]
            val velocityDifference = state.velocities[b] - state.velocities[a]
            val weight = rest.edgeWeights[edgeIndex]
            val edgeForce = (
                displacementDifference * material.cohesion +
                    velocityDifference * (material.viscosity * 0.15f)
                ) * weight
            forces[a] = forces[a] + edgeForce
            forces[b] = forces[b] - edgeForce
        }
        timing.edgesNanos += System.nanoTime() - phaseStart

        phaseStart = System.nanoTime()
        for (i in 0 until count) {
            forces[i] = forces[i] - displacement[i] * material.shapeMemory
        }
        timing.shapeMemoryNanos += System.nanoTime() - phaseStart

        // Closed-surface volume feedback is disabled safely for open/near-zero-volume meshes.
        if (abs(rest.signedRestVolume) > 1e-7f && material.volumeStiffness > 0f) {
            phaseStart = System.nanoTime()
            val currentVolume = signedVolume(state.positions, rest.topology.triangles)
            val relativeError = (currentVolume - rest.signedRestVolume) /
                abs(rest.signedRestVolume)
            val pressureScale = -material.volumeStiffness * relativeError
            timing.volumeMeasureNanos += System.nanoTime() - phaseStart

            phaseStart = System.nanoTime()
            val gradients = volumeGradients(state.positions, rest.topology.triangles)
            for (i in 0 until count) {
                forces[i] = forces[i] + gradients[i] * pressureScale
            }
            timing.volumeGradientNanos += System.nanoTime() - phaseStart
        }

        // Apply the unchanged Gaussian pressure footprint using the precomputed
        // sparse influence lists. No contact shape, pressure or substep is discarded.
        phaseStart = System.nanoTime()
        for (contact in contacts) {
            val indices = contact.vertexIndices
            val weights = contact.gaussianWeights
            for (entry in indices.indices) {
                val i = indices[entry]
                forces[i] = forces[i] +
                    rest.normals[i] * (-contact.pressure * weights[entry])
            }
        }
        timing.contactsNanos += System.nanoTime() - phaseStart

        phaseStart = System.nanoTime()
        val nextPositions = ArrayList<MatterVector3>(count)
        val nextVelocities = ArrayList<MatterVector3>(count)
        val damping = 1f / (1f + material.viscosity * dt)
        for (i in 0 until count) {
            val acceleration = forces[i] / rest.masses[i]
            val velocity = (state.velocities[i] + acceleration * dt) * damping
            val rawOffset = displacement[i] + velocity * dt
            val offsetLength = rawOffset.length()
            val offset = rawOffset.clampedLength(material.maximumDisplacement)
            // Prevent outward momentum from accumulating while a node is clamped.
            val boundedVelocity = if (offsetLength > material.maximumDisplacement) {
                val direction = rawOffset.normalized()
                velocity - direction * velocity.dot(direction).coerceAtLeast(0f)
            } else {
                velocity
            }
            nextPositions += rest.positions[i] + offset
            nextVelocities += boundedVelocity
        }
        timing.integrationNanos += System.nanoTime() - phaseStart
        return MatterState(nextPositions, nextVelocities)
    }

    private fun prepareContacts(
        rest: MatterRestSurface,
        contacts: List<MatterContact>
    ): List<PreparedContact> {
        if (contacts.isEmpty()) return emptyList()
        val prepared = ArrayList<PreparedContact>(contacts.size)
        for (contact in contacts) {
            val radiusSquared = contact.radius * contact.radius
            val cutoffSquared = radiusSquared * 9f
            // Count first so sparse contact footprints allocate only their actual
            // affected vertices instead of two full-surface arrays per contact.
            var affectedCount = 0
            for (i in rest.positions.indices) {
                val distanceSquared =
                    (rest.positions[i] - contact.position).lengthSquared()
                if (distanceSquared <= cutoffSquared) affectedCount++
            }
            val indices = IntArray(affectedCount)
            val weights = FloatArray(affectedCount)
            var cursor = 0
            for (i in rest.positions.indices) {
                val distanceSquared =
                    (rest.positions[i] - contact.position).lengthSquared()
                if (distanceSquared > cutoffSquared) continue
                indices[cursor] = i
                weights[cursor] = exp(
                    (-0.5f * distanceSquared / radiusSquared).toDouble()
                ).toFloat()
                cursor++
            }
            prepared += PreparedContact(
                vertexIndices = indices,
                gaussianWeights = weights,
                pressure = contact.pressure
            )
        }
        return prepared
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
