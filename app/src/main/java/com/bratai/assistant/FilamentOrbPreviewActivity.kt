package com.bratai.assistant

import android.app.Activity
import android.graphics.Color
import android.graphics.PixelFormat
import android.opengl.Matrix
import android.os.Bundle
import android.view.Choreographer
import android.view.Gravity
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.FrameLayout
import android.widget.TextView
import com.google.android.filament.Box
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Filament
import com.google.android.filament.IndexBuffer
import com.google.android.filament.Material
import com.google.android.filament.RenderableManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.SwapChain
import com.google.android.filament.VertexBuffer
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.filamat.MaterialBuilder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Disposable Filament evaluation screen.
 *
 * This Activity is intentionally isolated from MainActivity and all assistant logic.
 * It renders a small procedural, layered 3D orb to validate Filament bring-up,
 * surface transparency, material compilation, and lifecycle handling.
 */
class FilamentOrbPreviewActivity : Activity(), SurfaceHolder.Callback,
    Choreographer.FrameCallback {

    companion object {
        init {
            Filament.init()
        }

        private const val LATITUDE_SEGMENTS = 48
        private const val LONGITUDE_SEGMENTS = 64
        private const val SPHERE_COUNT = 3
    }

    private lateinit var surfaceView: SurfaceView
    private lateinit var statusLabel: TextView

    private var engine: Engine? = null
    private var renderer: Renderer? = null
    private var scene: Scene? = null
    private var filamentView: View? = null
    private var camera: Camera? = null
    private var cameraEntity = 0

    private var material: Material? = null
    private var vertexBuffer: VertexBuffer? = null
    private var indexBuffer: IndexBuffer? = null
    private var swapChain: SwapChain? = null

    private val entities = IntArray(SPHERE_COUNT)
    private val instances = arrayOfNulls<com.google.android.filament.MaterialInstance>(SPHERE_COUNT)
    private val transforms = Array(SPHERE_COUNT) { FloatArray(16) }

    private var resumed = false
    private var destroyed = false
    private var startTimeNanos = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.rgb(3, 6, 18)
        window.navigationBarColor = Color.rgb(3, 6, 18)

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(3, 6, 18))
        }

        surfaceView = SurfaceView(this).apply {
            setZOrderMediaOverlay(true)
            holder.setFormat(PixelFormat.TRANSLUCENT)
            holder.addCallback(this@FilamentOrbPreviewActivity)
        }

        statusLabel = TextView(this).apply {
            text = "BRAT GRAPHICS LAB  •  FILAMENT 1.75.1\nP0 — RENDERER BRING-UP"
            setTextColor(Color.rgb(166, 218, 235))
            textSize = 11f
            letterSpacing = 0.12f
            gravity = Gravity.CENTER
            setPadding(24, 28, 24, 28)
        }

        root.addView(
            surfaceView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        root.addView(
            statusLabel,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            )
        )
        setContentView(root)

        try {
            initializeFilament()
            statusLabel.text = "BRAT GRAPHICS LAB  •  FILAMENT 1.75.1\nP0 — ENGINE READY"
        } catch (error: Throwable) {
            statusLabel.text = "FILAMENT INIT FAILED\n${error.javaClass.simpleName}: ${error.message}"
            android.util.Log.e("BRAT_FILAMENT", "Filament initialization failed", error)
        }
    }

    private fun initializeFilament() {
        MaterialBuilder.init()

        val localEngine = Engine.create()
        engine = localEngine
        renderer = localEngine.createRenderer()
        scene = localEngine.createScene()
        filamentView = localEngine.createView()
        cameraEntity = EntityManager.get().create()
        val localCamera = localEngine.createCamera(cameraEntity)
        camera = localCamera
        localCamera.lookAt(0.0, 0.0, 4.2, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0)
        localCamera.setProjection(38.0, 1.0, 0.1, 20.0, Camera.Fov.VERTICAL)

        val localScene = scene ?: error("Scene creation failed")
        val localView = filamentView ?: error("View creation failed")
        localView.camera = localCamera
        localView.scene = localScene

        val localRenderer = renderer ?: error("Renderer creation failed")
        val clearOptions = localRenderer.clearOptions.apply {
            clear = true
            discard = true
            clearColor = doubleArrayOf(0.0, 0.0, 0.0, 0.0)
        }
        localRenderer.setClearOptions(clearOptions)

        createMaterial(localEngine)
        createSphereMesh(localEngine)
        createLayeredOrb(localEngine)
        startTimeNanos = System.nanoTime()
    }

    private fun createMaterial(localEngine: Engine) {
        val shader = """
            void material(inout MaterialInputs material) {
                prepareMaterial(material);

                float2 uv = getUV0();
                float t = materialParams.uTime;
                float layer = materialParams.uLayer;

                float flowA = sin(uv.x * 18.8496 + t * 0.34 + layer * 1.7);
                float flowB = sin(uv.y * 12.5664 - t * 0.23 + layer * 2.1);
                float flowC = sin((uv.x + uv.y) * 25.1327 + t * 0.17);
                float ridge = pow(clamp(0.5 + 0.22 * flowA + 0.18 * flowB + 0.10 * flowC, 0.0, 1.0), 4.0);

                float3 abyss = float3(0.006, 0.012, 0.055);
                float3 blue = float3(0.018, 0.16, 0.34);
                float3 cyan = float3(0.025, 0.68, 0.82);
                float3 pearl = float3(0.40, 0.86, 0.94);

                float3 color = mix(abyss, blue, ridge);
                color = mix(color, cyan, smoothstep(0.58, 0.88, ridge));
                color = mix(color, pearl, smoothstep(0.90, 0.99, ridge) * (0.25 + 0.20 * layer));

                float alpha = materialParams.uOpacity * (0.22 + 0.78 * ridge);
                material.baseColor = float4(color * alpha, alpha);
                material.emissive = color * (0.08 + ridge * 0.48);
            }
        """.trimIndent()

        val packageData = MaterialBuilder()
            .name("BRAT_Liquid_Prototype")
            .shading(MaterialBuilder.Shading.UNLIT)
            .platform(MaterialBuilder.Platform.MOBILE)
            .targetApi(MaterialBuilder.TargetApi.ALL)
            .require(MaterialBuilder.VertexAttribute.UV0)
            .uniformParameter(MaterialBuilder.UniformType.FLOAT, "uTime")
            .uniformParameter(MaterialBuilder.UniformType.FLOAT, "uLayer")
            .uniformParameter(MaterialBuilder.UniformType.FLOAT, "uOpacity")
            .blending(MaterialBuilder.BlendingMode.FADE)
            .culling(MaterialBuilder.CullingMode.NONE)
            .material(shader)
            .build(localEngine)

        check(packageData.isValid) { "Filament rejected BRAT liquid material" }

        material = Material.Builder()
            .payload(packageData.buffer, packageData.buffer.remaining())
            .build(localEngine)
    }

    private fun createSphereMesh(localEngine: Engine) {
        val vertexCount = (LATITUDE_SEGMENTS + 1) * (LONGITUDE_SEGMENTS + 1)
        val indexCount = LATITUDE_SEGMENTS * LONGITUDE_SEGMENTS * 6
        val stride = 5 * Float.SIZE_BYTES

        val vertices = ByteBuffer.allocateDirect(vertexCount * stride)
            .order(ByteOrder.nativeOrder())

        for (lat in 0..LATITUDE_SEGMENTS) {
            val v = lat.toFloat() / LATITUDE_SEGMENTS
            val theta = v * PI
            val sinTheta = sin(theta)
            val cosTheta = cos(theta)

            for (lon in 0..LONGITUDE_SEGMENTS) {
                val u = lon.toFloat() / LONGITUDE_SEGMENTS
                val phi = u * 2.0 * PI

                val x = (cos(phi) * sinTheta).toFloat()
                val y = cosTheta.toFloat()
                val z = (sin(phi) * sinTheta).toFloat()

                vertices.putFloat(x)
                vertices.putFloat(y)
                vertices.putFloat(z)
                vertices.putFloat(u)
                vertices.putFloat(v)
            }
        }
        vertices.flip()

        val indices = ByteBuffer.allocateDirect(indexCount * Short.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())

        for (lat in 0 until LATITUDE_SEGMENTS) {
            for (lon in 0 until LONGITUDE_SEGMENTS) {
                val first = lat * (LONGITUDE_SEGMENTS + 1) + lon
                val second = first + LONGITUDE_SEGMENTS + 1

                indices.putShort(first.toShort())
                indices.putShort(second.toShort())
                indices.putShort((first + 1).toShort())

                indices.putShort(second.toShort())
                indices.putShort((second + 1).toShort())
                indices.putShort((first + 1).toShort())
            }
        }
        indices.flip()

        vertexBuffer = VertexBuffer.Builder()
            .bufferCount(1)
            .vertexCount(vertexCount)
            .attribute(
                VertexBuffer.VertexAttribute.POSITION,
                0,
                VertexBuffer.AttributeType.FLOAT3,
                0,
                stride
            )
            .attribute(
                VertexBuffer.VertexAttribute.UV0,
                0,
                VertexBuffer.AttributeType.FLOAT2,
                3 * Float.SIZE_BYTES,
                stride
            )
            .build(localEngine)
        vertexBuffer!!.setBufferAt(localEngine, 0, vertices)

        indexBuffer = IndexBuffer.Builder()
            .indexCount(indexCount)
            .bufferType(IndexBuffer.Builder.IndexType.USHORT)
            .build(localEngine)
        indexBuffer!!.setBuffer(localEngine, indices)
    }

    private fun createLayeredOrb(localEngine: Engine) {
        val targetScene = scene ?: error("Scene is unavailable")
        val targetMaterial = material ?: error("Material is unavailable")
        val targetVertexBuffer = vertexBuffer ?: error("Vertex buffer is unavailable")
        val targetIndexBuffer = indexBuffer ?: error("Index buffer is unavailable")

        val scales = floatArrayOf(0.70f, 0.88f, 1.0f)
        val opacities = floatArrayOf(0.94f, 0.52f, 0.34f)

        for (layer in 0 until SPHERE_COUNT) {
            val entity = EntityManager.get().create()
            entities[layer] = entity

            val instance = targetMaterial.createInstance()
            instance.setParameter("uTime", 0.0f)
            instance.setParameter("uLayer", layer.toFloat())
            instance.setParameter("uOpacity", opacities[layer])
            instances[layer] = instance

            RenderableManager.Builder(1)
                .boundingBox(Box(-1.0f, -1.0f, -1.0f, 1.0f, 1.0f, 1.0f))
                .geometry(
                    0,
                    RenderableManager.PrimitiveType.TRIANGLES,
                    targetVertexBuffer,
                    targetIndexBuffer,
                    0,
                    LATITUDE_SEGMENTS * LONGITUDE_SEGMENTS * 6
                )
                .material(0, instance)
                .priority(layer)
                .build(localEngine, entity)

            targetScene.addEntity(entity)

            Matrix.setIdentityM(transforms[layer], 0)
            Matrix.scaleM(
                transforms[layer],
                0,
                scales[layer],
                scales[layer],
                scales[layer]
            )
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        val localEngine = engine ?: return
        try {
            swapChain?.let(localEngine::destroySwapChain)
            swapChain = localEngine.createSwapChain(holder.surface)
            statusLabel.text = "BRAT GRAPHICS LAB  •  FILAMENT 1.75.1\nP0 — SURFACE CONNECTED"
            scheduleFrame()
        } catch (error: Throwable) {
            statusLabel.text = "SURFACE ERROR\n${error.message}"
            android.util.Log.e("BRAT_FILAMENT", "Surface creation failed", error)
        }
    }

    override fun surfaceChanged(
        holder: SurfaceHolder,
        format: Int,
        width: Int,
        height: Int
    ) {
        if (width <= 0 || height <= 0) return
        filamentView?.viewport = Viewport(0, 0, width, height)
        camera?.setProjection(38.0, width.toDouble() / height.toDouble(), 0.1, 20.0, Camera.Fov.VERTICAL)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        Choreographer.getInstance().removeFrameCallback(this)
        val localEngine = engine ?: return
        swapChain?.let {
            localEngine.destroySwapChain(it)
            localEngine.flushAndWait()
            swapChain = null
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!resumed || destroyed) return

        val localRenderer = renderer
        val localView = filamentView
        val localSwapChain = swapChain

        if (localRenderer != null && localView != null && localSwapChain != null) {
            val elapsed = (frameTimeNanos - startTimeNanos) / 1_000_000_000.0f

            for (layer in 0 until SPHERE_COUNT) {
                instances[layer]?.setParameter("uTime", elapsed)
                val rotation = elapsed * (if (layer == 1) -5.0f else 3.0f) + layer * 21.0f
                Matrix.setIdentityM(transforms[layer], 0)
                Matrix.rotateM(transforms[layer], 0, rotation, 0.18f, 1.0f, 0.12f)
                val scale = when (layer) {
                    0 -> 0.70f
                    1 -> 0.88f
                    else -> 1.0f
                }
                Matrix.scaleM(transforms[layer], 0, scale, scale, scale)

                val instance = engine?.transformManager?.getInstance(entities[layer]) ?: 0
                if (instance != 0) {
                    engine?.transformManager?.setTransform(instance, transforms[layer])
                }
            }

            if (localRenderer.beginFrame(localSwapChain, frameTimeNanos)) {
                localRenderer.render(localView)
                localRenderer.endFrame()
            }
        }

        scheduleFrame()
    }

    private fun scheduleFrame() {
        if (resumed && !destroyed && swapChain != null) {
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        scheduleFrame()
    }

    override fun onPause() {
        resumed = false
        Choreographer.getInstance().removeFrameCallback(this)
        super.onPause()
    }

    override fun onDestroy() {
        destroyed = true
        resumed = false
        Choreographer.getInstance().removeFrameCallback(this)

        val localEngine = engine
        if (localEngine != null) {
            swapChain?.let {
                localEngine.destroySwapChain(it)
                localEngine.flushAndWait()
            }

            entities.forEach { entity ->
                if (entity != 0) {
                    localEngine.destroyEntity(entity)
                    EntityManager.get().destroy(entity)
                }
            }

            instances.forEach { instance ->
                if (instance != null) {
                    localEngine.destroyMaterialInstance(instance)
                }
            }

            renderer?.let(localEngine::destroyRenderer)
            vertexBuffer?.let(localEngine::destroyVertexBuffer)
            indexBuffer?.let(localEngine::destroyIndexBuffer)
            material?.let(localEngine::destroyMaterial)
            filamentView?.let(localEngine::destroyView)
            scene?.let(localEngine::destroyScene)

            if (cameraEntity != 0) {
                localEngine.destroyCameraComponent(cameraEntity)
                EntityManager.get().destroy(cameraEntity)
            }

            localEngine.destroy()
        }

        MaterialBuilder.shutdown()
        engine = null
        super.onDestroy()
    }
}
