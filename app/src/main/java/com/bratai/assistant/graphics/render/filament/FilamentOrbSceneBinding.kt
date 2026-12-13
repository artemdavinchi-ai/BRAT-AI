package com.bratai.assistant.graphics.render.filament

import com.bratai.assistant.graphics.core.GraphicsFramePacket
import com.bratai.assistant.graphics.core.IndexedOrbMesh
import com.bratai.assistant.graphics.core.OrganicOrbMeshGenerator
import com.bratai.assistant.graphics.core.ResolvedSceneObject
import com.bratai.assistant.graphics.core.SceneObjectId
import com.bratai.assistant.graphics.core.SurfaceGeometrySnapshot
import com.bratai.assistant.graphics.core.SurfaceContact
import com.google.android.filament.Box
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.IndexBuffer
import com.google.android.filament.Material
import com.google.android.filament.RenderableManager
import com.google.android.filament.Scene
import com.google.android.filament.VertexBuffer
import com.google.android.filament.filamat.MaterialBuilder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicLong

/**
 * Bridges BRAT's backend-neutral indexed organic mesh into Filament renderables.
 * Engine and Scene are borrowed; all calls are serialized on the renderer thread.
 *
 * P1 supports a shared static organic mesh, per-object transforms/visibility and
 * a time-driven baseline material. Dynamic vertex deformation and final optics
 * remain separate follow-up milestones.
 */
