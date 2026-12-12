package com.bratai.assistant.graphics.core

/** Lifecycle states exposed by a renderer implementation. */
enum class GraphicsRendererState { UNINITIALIZED, READY, SURFACE_ATTACHED, LOST, SHUTDOWN }
enum class RendererFrameStatus { RENDERED, SKIPPED_SURFACE_UNAVAILABLE, RECOVERY_REQUIRED }
enum class RendererRecoveryStatus { RECOVERED, REINITIALIZATION_REQUIRED, UNSUPPORTED }

/** Opaque platform-surface boundary; generation changes when the native surface is recreated. */
interface RendererSurfaceHandle {
    val generation: Long
    val isValid: Boolean
}

data class RendererInitialization(
    val applicationName: String = "BRAT AI",
    val enableValidation: Boolean = false,
    val requireTransparentOutput: Boolean = false
) {
    init { require(applicationName.isNotBlank()) }
}

data class GraphicsRendererCapabilities(
    val backendId: String,
    val backendVersion: String,
    val maxTextureSize: Int,
    val maxFramesInFlight: Int,
    val supportsTransparentOutput: Boolean,
    val supportsWideColor: Boolean,
    val supportsContextRecovery: Boolean
) {
    init {
        require(backendId.isNotBlank())
        require(backendVersion.isNotBlank())
        require(maxTextureSize > 0)
        require(maxFramesInFlight > 0)
    }
}

data class RendererFrameResult(
    val status: RendererFrameStatus,
    val frameIndex: Long,
    val cpuSubmissionNanos: Long,
    val diagnostic: String? = null
) {
    init {
        require(frameIndex >= 0L)
        require(cpuSubmissionNanos >= 0L)
    }
}

data class RendererRecoveryResult(
    val status: RendererRecoveryStatus,
    val diagnostic: String? = null
)

/**
 * Backend-neutral contract between GraphicsRuntime and a concrete renderer.
 * Implementations own backend resources but never own platform-surface lifetime.
 * The host serializes calls on the backend-required thread. Rendering consumes immutable
 * GraphicsFramePacket values and must not query assistant logic, Data Hub, microphone APIs,
 * or Android UI state.
 */
interface GraphicsRenderer : AutoCloseable {
    val state: GraphicsRendererState
    fun initialize(request: RendererInitialization): GraphicsRendererCapabilities
    fun attachSurface(surface: RendererSurfaceHandle, viewport: ViewportSize)
    fun resize(viewport: ViewportSize)
    fun render(frame: GraphicsFramePacket): RendererFrameResult
    fun detachSurface()
    fun recoverDevice(): RendererRecoveryResult
    fun shutdown()
    override fun close() = shutdown()
}
