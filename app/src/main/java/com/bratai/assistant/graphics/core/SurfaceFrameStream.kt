package com.bratai.assistant.graphics.core

/**
 * Backend-neutral description of the vertex attributes carried by a surface frame.
 * Offsets and stride are measured in Float elements, not bytes.
 */
enum class SurfaceVertexSemantic {
    POSITION_LOCAL,
    GEOMETRIC_NORMAL_LOCAL,
    UV0
}

data class SurfaceVertexAttribute(
    val semantic: SurfaceVertexSemantic,
    val components: Int,
    val offsetFloats: Int
) {
    init {
        require(components in 1..4)
        require(offsetFloats >= 0)
    }
}

/** Immutable vertex-buffer layout shared by every consumer of one surface frame. */
class SurfaceVertexLayout(
    val strideFloats: Int,
    attributes: List<SurfaceVertexAttribute>
) {
    val attributes: List<SurfaceVertexAttribute> =
        java.util.Collections.unmodifiableList(attributes.toList())

    init {
        require(strideFloats > 0)
        require(this.attributes.isNotEmpty())
        require(this.attributes.map { it.semantic }.toSet().size == this.attributes.size) {
            "A vertex semantic may appear only once in a layout"
        }
        this.attributes.forEach { attribute ->
            require(attribute.offsetFloats + attribute.components <= strideFloats) {
                "Vertex attribute exceeds the declared stride"
            }
        }
        require(this.attributes.any { it.semantic == SurfaceVertexSemantic.POSITION_LOCAL }) {
            "A surface vertex layout must expose local-space position"
        }
    }

    override fun equals(other: Any?): Boolean =
        other is SurfaceVertexLayout &&
            strideFloats == other.strideFloats &&
            attributes == other.attributes

    override fun hashCode(): Int = 31 * strideFloats + attributes.hashCode()
}

/** Index storage selected by the topology snapshot, independent of renderer APIs. */
enum class SurfaceIndexFormat(val maximumIndex: Long) {
    UINT16(65_535L),
    UINT32(Int.MAX_VALUE.toLong())
}

/** Small topology header repeated on every frame; it contains no mutable index array. */
data class SurfaceTopologyDescriptor(
    val vertexCount: Int,
    val indexCount: Int,
    val indexFormat: SurfaceIndexFormat
) {
    init {
        require(vertexCount > 0)
        require(indexCount > 0 && indexCount % 3 == 0) {
            "Triangle topology index count must be a positive multiple of three"
        }
    }
}

/**
 * Complete immutable index snapshot. A producer supplies it only when topologyRevision
 * changes; consumers can retain the previous snapshot for deformation-only frames.
 */
class SurfaceTopologyData(
    val vertexCount: Int,
    indices: IntArray,
    val indexFormat: SurfaceIndexFormat
) {
    private val indexData = indices.copyOf()
    val indexCount: Int
        get() = indexData.size

    init {
        require(vertexCount > 0)
        require(indexData.isNotEmpty() && indexData.size % 3 == 0) {
            "Triangle topology index count must be a positive multiple of three"
        }
        require(indexData.all { it >= 0 && it < vertexCount }) {
            "Topology contains an index outside the vertex range"
        }
        require(indexData.all { it.toLong() <= indexFormat.maximumIndex }) {
            "Topology index cannot be represented by the selected index format"
        }
    }

    fun descriptor() = SurfaceTopologyDescriptor(vertexCount, indexCount, indexFormat)

    fun copyIndices(): IntArray = indexData.copyOf()

    internal fun contentEquals(other: SurfaceTopologyData): Boolean =
        vertexCount == other.vertexCount &&
            indexFormat == other.indexFormat &&
            indexData.contentEquals(other.indexData)
}

/**
 * One immutable, coherent surface snapshot.
 *
 * frameSequence identifies this publication; geometryRevision changes when vertex
 * attributes change; topologyRevision changes when connectivity, counts, index format,
 * or vertex layout changes. topologyUpdate is present on the first frame and whenever
 * topologyRevision advances, and absent on deformation-only frames.
 */
