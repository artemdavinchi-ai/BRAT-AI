package com.bratai.assistant.graphics.render.filament

import com.bratai.assistant.graphics.core.CameraModel
import com.bratai.assistant.graphics.core.CameraSpatialResolver
import com.bratai.assistant.graphics.core.Vector3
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
import com.bratai.assistant.graphics.core.SurfaceGeometrySnapshot
import com.bratai.assistant.graphics.core.SurfaceGeometrySnapshotProvider
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Filament
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.SwapChain
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.filamat.MaterialBuilder

/**
 * First concrete implementation of the backend-neutral renderer contract.
 *
 * P0 deliberately clears the target and establishes Filament lifecycle ownership.
 * Scene-object/material binding is a later milestone; this adapter does not pretend
 * that an empty frame is an already-rendered BRAT orb.
 *
 * All methods must be called serially on the renderer thread selected by the host.
 * The Android Surface is borrowed, never released or otherwise owned by this class.
 */
class FilamentGraphicsRenderer : GraphicsRenderer, SurfaceGeometrySnapshotProvider {
    private var rendererState = GraphicsRendererState.UNINITIALIZED
    override val state: GraphicsRendererState
        get() = rendererState

    override val currentSurfaceGeometry: SurfaceGeometrySnapshot?
        get() = orbSceneBinding?.currentSurfaceGeometry

    val lastUploadMetrics: FilamentUploadMetrics
        get() = orbSceneBinding?.lastUploadMetrics ?: FilamentUploadMetrics()

    private var initialization: RendererInitialization? = null
    private var capabilities: GraphicsRendererCapabilities? = null
    private var engine: Engine? = null
    private var filamentRenderer: Renderer? = null
    private var scene: Scene? = null
    private var filamentView: View? = null
    private var camera: Camera? = null
    private var cameraEntity: Int = 0
    private var swapChain: SwapChain? = null
    private var attachedSurface: AndroidFilamentSurface? = null
    private var viewport: ViewportSize? = null
    private var frameIndex = 0L
    private var lastAppliedCamera: CameraModel? = null
    private var lastAppliedViewport: ViewportSize? = null
    private var orbSceneBinding: FilamentOrbSceneBinding? = null
    @Volatile var lastCpuSubmissionNanos: Long = 0L
        private set

    override fun initialize(request: RendererInitialization): GraphicsRendererCapabilities {
        check(rendererState == GraphicsRendererState.UNINITIALIZED) {
            "Filament renderer can initialize only once before shutdown"
        }
        initialization = request
        createBackend()
        val result = GraphicsRendererCapabilities(
            backendId = "filament",
            backendVersion = "1.75.1",
            // Conservative mobile baseline; device-specific querying belongs to capability discovery.
            maxTextureSize = 2048,
            maxFramesInFlight = 1,
            supportsTransparentOutput = true,
            supportsWideColor = false,
            supportsContextRecovery = true
        )
        if (request.requireTransparentOutput && !result.supportsTransparentOutput) {
            destroyBackend()
            rendererState = GraphicsRendererState.SHUTDOWN
            error("Filament backend cannot satisfy transparent-output requirement")
        }
        capabilities = result
        rendererState = GraphicsRendererState.READY
        return result
    }

    override fun attachSurface(surface: RendererSurfaceHandle, viewport: ViewportSize) {
        check(rendererState == GraphicsRendererState.READY) {
            "A surface can be attached only while the renderer is READY"
        }
        val androidSurface = surface as? AndroidFilamentSurface
            ?: throw IllegalArgumentException("Filament requires AndroidFilamentSurface")
        require(androidSurface.isValid) { "Cannot attach an invalid Android Surface" }
        this.viewport = viewport
        attachedSurface = androidSurface
        try {
            createSwapChain(androidSurface)
            applyViewport(viewport)
            rendererState = GraphicsRendererState.SURFACE_ATTACHED
        } catch (error: Throwable) {
            destroySwapChain()
            attachedSurface = null
            this.viewport = null
            rendererState = GraphicsRendererState.READY
            throw error
        }
    }

    override fun resize(viewport: ViewportSize) {
        check(rendererState == GraphicsRendererState.SURFACE_ATTACHED) {
            "Resize requires an attached surface"
        }
        this.viewport = viewport
        applyViewport(viewport)
    }

