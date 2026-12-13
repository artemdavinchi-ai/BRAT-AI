package com.bratai.assistant.graphics.matter

import android.content.Context
import kotlin.math.ceil
import kotlin.math.min

/**
 * Isolated Vulkan execution adapter for the existing surface-matter model.
 * It does not replace PrimaryShapeDynamics until the later Runtime integration cycle.
 */
object VulkanMatterCompute {
    init {
        System.loadLibrary("brat_vulkan_probe")
    }

    fun step(context: Context, frame: MatterGpuFrame): MatterState {
        if (frame.deltaSeconds == 0f) {
            return MatterState(unpack(frame.positions), unpack(frame.velocities))
        }
        val volumeShader = context.applicationContext.assets
            .open("shaders/matter_volume.comp.spv").use { it.readBytes() }
        val forceShader = context.applicationContext.assets
            .open("shaders/matter_force.comp.spv").use { it.readBytes() }
        val integrateShader = context.applicationContext.assets
            .open("shaders/matter_integrate.comp.spv").use { it.readBytes() }

        val totalTime = min(
            frame.deltaSeconds,
            frame.material[5] * frame.maximumSubsteps
        )
        val substeps = ceil(totalTime / frame.material[5]).toInt()
            .coerceAtLeast(1).coerceAtMost(frame.maximumSubsteps)
        val stepSeconds = totalTime / substeps

        val output = nativeSolve(
            volumeShader, forceShader, integrateShader,
            frame.restPositions, frame.restNormals, frame.masses,
            frame.edgeIndices, frame.edgeWeights, frame.edgeOffsets, frame.edgeReferences,
            frame.triangleIndices, frame.triangleOffsets, frame.triangleReferences,
            frame.positions, frame.velocities,
            frame.contactPositionRadius, frame.contactPressure, frame.material,
            frame.signedRestVolume, stepSeconds, substeps
        )
        check(output.size == frame.nodeCount * 6) {
            "Vulkan matter solver returned ${output.size} scalars; expected ${frame.nodeCount * 6}"
        }
        return MatterState(
            positions = unpack(output.copyOfRange(0, frame.nodeCount * 3)),
            velocities = unpack(output.copyOfRange(frame.nodeCount * 3, output.size))
        )
    }

    private fun unpack(values: FloatArray): List<MatterVector3> =
        List(values.size / 3) { index ->
            val offset = index * 3
            MatterVector3(values[offset], values[offset + 1], values[offset + 2])
        }

    private external fun nativeSolve(
        volumeShader: ByteArray,
        forceShader: ByteArray,
        integrateShader: ByteArray,
        restPositions: FloatArray,
        restNormals: FloatArray,
        masses: FloatArray,
        edgeIndices: IntArray,
        edgeWeights: FloatArray,
        edgeOffsets: IntArray,
        edgeReferences: IntArray,
        triangleIndices: IntArray,
        triangleOffsets: IntArray,
        triangleReferences: IntArray,
        positions: FloatArray,
        velocities: FloatArray,
        contacts: FloatArray,
        contactPressure: FloatArray,
        material: FloatArray,
        signedRestVolume: Float,
        deltaSeconds: Float,
        substeps: Int
    ): FloatArray
}