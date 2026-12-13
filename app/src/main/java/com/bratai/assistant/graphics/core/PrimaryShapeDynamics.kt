package com.bratai.assistant.graphics.core

import com.bratai.assistant.graphics.matter.MatterContact
import com.bratai.assistant.graphics.matter.MatterMaterial
import com.bratai.assistant.graphics.matter.MatterRestSurface
import com.bratai.assistant.graphics.matter.MatterState
import com.bratai.assistant.graphics.matter.MatterSolverPerformanceSnapshot
import com.bratai.assistant.graphics.matter.MatterSurfaceTopology
import com.bratai.assistant.graphics.matter.MatterVector3
import com.bratai.assistant.graphics.matter.SurfaceFieldMatterSolver
import kotlin.math.abs
import kotlin.math.ceil

/** Timings for the adapter work surrounding the physical solver. */
data class MatterPipelinePerformanceSnapshot(
    val topologyBuildNanos: Long = 0L,
    val restConversionNanos: Long = 0L,
    val restSurfaceBuildNanos: Long = 0L,
    val stateRebaseNanos: Long = 0L,
    val contactBuildNanos: Long = 0L,
    val solverNanos: Long = 0L,
    val stateApplyNanos: Long = 0L,
    val normalRebuildNanos: Long = 0L,
    val solver: MatterSolverPerformanceSnapshot = MatterSolverPerformanceSnapshot()
)

/** A sampled contact along a pointer path, retained until the next matter tick. */
internal data class ContactTrailSample(
    val input: UserDeformationInput,
    val deltaSeconds: Float
) {
    init {
        require(deltaSeconds.isFinite() && deltaSeconds in 0f..0.25f)
    }
}

/**
 * Adapter between accepted Graphics Foundation surface/contact contracts and the
 * renderer-independent BRAT surface-matter solver. It preserves state in offsets from
 * the current rest surface, so autonomous rest-geometry motion does not reset momentum.
 */
