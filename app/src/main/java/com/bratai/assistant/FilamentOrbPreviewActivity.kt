package com.bratai.assistant

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Bundle
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.Button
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
import com.bratai.assistant.graphics.render.filament.FilamentUploadMetrics
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Evaluation host for the BRAT-owned mesh -> frame packet -> Filament renderer path.
 * This is a graphics workbench only; it is not connected to the production home screen.
 */
class FilamentOrbPreviewActivity : Activity(), SurfaceHolder.Callback,
    Choreographer.FrameCallback {

    private lateinit var surfaceView: SurfaceView
    private lateinit var statusLabel: TextView
    private val renderer = FilamentGraphicsRenderer()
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
    private data class FilamentFrameSample(val elapsedNanos: Long, val cpuSubmissionNanos: Long)
    private data class GeometryFrameSample(
        val elapsedNanos: Long,
        val submittedFrames: Long,
        val cadenceSkippedFrames: Long,
        val busySkippedFrames: Long,
        val completedJobs: Long,
        val restMeshNanos: Long,
        val matterPipelineNanos: Long,
        val jobTotalNanos: Long,
        val completedMeshAgeNanos: Long,
        val workerRunning: Boolean
    )
    private var filamentCaptureStartedNanos: Long? = null
    private var lastCapturedUploadSequence = 0L
    private val filamentFrameSamples = ArrayList<FilamentFrameSample>()
    private val geometryFrameSamples = ArrayList<GeometryFrameSample>()
    private val filamentUploadSamples = ArrayList<FilamentUploadMetrics>()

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
        val benchmarkButton = Button(this).apply {
            text = "CPU + GLES BENCHMARK"
            setOnClickListener {
                startActivity(Intent(this@FilamentOrbPreviewActivity, BratRenderingBenchmarkActivity::class.java))
            }
        }
        root.addView(benchmarkButton, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply {
            bottomMargin = (82 * resources.displayMetrics.density).toInt()
        })
        val filamentButton = Button(this).apply {
            text = "FILAMENT BASELINE • 10 SEC"
            setOnClickListener { startFilamentBaselineCapture() }
        }
        root.addView(filamentButton, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply {
            bottomMargin = (24 * resources.displayMetrics.density).toInt()
        })
        setContentView(root)

        try {
            graphicsRuntime.initializeOrganicOrb(orbId, 0.0, orbGeometry)
            renderer.initialize(RendererInitialization(
                applicationName = "BRAT Graphics Lab",
                requireTransparentOutput = true
            ))
            statusLabel.text = "BRAT GRAPHICS LAB  •  FILAMENT 1.75.1\nLIVE ORGANIC GEOMETRY • 24 HZ • DRAG TO ORBIT"
        } catch (error: Throwable) {
            statusLabel.text = "RENDERER INIT FAILED\n${error.javaClass.simpleName}: ${error.message}"
            android.util.Log.e("BRAT_FILAMENT", "Renderer initialization failed", error)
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
            statusLabel.text = "BRAT GRAPHICS LAB\nLIVE ORGANIC GEOMETRY • DRAG TO ROTATE • PINCH TO ZOOM"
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
            collectFilamentBaselineSample()
            if (result.status == RendererFrameStatus.RECOVERY_REQUIRED) {
                statusLabel.text = "RENDER RECOVERY REQUIRED\n${result.diagnostic}"
                android.util.Log.e("BRAT_FILAMENT", "Frame failed: ${result.diagnostic}")
                return
            }
        }
        scheduleFrame()
    }

    private fun startFilamentBaselineCapture() {
        filamentFrameSamples.clear()
        geometryFrameSamples.clear()
        filamentUploadSamples.clear()
        lastCapturedUploadSequence = renderer.lastUploadMetrics.sequence
        filamentCaptureStartedNanos = System.nanoTime()
        statusLabel.text = "FILAMENT BASELINE RUNNING • 10 SECONDS"
    }

    private fun collectFilamentBaselineSample() {
        val started = filamentCaptureStartedNanos ?: return
        val now = System.nanoTime()
        filamentFrameSamples += FilamentFrameSample(
            elapsedNanos = (now - started).coerceAtLeast(0L),
            cpuSubmissionNanos = renderer.lastCpuSubmissionNanos
        )
        graphicsRuntime.currentOrganicOrbPerformance(orbId)?.let { geometry ->
            geometryFrameSamples += GeometryFrameSample(
                elapsedNanos = (now - started).coerceAtLeast(0L),
                submittedFrames = geometry.submittedFrames,
                cadenceSkippedFrames = geometry.cadenceSkippedFrames,
                busySkippedFrames = geometry.busySkippedFrames,
                completedJobs = geometry.completedJobs,
                restMeshNanos = geometry.lastRestMeshNanos,
                matterPipelineNanos = geometry.lastMatterPipelineNanos,
                jobTotalNanos = geometry.lastJobTotalNanos,
                completedMeshAgeNanos = geometry.lastCompletedMeshAgeNanos,
                workerRunning = geometry.workerRunning
            )
        }
        val upload = renderer.lastUploadMetrics
        if (upload.sequence > lastCapturedUploadSequence) {
            filamentUploadSamples += upload
            lastCapturedUploadSequence = upload.sequence
        }
        if (now - started >= FILAMENT_CAPTURE_DURATION_NANOS) {
            filamentCaptureStartedNanos = null
            saveFilamentBaselineReport(now - started)
        }
    }

    private fun saveFilamentBaselineReport(durationNanos: Long) {
        fun percentile(values: List<Long>, fraction: Double): Long {
            if (values.isEmpty()) return 0L
            val sorted = values.sorted()
            val index = ((sorted.size - 1) * fraction).toInt()
            return sorted[index]
        }
        val cpuSamples = filamentFrameSamples.map { it.cpuSubmissionNanos }
        val uploadSamples = filamentUploadSamples.map { it.totalNanos }
        val uploads = JSONArray().apply {
            filamentUploadSamples.forEach { sample ->
                put(JSONObject()
                    .put("sequence", sample.sequence)
                    .put("meshCopyNanos", sample.meshCopyNanos)
                    .put("byteBufferFillNanos", sample.byteBufferFillNanos)
                    .put("setBufferCallNanos", sample.setBufferCallNanos)
                    .put("surfacePublishNanos", sample.surfacePublishNanos)
                    .put("totalNanos", sample.totalNanos)
                    .put("uploadedBytes", sample.uploadedBytes)
                    .put("vertexCount", sample.vertexCount)
                    .put("indexCount", sample.indexCount))
            }
        }
        val frames = JSONArray().apply {
            filamentFrameSamples.forEach { sample ->
                put(JSONObject()
                    .put("elapsedNanos", sample.elapsedNanos)
                    .put("cpuSubmissionNanos", sample.cpuSubmissionNanos))
            }
        }
        val geometryFrames = JSONArray().apply {
            geometryFrameSamples.forEach { sample ->
                put(JSONObject()
                    .put("elapsedNanos", sample.elapsedNanos)
                    .put("submittedFrames", sample.submittedFrames)
                    .put("cadenceSkippedFrames", sample.cadenceSkippedFrames)
                    .put("busySkippedFrames", sample.busySkippedFrames)
                    .put("completedJobs", sample.completedJobs)
                    .put("restMeshNanos", sample.restMeshNanos)
                    .put("matterPipelineNanos", sample.matterPipelineNanos)
                    .put("jobTotalNanos", sample.jobTotalNanos)
                    .put("completedMeshAgeNanos", sample.completedMeshAgeNanos)
                    .put("workerRunning", sample.workerRunning))
            }
        }
        val lastGeometry = graphicsRuntime.currentOrganicOrbPerformance(orbId)
        val report = JSONObject()
            .put("schemaVersion", 1)
            .put("backend", "filament")
            .put("backendVersion", "1.75.1")
            .put("durationNanos", durationNanos)
            .put("frameCount", cpuSamples.size)
            .put("frameCpuMedianNanos", percentile(cpuSamples, 0.50))
            .put("frameCpuP95Nanos", percentile(cpuSamples, 0.95))
            .put("uploadCount", uploadSamples.size)
            .put("uploadMedianNanos", percentile(uploadSamples, 0.50))
            .put("uploadP95Nanos", percentile(uploadSamples, 0.95))
            .put("frameSamples", frames)
            .put("geometryRuntime", JSONObject()
                .put("submittedFrames", lastGeometry?.submittedFrames ?: 0L)
                .put("cadenceSkippedFrames", lastGeometry?.cadenceSkippedFrames ?: 0L)
                .put("busySkippedFrames", lastGeometry?.busySkippedFrames ?: 0L)
                .put("completedJobs", lastGeometry?.completedJobs ?: 0L)
                .put("lastRestMeshNanos", lastGeometry?.lastRestMeshNanos ?: 0L)
                .put("lastMatterPipelineNanos", lastGeometry?.lastMatterPipelineNanos ?: 0L)
                .put("lastJobTotalNanos", lastGeometry?.lastJobTotalNanos ?: 0L)
                .put("lastCompletedMeshAgeNanos", lastGeometry?.lastCompletedMeshAgeNanos ?: 0L)
                .put("samples", geometryFrames))
            .put("geometryUploads", uploads)
            .put("notes", JSONArray()
                .put("Filament CPU submission is not GPU execution time.")
                .put("setBufferAt duration is API-call time, not completed GPU transfer time.")
                .put("Only changed-geometry uploads are included in geometryUploads."))
        val directory = File(filesDir, "benchmarks").apply { mkdirs() }
        val output = File(directory, "brat-filament-baseline-${System.currentTimeMillis()}.json")
        output.writeText(report.toString(2))
        statusLabel.text = "FILAMENT BASELINE SAVED\nFrames: ${cpuSamples.size} • uploads: ${uploadSamples.size}\nGeometry jobs: ${lastGeometry?.completedJobs ?: 0L} • busy skips: ${lastGeometry?.busySkippedFrames ?: 0L}\n${output.name}"
        android.util.Log.i("BRAT_BENCHMARK", "Filament baseline saved: ${output.absolutePath}")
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
        const val FILAMENT_CAPTURE_DURATION_NANOS = 10_000_000_000L
    }
}
