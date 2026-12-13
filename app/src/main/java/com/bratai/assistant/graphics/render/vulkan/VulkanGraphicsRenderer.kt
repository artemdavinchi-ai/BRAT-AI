package com.bratai.assistant.graphics.render.vulkan

import android.content.Context
import com.bratai.assistant.graphics.core.GraphicsFramePacket
import com.bratai.assistant.graphics.core.GraphicsRenderer
import com.bratai.assistant.graphics.core.GraphicsRendererCapabilities
import com.bratai.assistant.graphics.core.GraphicsRendererState
import com.bratai.assistant.graphics.core.RendererFrameResult
import com.bratai.assistant.graphics.core.RendererFrameStatus
import com.bratai.assistant.graphics.core.RendererInitialization
import com.bratai.assistant.graphics.core.RendererRecoveryResult
import com.bratai.assistant.graphics.core.RendererRecoveryStatus
import com.bratai.assistant.graphics.core.RendererSurfaceHandle
import com.bratai.assistant.graphics.core.ViewportSize

/**
 * First native Vulkan backend milestone: Android surface/swapchain lifecycle and a static
 * reference sphere. It is intentionally isolated from production ORB simulation.
 *
 * All methods are serialized by the host on one renderer thread. The Android Surface is
 * borrowed and is never released by this class.
 */
class VulkanGraphicsRenderer(
    context: Context
) : GraphicsRenderer {
    private val appContext = context.applicationContext
    private var rendererState = GraphicsRendererState.UNINITIALIZED
    override val state: GraphicsRendererState
        get() = rendererState

    private var nativeHandle = 0L
    private var attachedSurface: AndroidVulkanSurface? = null
    private var viewport: ViewportSize? = null
    private var vertexShader: ByteArray? = null
    private var fragmentShader: ByteArray? = null
    private var computeShader: ByteArray? = null
    private var frameIndex = 0L

    override fun initialize(request: RendererInitialization): GraphicsRendererCapabilities {
        check(rendererState == GraphicsRendererState.UNINITIALIZED) {
            "Vulkan renderer can initialize only once before shutdown"
        }
        check(!request.requireTransparentOutput) {
            "The initial Vulkan reference backend does not claim transparent-output support"
        }
        vertexShader = appContext.assets.open("shaders/orb.vert.spv").use { it.readBytes() }
        fragmentShader = appContext.assets.open("shaders/orb.frag.spv").use { it.readBytes() }
        computeShader = appContext.assets.open("shaders/orb_geometry.comp.spv").use { it.readBytes() }
        rendererState = GraphicsRendererState.READY
        return GraphicsRendererCapabilities(
            backendId = "vulkan-native",
            backendVersion = "1.0",
            maxTextureSize = 4096,
            maxFramesInFlight = 1,
            supportsTransparentOutput = false,
            supportsWideColor = false,
            supportsContextRecovery = false
        )
    }

    override fun attachSurface(surface: RendererSurfaceHandle, viewport: ViewportSize) {
        check(rendererState == GraphicsRendererState.READY) {
            "A Vulkan surface can be attached only while the renderer is READY"
        }
        val androidSurface = surface as? AndroidVulkanSurface
            ?: throw IllegalArgumentException("Vulkan requires AndroidVulkanSurface")
        require(androidSurface.isValid) { "Cannot attach an invalid Android Surface" }
        val vertex = checkNotNull(vertexShader)
        val fragment = checkNotNull(fragmentShader)
        nativeHandle = nativeCreate(
            androidSurface.surface,
            vertex,
            fragment,
            checkNotNull(computeShader),
            viewport.widthPx,
            viewport.heightPx
        )
        check(nativeHandle != 0L) { "Native Vulkan renderer returned a null handle" }
        attachedSurface = androidSurface
        this.viewport = viewport
        frameIndex = 0L
        rendererState = GraphicsRendererState.SURFACE_ATTACHED
    }

    override fun resize(viewport: ViewportSize) {
        check(rendererState == GraphicsRendererState.SURFACE_ATTACHED) {
            "Vulkan resize requires an attached surface"
        }
        val resized = nativeResize(
            nativeHandle,
            checkNotNull(vertexShader),
            checkNotNull(fragmentShader),
            viewport.widthPx,
            viewport.heightPx
        )
        check(resized) { "Vulkan swapchain recreation failed" }
        this.viewport = viewport
    }

    override fun render(frame: GraphicsFramePacket): RendererFrameResult {
        if (rendererState != GraphicsRendererState.SURFACE_ATTACHED ||
            attachedSurface?.isValid != true || nativeHandle == 0L
        ) {
            return RendererFrameResult(
                status = RendererFrameStatus.SKIPPED_SURFACE_UNAVAILABLE,
                frameIndex = frameIndex,
                cpuSubmissionNanos = 0L,
                diagnostic = "No valid Vulkan Android surface is attached"
            )
        }
        val started = System.nanoTime()
        val presented = nativeRender(nativeHandle, frame.time.elapsedSeconds.toFloat())
        val elapsed = (System.nanoTime() - started).coerceAtLeast(0L)
        if (!presented) {
            return RendererFrameResult(
                status = RendererFrameStatus.RECOVERY_REQUIRED,
                frameIndex = frameIndex,
                cpuSubmissionNanos = elapsed,
                diagnostic = "Vulkan acquire/present requires swapchain recovery or recreation"
            )
        }
        frameIndex += 1L
        return RendererFrameResult(
            status = RendererFrameStatus.RENDERED,
            frameIndex = frameIndex,
            cpuSubmissionNanos = elapsed
        )
    }

    override fun detachSurface() {
        if (nativeHandle != 0L) {
            nativeDestroy(nativeHandle)
            nativeHandle = 0L
        }
        attachedSurface = null
        viewport = null
        if (rendererState == GraphicsRendererState.SURFACE_ATTACHED) {
            rendererState = GraphicsRendererState.READY
        }
    }

    override fun recoverDevice(): RendererRecoveryResult =
        RendererRecoveryResult(
            status = RendererRecoveryStatus.REINITIALIZATION_REQUIRED,
            diagnostic = "The initial Vulkan backend requires full reinitialization after device loss"
        )

    override fun shutdown() {
        if (rendererState == GraphicsRendererState.SHUTDOWN) return
        detachSurface()
        vertexShader = null
        fragmentShader = null
        computeShader = null
        rendererState = GraphicsRendererState.SHUTDOWN
    }

    private external fun nativeCreate(
        surface: android.view.Surface,
        vertexShader: ByteArray,
        fragmentShader: ByteArray,
        computeShader: ByteArray,
        width: Int,
        height: Int
    ): Long

    private external fun nativeRender(handle: Long, phase: Float): Boolean

    private external fun nativeResize(
        handle: Long,
        vertexShader: ByteArray,
        fragmentShader: ByteArray,
        width: Int,
        height: Int
    ): Boolean

    private external fun nativeDestroy(handle: Long)

    companion object {
        init {
            System.loadLibrary("brat_vulkan_probe")
        }
    }
}