class SurfaceFrame(
    val surfaceId: String,
    val frameSequence: Long,
    val simulationTimeSeconds: Double,
    val topologyRevision: Long,
    val geometryRevision: Long,
    val vertexLayout: SurfaceVertexLayout,
    vertexData: FloatArray,
    val topology: SurfaceTopologyDescriptor,
    val topologyUpdate: SurfaceTopologyData?
) {
    private val vertexValues = vertexData.copyOf()
    val vertexCount: Int
        get() = topology.vertexCount

    init {
        require(surfaceId.isNotBlank())
        require(frameSequence > 0L)
        require(simulationTimeSeconds.isFinite() && simulationTimeSeconds >= 0.0)
        require(topologyRevision > 0L)
        require(geometryRevision > 0L)
        require(vertexValues.size == topology.vertexCount * vertexLayout.strideFloats) {
            "Vertex data size does not match vertex count and layout stride"
        }
        require(vertexValues.all { it.isFinite() }) {
            "Surface vertex data must contain only finite values"
        }
        topologyUpdate?.let {
            require(it.descriptor() == topology) {
                "Topology payload does not match the frame topology descriptor"
            }
        }
    }

    fun copyVertexData(): FloatArray = vertexValues.copyOf()

    internal fun vertexDataEquals(other: SurfaceFrame): Boolean =
        vertexValues.contentEquals(other.vertexValues)
}

data class SurfaceFrameUpdate(
    val frame: SurfaceFrame,
    val topologyChanged: Boolean,
    val geometryChanged: Boolean
)

/**
 * Validates and retains a single surface's ordered frame stream.
 *
 * It rejects mixed/stale revisions instead of trying to repair them. Consumers receive
 * a coherent frame plus explicit change flags and decide when renderer resources can be
 * replaced at a safe frame boundary.
 */
class SurfaceFrameStream {
    private val lock = Any()
    private var latest: SurfaceFrame? = null

    fun currentFrame(): SurfaceFrame? = synchronized(lock) { latest }

    fun publish(frame: SurfaceFrame): SurfaceFrameUpdate = synchronized(lock) {
        val previous = latest
        if (previous == null) {
            require(frame.topologyUpdate != null) {
                "The first surface frame must include a complete topology snapshot"
            }
            latest = frame
            return@synchronized SurfaceFrameUpdate(
                frame = frame,
                topologyChanged = true,
                geometryChanged = true
            )
        }

        require(frame.surfaceId == previous.surfaceId) {
            "A SurfaceFrameStream cannot change its surface identity"
        }
        require(frame.frameSequence > previous.frameSequence) {
            "Frame sequence must increase monotonically"
        }
        require(frame.simulationTimeSeconds >= previous.simulationTimeSeconds) {
            "Simulation time cannot move backwards within a surface stream"
        }
        require(frame.topologyRevision >= previous.topologyRevision) {
            "Topology revision cannot move backwards"
        }
        require(frame.geometryRevision >= previous.geometryRevision) {
            "Geometry revision cannot move backwards"
        }

        val topologyChanged = frame.topologyRevision > previous.topologyRevision
        val geometryChanged = frame.geometryRevision > previous.geometryRevision

        if (topologyChanged) {
            require(geometryChanged) {
                "A topology change must also advance the geometry revision"
            }
            require(frame.topologyUpdate != null) {
                "A topology revision change must include a complete topology snapshot"
            }
        } else {
            require(frame.topologyUpdate == null) {
                "A deformation-only frame must not resend topology data"
            }
            require(frame.topology == previous.topology) {
                "Topology metadata changed without advancing topology revision"
            }
            require(frame.vertexLayout == previous.vertexLayout) {
                "Vertex attribute layout changed without advancing topology revision"
            }
            require(frame.vertexCount == previous.vertexCount) {
                "Vertex count changed without advancing topology revision"
            }
        }

        if (!geometryChanged) {
            require(frame.vertexDataEquals(previous)) {
                "Vertex data changed without advancing geometry revision"
            }
        }

        latest = frame
        SurfaceFrameUpdate(frame, topologyChanged, geometryChanged)
    }
}
