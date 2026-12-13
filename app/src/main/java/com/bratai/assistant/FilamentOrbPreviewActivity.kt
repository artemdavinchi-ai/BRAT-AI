package com.bratai.assistant

import android.app.Activity
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Bundle
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.FrameLayout
import android.widget.TextView
import com.bratai.assistant.graphics.core.AssistantVisualState
import com.bratai.assistant.graphics.core.CameraModel
import com.bratai.assistant.graphics.core.CameraDistanceController
import com.bratai.assistant.graphics.core.CameraOrbitResolver
import com.bratai.assistant.graphics.core.GraphicsFramePacket
import com.bratai.assistant.graphics.core.GraphicsFrameTime
import com.bratai.assistant.graphics.core.GraphicsRuntime
import com.bratai.assistant.graphics.core.GraphicsRuntimeLifecycleCoordinator
import com.bratai.assistant.graphics.core.GraphicsStateSnapshot
import com.bratai.assistant.graphics.core.InputInteractionArbitrator
import com.bratai.assistant.graphics.core.InputInteractionIntent
import com.bratai.assistant.graphics.core.LivingOrbParameters
import com.bratai.assistant.graphics.core.Matrix4x4
import com.bratai.assistant.graphics.core.OrbGeometryParameters
import com.bratai.assistant.graphics.core.OrbHitTester
import com.bratai.assistant.graphics.core.ResolvedSceneObject
import com.bratai.assistant.graphics.core.SceneLayer
import com.bratai.assistant.graphics.core.SceneObjectId
import com.bratai.assistant.graphics.core.SurfaceContact
import com.bratai.assistant.graphics.core.SurfaceRayHit
import com.bratai.assistant.graphics.core.Transform3D
import com.bratai.assistant.graphics.core.Vector3
import com.bratai.assistant.graphics.core.ViewportSize
import com.bratai.assistant.graphics.core.RendererFrameStatus
import com.bratai.assistant.graphics.core.GraphicsRendererState
import com.bratai.assistant.graphics.core.RendererInitialization
import com.bratai.assistant.graphics.render.filament.AndroidFilamentSurface
import com.bratai.assistant.graphics.render.filament.FilamentGraphicsRenderer
import com.bratai.assistant.graphics.render.gpu.GpuCapabilityProbe

/**
 * Evaluation host for the BRAT-owned mesh -> frame packet -> Filament renderer path.
 * This is a graphics workbench only; it is not connected to the production home screen.
 */