    override fun render(frame: GraphicsFramePacket): RendererFrameResult {
        if (rendererState != GraphicsRendererState.SURFACE_ATTACHED ||
            attachedSurface?.isValid != true || swapChain == null
        ) {
            return RendererFrameResult(
                status = RendererFrameStatus.SKIPPED_SURFACE_UNAVAILABLE,
                frameIndex = frameIndex,
                cpuSubmissionNanos = 0L,
                diagnostic = "No valid Filament swap chain is attached"
            )
        }

        val localRenderer = filamentRenderer
            ?: return recoveryRequired("Filament renderer resource is missing")
        val localView = filamentView
            ?: return recoveryRequired("Filament view resource is missing")
        val localSwapChain = swapChain
            ?: return recoveryRequired("Filament swap chain is missing")

        val startNanos = System.nanoTime()
        return try {
            if (frame.camera != lastAppliedCamera || frame.viewport != lastAppliedViewport) {
                applyFrameCamera(frame.camera, frame.viewport)
                lastAppliedCamera = frame.camera
                lastAppliedViewport = frame.viewport
            }
            if (!localRenderer.beginFrame(localSwapChain, startNanos)) {
                RendererFrameResult(
                    status = RendererFrameStatus.SKIPPED_SURFACE_UNAVAILABLE,
                    frameIndex = frameIndex,
                    cpuSubmissionNanos = System.nanoTime() - startNanos,
                    diagnostic = "Filament declined beginFrame"
                )
            } else {
                try {
                    orbSceneBinding?.synchronize(frame)
                    localRenderer.render(localView)
                } finally {
                    localRenderer.endFrame()
                }
                frameIndex += 1L
                lastCpuSubmissionNanos = System.nanoTime() - startNanos
                RendererFrameResult(
                    status = RendererFrameStatus.RENDERED,
                    frameIndex = frameIndex,
                    cpuSubmissionNanos = System.nanoTime() - startNanos
                )
            }
        } catch (error: Throwable) {
            lastCpuSubmissionNanos = System.nanoTime() - startNanos
            rendererState = GraphicsRendererState.LOST
            RendererFrameResult(
                status = RendererFrameStatus.RECOVERY_REQUIRED,
                frameIndex = frameIndex,
                cpuSubmissionNanos = System.nanoTime() - startNanos,
                diagnostic = "Filament render failed: ${error.javaClass.simpleName}: ${error.message}"
            )
        }
    }

    override fun detachSurface() {
        check(rendererState == GraphicsRendererState.SURFACE_ATTACHED ||
            rendererState == GraphicsRendererState.LOST) {
            "A surface can be detached only when attached or after device loss"
        }
        destroySwapChain()
        attachedSurface = null
        viewport = null
        if (rendererState != GraphicsRendererState.SHUTDOWN) {
            rendererState = GraphicsRendererState.READY
        }
    }

    override fun recoverDevice(): RendererRecoveryResult {
        if (rendererState != GraphicsRendererState.LOST) {
            return RendererRecoveryResult(
                RendererRecoveryStatus.UNSUPPORTED,
                "Recovery is available only after the renderer enters LOST state"
            )
        }
        val request = initialization
            ?: return RendererRecoveryResult(
                RendererRecoveryStatus.REINITIALIZATION_REQUIRED,
                "Original initialization request is unavailable"
            )
        val oldSurface = attachedSurface
        val oldViewport = viewport
        return try {
            destroyBackend()
            createBackend()
            if (oldSurface != null && oldSurface.isValid && oldViewport != null) {
                createSwapChain(oldSurface)
                applyViewport(oldViewport)
                rendererState = GraphicsRendererState.SURFACE_ATTACHED
            } else {
                rendererState = GraphicsRendererState.READY
            }
            RendererRecoveryResult(RendererRecoveryStatus.RECOVERED)
        } catch (error: Throwable) {
            destroyBackend()
            rendererState = GraphicsRendererState.LOST
            RendererRecoveryResult(
                RendererRecoveryStatus.REINITIALIZATION_REQUIRED,
                "Filament recreation failed: ${error.javaClass.simpleName}: ${error.message}"
            )
        }
    }

    override fun shutdown() {
        if (rendererState == GraphicsRendererState.SHUTDOWN) return
        destroyBackend()
        attachedSurface = null
        viewport = null
        initialization = null
        capabilities = null
        rendererState = GraphicsRendererState.SHUTDOWN
    }