internal class FilamentOrbSceneBinding(
    private val engine: Engine,
    private val scene: Scene
) : AutoCloseable {

    private data class BoundOrb(
        val entity: Int,
        val materialInstance: com.google.android.filament.MaterialInstance,
        var attached: Boolean
    )

    private var material: Material? = null
    private var vertexBuffer: VertexBuffer? = null
    private var indexBuffer: IndexBuffer? = null
    private var boundMesh: IndexedOrbMesh? = null
    private var lastGeometryParameters: com.bratai.assistant.graphics.core.OrbGeometryParameters? = null
    private var lastSurfaceContact: SurfaceContact? = null
    private var lastGeometryUpdateSeconds = Double.NEGATIVE_INFINITY
    private val geometryExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "BRAT-Geometry").apply { isDaemon = true }
    }
    private val geometryTaskRunning = AtomicBoolean(false)
    private val completedGeometry = AtomicReference<CompletedGeometry?>(null)
    private val surfaceGeometryRevision = AtomicLong(0L)
    private val publishedSurfaceGeometry = AtomicReference<SurfaceGeometrySnapshot?>(null)

    val currentSurfaceGeometry: SurfaceGeometrySnapshot?
        get() = publishedSurfaceGeometry.get()
    private var reusableVertexBytes: ByteBuffer? = null
    private val orbs = LinkedHashMap<SceneObjectId, BoundOrb>()

    private data class CompletedGeometry(
        val mesh: IndexedOrbMesh,
        val elapsedSeconds: Double,
        val parameters: com.bratai.assistant.graphics.core.OrbGeometryParameters,
        val surfaceContact: SurfaceContact?
    )

    private companion object {
        // Keep scene rendering at display cadence while updating CPU-deformed vertices
        // at a measured, conservative 24 Hz until a GPU deformation path is profiled.
        const val GEOMETRY_UPDATE_INTERVAL_SECONDS = 1.0 / 24.0
        const val MESH_LATITUDE_SEGMENTS = 128
        const val MESH_LONGITUDE_SEGMENTS = 192
    }
    private var closed = false

    fun synchronize(frame: GraphicsFramePacket) {
        check(!closed) { "Orb scene binding is closed" }
        val visibleOrbs = frame.objects.filter { it.visible && it.orbParameters != null }

        if (visibleOrbs.isNotEmpty()) {
            val geometry = visibleOrbs.first().orbParameters!!.geometry
            val surfaceContact = visibleOrbs.first().surfaceContact
            if (boundMesh == null) {
                // Initial topology and first surface are prepared synchronously once.
                val mesh = generateMesh(
                    frame.time.elapsedSeconds, geometry, calculateNormals = false,
                    surfaceContact = surfaceContact
                )
                createSharedResources(mesh)
                boundMesh = mesh
                publishSurfaceGeometry(mesh, frame.time.elapsedSeconds)
                lastGeometryParameters = geometry
                lastSurfaceContact = surfaceContact
                lastGeometryUpdateSeconds = frame.time.elapsedSeconds
            } else {
                // Consume only complete worker snapshots. Camera movement never
                // enters the geometry evaluator and never waits for a mesh calculation.
                uploadCompletedGeometry()
                val parametersChanged = geometry != lastGeometryParameters
                val contactChanged = surfaceContact != lastSurfaceContact
                val intervalElapsed =
                    frame.time.elapsedSeconds - lastGeometryUpdateSeconds >= GEOMETRY_UPDATE_INTERVAL_SECONDS
                if ((parametersChanged || contactChanged || intervalElapsed) &&
                    geometryTaskRunning.compareAndSet(false, true)
                ) {
                    scheduleGeometryUpdate(frame.time.elapsedSeconds, geometry, surfaceContact)
                }
            }
        }

        val activeIds = visibleOrbs.mapTo(HashSet()) { it.id }
        val iterator = orbs.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key !in activeIds) {
                if (entry.value.attached) scene.removeEntity(entry.value.entity)
                engine.destroyEntity(entry.value.entity)
                EntityManager.get().destroy(entry.value.entity)
                engine.destroyMaterialInstance(entry.value.materialInstance)
                iterator.remove()
            }
        }

        visibleOrbs.forEach { resolved ->
            val bound = orbs[resolved.id] ?: createOrb(resolved).also {
                orbs[resolved.id] = it
            }
            if (!bound.attached) {
                scene.addEntity(bound.entity)
                bound.attached = true
            }
            val transformInstance = engine.transformManager.getInstance(bound.entity)
            check(transformInstance != 0) { "Filament transform component is unavailable" }
            val matrix = FloatArray(16) { index ->
                resolved.worldTransform[index % 4, index / 4]
            }
            engine.transformManager.setTransform(transformInstance, matrix)
            bound.materialInstance.setParameter("uTime", frame.time.elapsedSeconds.toFloat())
            val contact = resolved.surfaceContact
            val contactStrength = contact?.strengthAt(frame.time.elapsedSeconds) ?: 0f
            val contactWorldPosition = contact?.let { resolved.worldTransform.transformPoint(it.localPosition) }
            if (contactWorldPosition != null) {
                bound.materialInstance.setParameter(
                    "uContactPosition",
                    contactWorldPosition.x, contactWorldPosition.y, contactWorldPosition.z
                )
                bound.materialInstance.setParameter("uContactRadius", contact.radius)
            } else {
                bound.materialInstance.setParameter("uContactPosition", 0f, 0f, 0f)
                bound.materialInstance.setParameter("uContactRadius", 0.24f)
            }
            bound.materialInstance.setParameter("uContactStrength", contactStrength)
        }
    }

    private fun generateMesh(
        elapsedSeconds: Double,
        geometry: com.bratai.assistant.graphics.core.OrbGeometryParameters,
        calculateNormals: Boolean,
        surfaceContact: SurfaceContact? = null
    ): IndexedOrbMesh = OrganicOrbMeshGenerator.generate(
        latitudeSegments = MESH_LATITUDE_SEGMENTS,
        longitudeSegments = MESH_LONGITUDE_SEGMENTS,
        elapsedSeconds = elapsedSeconds,
        parameters = geometry,
        calculateNormals = calculateNormals,
        surfaceContact = surfaceContact
    )

    /** CPU geometry is sampled on a dedicated worker; GPU upload stays on renderer thread. */
    private fun scheduleGeometryUpdate(
        elapsedSeconds: Double,
        geometry: com.bratai.assistant.graphics.core.OrbGeometryParameters,
        surfaceContact: SurfaceContact?
    ) {
        try {
            geometryExecutor.execute {
                try {
                    val mesh = generateMesh(
                        elapsedSeconds, geometry, calculateNormals = false,
                        surfaceContact = surfaceContact
                    )
                    completedGeometry.set(
                        CompletedGeometry(
                            mesh = mesh,
                            elapsedSeconds = elapsedSeconds,
                            parameters = geometry,
                            surfaceContact = surfaceContact
                        )
                    )
                } finally {
                    geometryTaskRunning.set(false)
                }
            }
        } catch (error: RuntimeException) {
            geometryTaskRunning.set(false)
            android.util.Log.e("BRAT_GEOMETRY", "Could not schedule geometry update", error)
        }
    }

    /** Must be called on the Filament renderer thread at a frame boundary. */
    private fun uploadCompletedGeometry() {
        val completed = completedGeometry.getAndSet(null) ?: return
        val vertices = completed.mesh.copyInterleavedVertices()
        val bytes = reusableVertexBytes ?: ByteBuffer.allocateDirect(
            vertices.size * Float.SIZE_BYTES
        ).order(ByteOrder.nativeOrder()).also { reusableVertexBytes = it }
        bytes.clear()
        vertices.forEach(bytes::putFloat)
        bytes.flip()
        val localVertexBuffer = vertexBuffer ?: error("Orb vertex buffer is unavailable")
        localVertexBuffer.setBufferAt(engine, 0, bytes)
        publishSurfaceGeometry(completed.mesh, completed.elapsedSeconds)
        lastGeometryParameters = completed.parameters
        lastSurfaceContact = completed.surfaceContact
        lastGeometryUpdateSeconds = completed.elapsedSeconds
    }

    private fun publishSurfaceGeometry(mesh: IndexedOrbMesh, elapsedSeconds: Double) {
        val revision = surfaceGeometryRevision.incrementAndGet()
        publishedSurfaceGeometry.set(
            SurfaceGeometrySnapshot.fromMesh(mesh, revision, elapsedSeconds)
        )
    }

    private fun createSharedResources(mesh: IndexedOrbMesh) {
        require(mesh.vertexCount <= 65_535) {
            "Filament USHORT index path supports at most 65,535 vertices"
        }
        val vertices = mesh.copyInterleavedVertices()
        val indices = mesh.copyIndices()
        require(indices.all { it in 0 until mesh.vertexCount }) {
            "Orb mesh contains an out-of-range index"
        }
        require(indices.all { it <= 65_535 }) {
            "Orb mesh index exceeds the Filament USHORT range"
        }

        val stride = IndexedOrbMesh.FLOATS_PER_VERTEX * Float.SIZE_BYTES
        val vertexBytes = ByteBuffer.allocateDirect(vertices.size * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
        vertices.forEach(vertexBytes::putFloat)
        vertexBytes.flip()

        val indexBytes = ByteBuffer.allocateDirect(indices.size * Short.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
        indices.forEach { indexBytes.putShort(it.toShort()) }
        indexBytes.flip()

        val localVertexBuffer = VertexBuffer.Builder()
            .bufferCount(1)
            .vertexCount(mesh.vertexCount)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0,
                VertexBuffer.AttributeType.FLOAT3, 0, stride)
            .attribute(VertexBuffer.VertexAttribute.UV0, 0,
                VertexBuffer.AttributeType.FLOAT2, 6 * Float.SIZE_BYTES, stride)
            .build(engine)
        localVertexBuffer.setBufferAt(engine, 0, vertexBytes)

        val localIndexBuffer = IndexBuffer.Builder()
            .indexCount(mesh.indexCount)
            .bufferType(IndexBuffer.Builder.IndexType.USHORT)
            .build(engine)
        localIndexBuffer.setBuffer(engine, indexBytes)

        val localMaterial = createMaterial()
        vertexBuffer = localVertexBuffer
        indexBuffer = localIndexBuffer
        material = localMaterial
    }

    private fun createMaterial(): Material {
        val shader = """
            void material(inout MaterialInputs material) {
                prepareMaterial(material);
                float2 uv = getUV0();
                float t = materialParams.uTime;
                float flowA = sin(uv.x * 18.8496 + t * 0.24);
                float flowB = sin(uv.y * 12.5664 - t * 0.17);
                float ridge = pow(clamp(0.52 + 0.24 * flowA + 0.18 * flowB, 0.0, 1.0), 3.0);
                float3 deep = float3(0.012, 0.035, 0.105);
                float3 blue = float3(0.025, 0.22, 0.42);
                float3 cyan = float3(0.08, 0.72, 0.84);
                float3 color = mix(deep, blue, ridge);
                color = mix(color, cyan, smoothstep(0.62, 0.94, ridge));
                float3 worldPosition = getWorldPosition();
                float contactDistance = distance(worldPosition, materialParams.uContactPosition);
                float contactMask = (1.0 - smoothstep(
                    materialParams.uContactRadius * 0.18,
                    materialParams.uContactRadius,
                    contactDistance
                )) * materialParams.uContactStrength;
                color = mix(color, float3(0.20, 0.92, 1.0), clamp(contactMask * 0.72, 0.0, 1.0));
                material.baseColor = float4(color, 1.0);
                material.emissive = float4(color * (0.035 + ridge * 0.12), 1.0);
            }
        """.trimIndent()

        val packageData = MaterialBuilder()
            .name("BRAT_Organic_Mesh_Base")
            .shading(MaterialBuilder.Shading.UNLIT)
            .platform(MaterialBuilder.Platform.MOBILE)
            .targetApi(MaterialBuilder.TargetApi.ALL)
            .require(MaterialBuilder.VertexAttribute.POSITION)
            .require(MaterialBuilder.VertexAttribute.UV0)
            .uniformParameter(MaterialBuilder.UniformType.FLOAT, "uTime")
            .uniformParameter(MaterialBuilder.UniformType.FLOAT3, "uContactPosition")
            .uniformParameter(MaterialBuilder.UniformType.FLOAT, "uContactRadius")
            .uniformParameter(MaterialBuilder.UniformType.FLOAT, "uContactStrength")
            .culling(MaterialBuilder.CullingMode.NONE)
            .material(shader)
            .build(engine)

        check(packageData.isValid) { "Filament rejected BRAT organic mesh material" }
        return Material.Builder()
            .payload(packageData.buffer, packageData.buffer.remaining())
            .build(engine)
    }

    private fun createOrb(resolved: ResolvedSceneObject): BoundOrb {
        val localMaterial = material ?: error("Orb material has not been created")
        val localVertexBuffer = vertexBuffer ?: error("Orb vertex buffer is unavailable")
        val localIndexBuffer = indexBuffer ?: error("Orb index buffer is unavailable")
        val mesh = boundMesh ?: error("Orb mesh is unavailable")
        val entity = EntityManager.get().create()
        val instance = localMaterial.createInstance()
        instance.setParameter("uTime", 0.0f)
        try {
            RenderableManager.Builder(1)
                .boundingBox(Box(-1.2f, -1.2f, -1.2f, 1.2f, 1.2f, 1.2f))
                .geometry(0, RenderableManager.PrimitiveType.TRIANGLES,
                    localVertexBuffer, localIndexBuffer, 0, mesh.indexCount)
                .material(0, instance)
                .priority(resolved.renderOrder.coerceIn(0, 7))
                .build(engine, entity)
            return BoundOrb(entity, instance, attached = false)
        } catch (error: Throwable) {
            engine.destroyMaterialInstance(instance)
            EntityManager.get().destroy(entity)
            throw error
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        orbs.values.forEach { bound ->
            if (bound.attached) scene.removeEntity(bound.entity)
            engine.destroyEntity(bound.entity)
            EntityManager.get().destroy(bound.entity)
            engine.destroyMaterialInstance(bound.materialInstance)
        }
        orbs.clear()
        geometryExecutor.shutdownNow()
        completedGeometry.set(null)
        publishedSurfaceGeometry.set(null)
        reusableVertexBytes = null
        vertexBuffer?.let(engine::destroyVertexBuffer)
        indexBuffer?.let(engine::destroyIndexBuffer)
        material?.let(engine::destroyMaterial)
        vertexBuffer = null
        indexBuffer = null
        material = null
        boundMesh = null
        lastGeometryParameters = null
        lastSurfaceContact = null
        lastGeometryUpdateSeconds = Double.NEGATIVE_INFINITY
    }
}