class FilamentOrbPreviewActivity : Activity(), SurfaceHolder.Callback,
    Choreographer.FrameCallback {

    private lateinit var surfaceView: SurfaceView
    private lateinit var statusLabel: TextView
    private val renderer = FilamentGraphicsRenderer()
    @Volatile private var gpuCapabilitySummary = "GPU CAPABILITY PROBE RUNNING"
    private var lastDiagnosticsRefreshNanos = 0L
    private val graphicsRuntime = GraphicsRuntime()
    private val orbId = SceneObjectId("brat-organic-orb-preview")
    private val orbGeometry = OrbGeometryParameters(
        organicity = 0.75f,
        primaryDeformation = 0.055f,
        secondaryDeformation = 0.02f,
        silhouetteStability = 0.65f
    )

    private var viewport: ViewportSize? = null
    private var surfaceAttached = false
    private var surfaceGeneration = 0L
    private val runtimeLifecycle = GraphicsRuntimeLifecycleCoordinator()
    private var lastFrameTimeNanos: Long? = null
    private var simulationElapsedNanos = 0L
    private var frameIndex = 0L

    private var cameraYaw = 0.0
    private var cameraPitch = 0.12
    private val cameraDistanceController = CameraDistanceController()
    // Camera transforms are recomputed only after input or a zoom-distance change.
    private var cameraDirty = true
    private var lastCameraDistance = Float.NaN
    private var cachedCameraModel: CameraModel? = null
    private lateinit var scaleGestureDetector: ScaleGestureDetector
    private val inputArbitrator = InputInteractionArbitrator()
    private var activeSurfaceContact: SurfaceContact? = null

    // Non-zero on purpose: prove the observer tracks the orb away from world origin.
    private val orbWorldPosition = Vector3(1.25f, -0.5f, -0.75f)
    private val orbWorldTransform = Matrix4x4.fromTransform(Transform3D(position = orbWorldPosition))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(3, 6, 18)
        window.navigationBarColor = Color.rgb(3, 6, 18)

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(3, 6, 18))
        }

        scaleGestureDetector = ScaleGestureDetector(this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    // A pinch cannot take camera control if the primary touch began on the orb.
                    if (inputArbitrator.isEntityGestureCaptured()) return true
                    cameraDistanceController.zoomBy(detector.scaleFactor)
                    cameraDirty = true
                    return true
                }
            }
        )

        surfaceView = SurfaceView(this).apply {
            setZOrderMediaOverlay(true)
            holder.setFormat(PixelFormat.TRANSLUCENT)
            holder.addCallback(this@FilamentOrbPreviewActivity)
            setOnTouchListener { _, event -> handleInteractionTouch(event) }
        }

        statusLabel = TextView(this).apply {
            text = "BRAT GRAPHICS LAB  •  FILAMENT 1.75.1\nBRAT INDEXED MESH"
            setTextColor(Color.rgb(166, 218, 235))
            textSize = 11f
            letterSpacing = 0.12f
            gravity = Gravity.CENTER
            setPadding(24, 28, 24, 28)
        }

        root.addView(surfaceView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        root.addView(statusLabel, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        ))
        setContentView(root)

        try {
            graphicsRuntime.initializeOrganicOrb(orbId, 0.0, orbGeometry)
            renderer.initialize(RendererInitialization(
                applicationName = "BRAT Graphics Lab",
                requireTransparentOutput = true
            ))
            statusLabel.text = "BRAT GRAPHICS LAB\nLIVE ORGANIC GEOMETRY • DRAG TO ROTATE"
            startGpuCapabilityProbe()
        } catch (error: Throwable) {
            statusLabel.text = "RENDERER INIT FAILED\n${error.javaClass.simpleName}: ${error.message}"
            android.util.Log.e("BRAT_FILAMENT", "Renderer initialization failed", error)
        }
    }

    private fun startGpuCapabilityProbe() {
        Thread({
            val report = GpuCapabilityProbe.run(packageManager)
            gpuCapabilitySummary = report.compactText() + " • Filament ${renderer.activeBackend}/${renderer.activeFeatureLevel}"
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    statusLabel.text = "BRAT GRAPHICS LAB\n$gpuCapabilitySummary"
                }
            }
        }, "BRAT-GPU-Capability-Probe").apply {
            isDaemon = true
            start()
        }
    }

    private fun handleInteractionTouch(event: MotionEvent): Boolean {
        scaleGestureDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val size = viewport ?: ViewportSize(
                    surfaceView.width.coerceAtLeast(1),
                    surfaceView.height.coerceAtLeast(1),
                    resources.displayMetrics.density
                )
                // Resolve from the live input state, not a possibly one-frame-stale render cache.
                val camera = CameraOrbitResolver.resolve(
                    yawRadians = cameraYaw,
                    pitchRadians = cameraPitch,
                    distance = cameraDistanceController.currentDistance,
                    targetPosition = orbWorldPosition
                )
                val initialHit = surfaceHitAt(event.x, event.y, size)
                val hitEntity = initialHit != null
                activeSurfaceContact = initialHit?.let(::contactFromHit)
                inputArbitrator.onPointerDown(
                    pointerId = event.getPointerId(0),
                    x = event.x,
                    y = event.y,
                    eventTimeMillis = event.eventTime,
                    hitEntity = hitEntity
                )
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                val index = event.actionIndex
                inputArbitrator.onPointerDown(
                    pointerId = event.getPointerId(index),
                    x = event.getX(index),
                    y = event.getY(index),
                    eventTimeMillis = event.eventTime,
                    hitEntity = false
                )
            }
            MotionEvent.ACTION_MOVE -> if (event.pointerCount == 1) {
                if (inputArbitrator.isEntityGestureCaptured()) {
                    updateSurfaceContact(event.x, event.y)
                }
                val intents = inputArbitrator.onPointerMove(
                    pointerId = event.getPointerId(0),
                    x = event.x,
                    y = event.y
                )
                applyInteractionIntents(intents)
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val remainingPointers = event.pointerCount - 1
                if (remainingPointers == 1) {
                    // Continue the same logical gesture with the remaining finger.
                    // In particular, an entity-origin gesture stays entity-owned
                    // after pinch handling; it must not be reclassified as camera input.
                    val remainingIndex = if (event.actionIndex == 0) 1 else 0
                    inputArbitrator.onPointerHandoff(
                        pointerId = event.getPointerId(remainingIndex),
                        x = event.getX(remainingIndex),
                        y = event.getY(remainingIndex),
                        eventTimeMillis = event.eventTime
                    )
                    if (inputArbitrator.isEntityGestureCaptured()) {
                        updateSurfaceContact(event.getX(remainingIndex), event.getY(remainingIndex))
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                val intents = inputArbitrator.onPointerUp(
                    pointerId = event.getPointerId(0),
                    x = event.x,
                    y = event.y,
                    eventTimeMillis = event.eventTime
                )
                applyInteractionIntents(intents)
                releaseSurfaceContact()
            }
            MotionEvent.ACTION_CANCEL -> {
                inputArbitrator.onCancel()
                releaseSurfaceContact()
            }
        }
        return true
    }

    private fun surfaceHitAt(x: Float, y: Float, size: ViewportSize? = null): SurfaceRayHit? {
        val targetViewport = size ?: viewport ?: ViewportSize(
            surfaceView.width.coerceAtLeast(1),
            surfaceView.height.coerceAtLeast(1),
            resources.displayMetrics.density
        )
        val surface = graphicsRuntime.currentOrganicOrbRestSurface(orbId) ?: return null
        val camera = CameraOrbitResolver.resolve(
            yawRadians = cameraYaw,
            pitchRadians = cameraPitch,
            distance = cameraDistanceController.currentDistance,
            targetPosition = orbWorldPosition
        )
        return OrbHitTester.intersectSurface(
            screenX = x,
            screenY = y,
            viewport = targetViewport,
            camera = camera,
            worldTransform = orbWorldTransform,
            surface = surface
        )
    }

    private fun contactFromHit(hit: SurfaceRayHit) = SurfaceContact(
        triangleIndex = hit.triangleIndex,
        barycentricA = hit.barycentricA,
        barycentricB = hit.barycentricB,
        barycentricC = hit.barycentricC,
        localPosition = hit.localPosition
    )

    private fun updateSurfaceContact(x: Float, y: Float) {
        val hit = surfaceHitAt(x, y)
        if (hit != null) {
            activeSurfaceContact = contactFromHit(hit)
        } else {
            releaseSurfaceContact()
        }
    }

    private fun releaseSurfaceContact() {
        val elapsed = simulationElapsedNanos / 1_000_000_000.0
        activeSurfaceContact = activeSurfaceContact?.releaseAt(elapsed)
    }

    private fun applyInteractionIntents(intents: List<InputInteractionIntent>) {
        intents.forEach { intent ->
            when (intent) {
                is InputInteractionIntent.CameraOrbitDelta -> {
                    // Camera navigation begins only after arbitration recognizes a drag.
                    cameraYaw -= intent.deltaX * 0.008
                    cameraPitch = (cameraPitch + intent.deltaY * 0.008).coerceIn(-1.25, 1.25)
                    cameraDirty = true
                }
                is InputInteractionIntent.EntityContactTap -> {
                    // Event-only for now: Organic Interaction / behavior is a later stage.
                    android.util.Log.d(
                        "BRAT_INTERACTION",
                        "Orb contact tap at ${intent.screenX},${intent.screenY}; " +
                            "duration=${intent.durationMillis}ms"
                    )
                }
            }
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        if (renderer.state == GraphicsRendererState.SHUTDOWN || !holder.surface.isValid || surfaceAttached) return
        try {
            val currentViewport = viewport ?: ViewportSize(
                surfaceView.width.coerceAtLeast(1),
                surfaceView.height.coerceAtLeast(1),
                resources.displayMetrics.density
            )
            renderer.attachSurface(
                AndroidFilamentSurface(holder.surface, surfaceGeneration++),
                currentViewport
            )
            surfaceAttached = true
            runtimeLifecycle.onSurfaceReady()
            statusLabel.text = "BRAT GRAPHICS LAB\nLIVE ORGANIC GEOMETRY • DRAG TO ROTATE • PINCH TO ZOOM\n$gpuCapabilitySummary"
            scheduleFrame()
        } catch (error: Throwable) {
            statusLabel.text = "SURFACE ATTACH FAILED\n${error.message}"
            android.util.Log.e("BRAT_FILAMENT", "Surface attach failed", error)
        }
    }

    override fun surfaceChanged(
        holder: SurfaceHolder,
        format: Int,
        width: Int,
        height: Int
    ) {
        if (width <= 0 || height <= 0) return
        val size = ViewportSize(width, height, resources.displayMetrics.density)
        viewport = size
        if (surfaceAttached) {
            runCatching { renderer.resize(size) }.onFailure {
                statusLabel.text = "VIEWPORT UPDATE FAILED\n${it.message}"
            }
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        inputArbitrator.onCancel()
        releaseSurfaceContact()
        runtimeLifecycle.onSurfaceUnavailable()
        Choreographer.getInstance().removeFrameCallback(this)
        lastFrameTimeNanos = null
        if (surfaceAttached) {
            runCatching { renderer.detachSurface() }
            surfaceAttached = false
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!runtimeLifecycle.onFrameCallbackDelivered()) return
        val previousFrameTimeNanos = lastFrameTimeNanos
        val deltaNanos = if (previousFrameTimeNanos == null) {
            0L
        } else {
            (frameTimeNanos - previousFrameTimeNanos).coerceIn(0L, MAX_FRAME_DELTA_NANOS)
        }
        lastFrameTimeNanos = frameTimeNanos
        simulationElapsedNanos += deltaNanos
        val size = viewport
        if (size != null) {
            val elapsed = simulationElapsedNanos / 1_000_000_000.0
            if (activeSurfaceContact?.strengthAt(elapsed) == 0f) activeSurfaceContact = null
            graphicsRuntime.submitOrganicOrbFrame(orbId,
                elapsedSeconds = elapsed,
                deltaSeconds = deltaNanos / 1_000_000_000f,
                geometry = orbGeometry,
                contact = activeSurfaceContact
            )
            val preparedMesh = graphicsRuntime.currentOrganicOrbMesh(orbId)
            val cameraDistance = cameraDistanceController.update(deltaNanos / 1_000_000_000.0)
            if (cameraDirty || cameraDistance != lastCameraDistance) {
                // Resolve position AND orientation as one orbit pose. The camera
                // must keep looking at the world origin while moving on a fixed-radius sphere.
                cachedCameraModel = CameraOrbitResolver.resolve(
                    yawRadians = cameraYaw,
                    pitchRadians = cameraPitch,
                    distance = cameraDistance,
                    targetPosition = orbWorldPosition
                )
                lastCameraDistance = cameraDistance
                cameraDirty = false
            }
            val frame = GraphicsFramePacket(
                time = GraphicsFrameTime(
                    elapsedSeconds = elapsed,
                    deltaSeconds = if (deltaNanos == 0L) 1.0 / 60.0 else deltaNanos / 1_000_000_000.0,
                    frameIndex = frameIndex++
                ),
                visualState = GraphicsStateSnapshot(AssistantVisualState.IDLE),
                viewport = size,
                safeInsets = AndroidSafeInsetsResolver.resolve(surfaceView),
                camera = cachedCameraModel ?: CameraModel(),
                objects = listOf(
                    ResolvedSceneObject(
                        id = orbId,
                        sceneLayer = SceneLayer.MIDGROUND,
                        worldTransform = orbWorldTransform,
                        visible = true,
                        renderOrder = 0,
                        orbParameters = LivingOrbParameters(geometry = orbGeometry),
                        surfaceContact = activeSurfaceContact,
                        orbMesh = preparedMesh
                    )
                )
            )
            val result = renderer.render(frame)
            if (frameTimeNanos - lastDiagnosticsRefreshNanos >= 500_000_000L) {
                lastDiagnosticsRefreshNanos = frameTimeNanos
                val metrics = graphicsRuntime.organicOrbDiagnostics(orbId)
                if (metrics != null) {
                    val p = metrics.matterPipeline
                    val s = p.solver
                    fun ms(nanos: Long) = nanos / 1_000_000.0
                    statusLabel.text = buildString {
                        appendLine("BRAT GRAPHICS LAB")
                        appendLine(gpuCapabilitySummary)
                        appendLine("Rest mesh ${ms(metrics.lastRestGenerationNanos)}ms • Matter ${ms(metrics.lastMatterAdvanceNanos)}ms")
                        appendLine("Worker ${ms(metrics.lastWorkerTotalNanos)}ms • Upload ${ms(renderer.lastGeometryUploadSubmissionNanos)}ms")
                        appendLine("Render CPU ${ms(result.cpuSubmissionNanos)}ms • Mesh age ${ms(metrics.meshAgeNanos)}ms")
                        appendLine("PREP: topology ${ms(p.topologyBuildNanos)} | positions ${ms(p.restConversionNanos)} | rest ${ms(p.restSurfaceBuildNanos)}ms")
                        appendLine("STATE: rebase ${ms(p.stateRebaseNanos)} | contacts ${ms(p.contactBuildNanos)}ms")
                        appendLine("SOLVER ${ms(p.solverNanos)}ms • ${s.substepCount} substeps")
                        appendLine("  edges ${ms(s.edgesNanos)} | memory ${ms(s.shapeMemoryNanos)}ms")
                        appendLine("  volume ${ms(s.volumeMeasureNanos)} + ${ms(s.volumeGradientNanos)}ms")
                        appendLine("  contacts ${ms(s.contactsNanos)} | integrate ${ms(s.integrationNanos)}ms")
                        appendLine("OUTPUT: apply ${ms(p.stateApplyNanos)} | normals ${ms(p.normalRebuildNanos)}ms")
                        appendLine("Jobs ${metrics.completedFrameCount} • Busy skips ${metrics.workerBusySkipCount} • Running ${metrics.workerRunning}")
                    }
                }
            }
            if (result.status == RendererFrameStatus.RECOVERY_REQUIRED) {
                statusLabel.text = "RENDER RECOVERY REQUIRED\n${result.diagnostic}"
                android.util.Log.e("BRAT_FILAMENT", "Frame failed: ${result.diagnostic}")
                return
            }
        }
        scheduleFrame()
    }

    private fun scheduleFrame() {
        if (runtimeLifecycle.tryScheduleFrame()) {
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun onResume() {
        super.onResume()
        runtimeLifecycle.onActivityResumed()
        lastFrameTimeNanos = null
        scheduleFrame()
    }

    override fun onPause() {
        inputArbitrator.onCancel()
        releaseSurfaceContact()
        runtimeLifecycle.onActivityPaused()
        Choreographer.getInstance().removeFrameCallback(this)
        lastFrameTimeNanos = null
        super.onPause()
    }

    override fun onDestroy() {
        runtimeLifecycle.onShutdown()
        Choreographer.getInstance().removeFrameCallback(this)
        runCatching { renderer.shutdown() }
        graphicsRuntime.close()
        super.onDestroy()
    }

    private companion object {
        const val MAX_FRAME_DELTA_NANOS = 100_000_000L
    }
}