    private fun createBackend() {
        FilamentBootstrap.ensureInitialized()
        MaterialBuilder.init()
        val localEngine = Engine.create()
        engine = localEngine
        try {
            filamentRenderer = localEngine.createRenderer()
            scene = localEngine.createScene()
            filamentView = localEngine.createView()
            cameraEntity = EntityManager.get().create()
            camera = localEngine.createCamera(cameraEntity)
            val localCamera = camera ?: error("Filament camera creation failed")
            localCamera.lookAt(
                0.0, 0.0, 3.0,
                0.0, 0.0, 0.0,
                0.0, 1.0, 0.0
            )
            localCamera.setProjection(
                45.0, 1.0, 0.05, 100.0, Camera.Fov.VERTICAL
            )
            val localView = filamentView ?: error("Filament view creation failed")
            orbSceneBinding = FilamentOrbSceneBinding(
                localEngine,
                scene ?: error("Filament scene creation failed")
            )
            localView.camera = localCamera
            localView.scene = scene ?: error("Filament scene creation failed")

            val clearOptions = (filamentRenderer
                ?: error("Filament renderer creation failed")).clearOptions.apply {
                clear = true
                discard = true
                clearColor = doubleArrayOf(0.0, 0.0, 0.0, 0.0)
            }
            filamentRenderer?.setClearOptions(clearOptions)
        } catch (error: Throwable) {
            destroyBackend()
            throw error
        }
    }

    private fun createSwapChain(surface: AndroidFilamentSurface) {
        val localEngine = engine ?: error("Filament engine is unavailable")
        check(surface.isValid) { "Android Surface became invalid before swap-chain creation" }
        swapChain = localEngine.createSwapChain(surface.surface)
    }

    private fun applyViewport(size: ViewportSize) {
        // Screen layout rectangles are metadata, not render scissors. Filament owns
        // the complete Surface; clipping to the orb's square allocation creates
        // the visible square frame during camera zoom.
        filamentView?.viewport = Viewport(0, 0, size.widthPx, size.heightPx)
        camera?.setProjection(
            45.0, size.aspectRatio.toDouble(), 0.05, 100.0, Camera.Fov.VERTICAL
        )
    }

    private fun applyFrameCamera(cameraModel: CameraModel, size: ViewportSize) {
        val localCamera = camera ?: error("Filament camera is unavailable")
        val spatial = CameraSpatialResolver.resolve(cameraModel, size)
        val target = Vector3(
            cameraModel.position.x + spatial.forward.x,
            cameraModel.position.y + spatial.forward.y,
            cameraModel.position.z + spatial.forward.z
        )
        localCamera.lookAt(
            cameraModel.position.x.toDouble(),
            cameraModel.position.y.toDouble(),
            cameraModel.position.z.toDouble(),
            target.x.toDouble(), target.y.toDouble(), target.z.toDouble(),
            spatial.up.x.toDouble(), spatial.up.y.toDouble(), spatial.up.z.toDouble()
        )
        localCamera.setProjection(
            cameraModel.verticalFovDegrees.toDouble(),
            size.aspectRatio.toDouble(),
            cameraModel.nearPlane.toDouble(),
            cameraModel.farPlane.toDouble(),
            Camera.Fov.VERTICAL
        )
        filamentView?.viewport = Viewport(0, 0, size.widthPx, size.heightPx)
    }

    private fun recoveryRequired(message: String): RendererFrameResult {
        rendererState = GraphicsRendererState.LOST
        return RendererFrameResult(
            status = RendererFrameStatus.RECOVERY_REQUIRED,
            frameIndex = frameIndex,
            cpuSubmissionNanos = 0L,
            diagnostic = message
        )
    }

    private fun destroySwapChain() {
        val localEngine = engine
        val localSwapChain = swapChain
        if (localEngine != null && localSwapChain != null) {
            localEngine.destroySwapChain(localSwapChain)
            localEngine.flushAndWait()
        }
        swapChain = null
    }

    private fun destroyBackend() {
        val localEngine = engine ?: return
        runCatching { destroySwapChain() }
        // Release renderables and their buffers while the borrowed Scene and Engine are alive.
        orbSceneBinding?.let { runCatching { it.close() } }
        orbSceneBinding = null
        filamentView?.let { runCatching { localEngine.destroyView(it) } }
        scene?.let { runCatching { localEngine.destroyScene(it) } }
        filamentRenderer?.let { runCatching { localEngine.destroyRenderer(it) } }
        if (cameraEntity != 0) {
            runCatching { localEngine.destroyCameraComponent(cameraEntity) }
            runCatching { EntityManager.get().destroy(cameraEntity) }
        }
        runCatching { localEngine.flushAndWait() }
        runCatching { localEngine.destroy() }
        runCatching { MaterialBuilder.shutdown() }
        lastAppliedCamera = null
        lastAppliedViewport = null
        engine = null
        filamentRenderer = null
        scene = null
        filamentView = null
        camera = null
        cameraEntity = 0
        swapChain = null
    }
}

/** Filament's process-wide native initialization is performed once. */
private object FilamentBootstrap {
    @Volatile private var initialized = false

    @Synchronized
    fun ensureInitialized() {
        if (!initialized) {
            Filament.init()
            initialized = true
        }
    }
}