class PrimaryShapeDynamics(
    private val solver: SurfaceFieldMatterSolver = SurfaceFieldMatterSolver(
        MatterMaterial(
            cohesion = 10f,
            viscosity = 2.2f,
            shapeMemory = 1.8f,
            volumeStiffness = 18f,
            maximumDisplacement = 0.28f,
            maximumSubstepSeconds = 1f / 120f,
            maximumSubsteps = 12
        )
    )
) {
    @Volatile
    var lastPerformanceSnapshot: MatterPipelinePerformanceSnapshot = MatterPipelinePerformanceSnapshot()
        private set

    private var topologyRevision: Long = Long.MIN_VALUE
    private var topology: MatterSurfaceTopology? = null
    private var state: MatterState? = null
    private var previousRestPositions: List<MatterVector3> = emptyList()
    private var currentRestSurface: MatterRestSurface? = null

    @Synchronized
    fun advance(
        restMesh: IndexedOrbMesh,
        userInput: UserDeformationInput?,
        deltaSeconds: Float
    ): IndexedOrbMesh = advanceWithTrailSamples(
        restMesh, userInput, deltaSeconds, emptyList()
    )

    @Synchronized
    internal fun advanceWithTrailSamples(
        restMesh: IndexedOrbMesh,
        userInput: UserDeformationInput?,
        deltaSeconds: Float,
        trailSamples: List<ContactTrailSample>
    ): IndexedOrbMesh {
        require(deltaSeconds.isFinite() && deltaSeconds in 0f..0.25f)
        var topologyBuildNanos = 0L
        var phaseStart = System.nanoTime()
        ensureTopology(restMesh)
        topologyBuildNanos = System.nanoTime() - phaseStart

        phaseStart = System.nanoTime()
        val restPositions = List(restMesh.vertexCount) { index ->
            restMesh.positionAt(index).toMatter()
        }
        val restConversionNanos = System.nanoTime() - phaseStart

        phaseStart = System.nanoTime()
        val restSurface = MatterRestSurface(
            positions = restPositions,
            topology = checkNotNull(topology)
        )
        val restSurfaceBuildNanos = System.nanoTime() - phaseStart

        phaseStart = System.nanoTime()
        val previousState = state
        val rebasedState = if (previousState == null) {
            restSurface.initialState()
        } else {
            MatterState(
                positions = List(restPositions.size) { index ->
                    restPositions[index] +
                        (previousState.positions[index] - previousRestPositions[index])
                },
                velocities = previousState.velocities
            )
        }
        val stateRebaseNanos = System.nanoTime() - phaseStart

        val samples = if (trailSamples.isEmpty() && userInput != null && deltaSeconds > 0f) {
            listOf(ContactTrailSample(userInput, deltaSeconds))
        } else {
            trailSamples
        }
        phaseStart = System.nanoTime()
        val contacts = buildContacts(samples, deltaSeconds)
        val contactBuildNanos = System.nanoTime() - phaseStart

        phaseStart = System.nanoTime()
        val nextState = if (deltaSeconds > 0f) {
            solver.step(restSurface, rebasedState, contacts, deltaSeconds)
        } else {
            rebasedState
        }
        val solverNanos = System.nanoTime() - phaseStart

        state = nextState
        previousRestPositions = restPositions
        currentRestSurface = restSurface

        phaseStart = System.nanoTime()
        val meshWithPositions = applyState(restMesh, nextState)
        val stateApplyNanos = System.nanoTime() - phaseStart
        phaseStart = System.nanoTime()
        val result = meshWithPositions.withRecomputedNormals()
        val normalRebuildNanos = System.nanoTime() - phaseStart

        lastPerformanceSnapshot = MatterPipelinePerformanceSnapshot(
            topologyBuildNanos = topologyBuildNanos,
            restConversionNanos = restConversionNanos,
            restSurfaceBuildNanos = restSurfaceBuildNanos,
            stateRebaseNanos = stateRebaseNanos,
            contactBuildNanos = contactBuildNanos,
            solverNanos = solverNanos,
            stateApplyNanos = stateApplyNanos,
            normalRebuildNanos = normalRebuildNanos,
            solver = solver.lastPerformanceSnapshot
        )
        return result
    }

    @Synchronized
    fun reset() {
        topologyRevision = Long.MIN_VALUE
        topology = null
        state = null
        previousRestPositions = emptyList()
        currentRestSurface = null
    }

    @Synchronized
    fun displacementAt(vertexIndex: Int): Float {
        val current = checkNotNull(state) { "Matter state has not been initialized" }
        val rest = checkNotNull(currentRestSurface)
        require(vertexIndex in current.positions.indices)
        return (current.positions[vertexIndex] - rest.positions[vertexIndex])
            .dot(rest.normals[vertexIndex])
    }

    @Synchronized
    fun velocityAt(vertexIndex: Int): Float {
        val current = checkNotNull(state) { "Matter state has not been initialized" }
        val rest = checkNotNull(currentRestSurface)
        require(vertexIndex in current.velocities.indices)
        return current.velocities[vertexIndex].dot(rest.normals[vertexIndex])
    }

    /** Compatibility probe: current residual inward displacement at a surface node. */
    @Synchronized
    internal fun trailDisplacementAt(vertexIndex: Int): Float = displacementAt(vertexIndex)

    private fun ensureTopology(mesh: IndexedOrbMesh) {
        if (topologyRevision == mesh.topology.topologyRevision &&
            topology?.nodeCount == mesh.vertexCount
        ) return

        topologyRevision = mesh.topology.topologyRevision
        topology = MatterSurfaceTopology(
            nodeCount = mesh.vertexCount,
            triangles = mesh.topology.triangleIndices(),
            seamPairs = mesh.topology.seamPairs()
        )
        state = null
        previousRestPositions = emptyList()
        currentRestSurface = null
    }

    private fun buildContacts(
        samples: List<ContactTrailSample>,
        deltaSeconds: Float
    ): List<MatterContact> {
        if (samples.isEmpty() || deltaSeconds <= 0f) return emptyList()

        // Bound work during a delayed geometry worker while preserving both swipe endpoints.
        val selectedCount = minOf(samples.size, 12)
        val selectedIndices = (0 until selectedCount).map { slot ->
            if (selectedCount == 1) 0 else slot * (samples.size - 1) / (selectedCount - 1)
        }
        val representedDurations = selectedIndices.map { samples[it].deltaSeconds.coerceAtLeast(0f) }
        val totalRepresentedDuration = representedDurations.sum().coerceAtLeast(1e-6f)
        return buildList {
            selectedIndices.forEachIndexed { selectedIndex, sampleIndex ->
                val sample = samples[sampleIndex]
                val timeWeight = representedDurations[selectedIndex] / totalRepresentedDuration
                val pressure = sample.input.indentation * CONTACT_ACCELERATION * timeWeight
                if (pressure > 0f) {
                    add(
                        MatterContact(
                            position = sample.input.localPosition.toMatter(),
                            radius = sample.input.radius,
                            pressure = pressure
                        )
                    )
                }
            }
        }
    }

    private fun applyState(mesh: IndexedOrbMesh, matterState: MatterState): IndexedOrbMesh {
        val data = mesh.copyVertexData()
        for (i in 0 until mesh.vertexCount) {
            val p = matterState.positions[i]
            val offset = i * IndexedOrbMesh.FLOATS_PER_VERTEX + IndexedOrbMesh.POSITION_OFFSET
            data[offset] = p.x
            data[offset + 1] = p.y
            data[offset + 2] = p.z
        }
        return IndexedOrbMesh.create(
            vertexData = data,
            indexData = mesh.copyIndices(),
            latitudeSegments = mesh.latitudeSegments,
            longitudeSegments = mesh.longitudeSegments,
            topology = mesh.topology
        )
    }

    private fun Vector3.toMatter() = MatterVector3(x, y, z)

    private companion object {
        const val CONTACT_ACCELERATION = 22f
    }
}
