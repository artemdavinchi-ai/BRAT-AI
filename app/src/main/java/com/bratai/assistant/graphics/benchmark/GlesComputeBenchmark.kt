package com.bratai.assistant.graphics.benchmark

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLES30
import android.opengl.GLES31
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.sin

data class GlesComputeResult(
    val available: Boolean,
    val version: String? = null,
    val renderer: String? = null,
    val vertexCount: Int,
    val repetitions: List<BenchmarkRepetition> = emptyList(),
    val validationPassed: Boolean = false,
    val validationValue: Float? = null,
    val diagnostic: String? = null
)

object GlesComputeBenchmark {
    fun run(
        vertexCount: Int = 24_513,
        warmupMillis: Long = 500,
        measurementMillis: Long = 1_000,
        repetitions: Int = 3
    ): GlesComputeResult {
        require(vertexCount > 0)
        var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        var context: EGLContext = EGL14.EGL_NO_CONTEXT
        var surface: EGLSurface = EGL14.EGL_NO_SURFACE
        var program = 0
        var buffer = 0
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            check(display != EGL14.EGL_NO_DISPLAY) { "eglGetDisplay failed" }
            val versions = IntArray(2)
            check(EGL14.eglInitialize(display, versions, 0, versions, 1)) { "eglInitialize failed" }
            val configAttrs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, 0x0040,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            check(EGL14.eglChooseConfig(display, configAttrs, 0, configs, 0, 1, count, 0) && count[0] > 0) {
                "No ES3 EGL pbuffer configuration"
            }
            val config = configs[0] ?: error("EGL config is null")
            context = EGL14.eglCreateContext(
                display, config, EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL_CONTEXT_MAJOR_VERSION_KHR, 3, EGL_CONTEXT_MINOR_VERSION_KHR, 1, EGL14.EGL_NONE), 0
            )
            if (context == EGL14.EGL_NO_CONTEXT) {
                context = EGL14.eglCreateContext(
                    display, config, EGL14.EGL_NO_CONTEXT,
                    intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0
                )
            }
            check(context != EGL14.EGL_NO_CONTEXT) { "Could not create GLES 3.1 context" }
            surface = EGL14.eglCreatePbufferSurface(
                display, config,
                intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0
            )
            check(surface != EGL14.EGL_NO_SURFACE) { "Could not create pbuffer surface" }
            check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent failed" }

            val major = IntArray(1)
            val minor = IntArray(1)
            GLES30.glGetIntegerv(GLES30.GL_MAJOR_VERSION, major, 0)
            GLES30.glGetIntegerv(GLES30.GL_MINOR_VERSION, minor, 0)
            check(major[0] > 3 || (major[0] == 3 && minor[0] >= 1)) {
                "OpenGL ES 3.1 is required; found ${major[0]}.${minor[0]}"
            }
            val version = GLES20.glGetString(GLES20.GL_VERSION)
            val renderer = GLES20.glGetString(GLES20.GL_RENDERER)

            val shader = GLES31.glCreateShader(GLES31.GL_COMPUTE_SHADER)
            check(shader != 0) { "glCreateShader returned zero" }
            // GLSL ES requires #version to be the first directive in the source.
            // Kotlin's raw multiline literal starts with a newline unless normalized.
            val shaderSource = COMPUTE_SHADER.trimIndent().trimStart()
            check(shaderSource.startsWith("#version 310 es")) {
                "Compute shader source must begin with #version 310 es"
            }
            GLES31.glShaderSource(shader, shaderSource)
            GLES31.glCompileShader(shader)
            val compileStatus = IntArray(1)
            GLES31.glGetShaderiv(shader, GLES31.GL_COMPILE_STATUS, compileStatus, 0)
            if (compileStatus[0] == 0) {
                val log = GLES31.glGetShaderInfoLog(shader)
                GLES31.glDeleteShader(shader)
                error("Compute shader compilation failed: $log")
            }
            program = GLES31.glCreateProgram()
            GLES31.glAttachShader(program, shader)
            GLES31.glLinkProgram(program)
            GLES31.glDeleteShader(shader)
            val linkStatus = IntArray(1)
            GLES31.glGetProgramiv(program, GLES31.GL_LINK_STATUS, linkStatus, 0)
            check(linkStatus[0] != 0) { "Compute program link failed: ${GLES31.glGetProgramInfoLog(program)}" }
            GLES31.glUseProgram(program)

            val initial = FloatArray(vertexCount) { index -> (index % 97) / 97.0f }
            val input = ByteBuffer.allocateDirect(vertexCount * Float.SIZE_BYTES)
                .order(ByteOrder.nativeOrder())
            initial.forEach(input::putFloat)
            input.flip()
            val buffers = IntArray(1)
            GLES31.glGenBuffers(1, buffers, 0)
            buffer = buffers[0]
            GLES31.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, buffer)
            GLES31.glBufferData(
                GLES31.GL_SHADER_STORAGE_BUFFER,
                vertexCount * Float.SIZE_BYTES,
                input,
                GLES31.GL_DYNAMIC_DRAW
            )
            GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 0, buffer)
            val countLocation = GLES31.glGetUniformLocation(program, "uCount")
            val phaseLocation = GLES31.glGetUniformLocation(program, "uPhase")
            GLES31.glUniform1i(countLocation, vertexCount)
            val groups = ceil(vertexCount / 64.0).toInt()

            val runner = BenchmarkRunner()
            val result = runner.run(
                BenchmarkConfig(
                    scenarioId = "gles31.compute.sin-transform.${vertexCount}-values.v1",
                    warmupMillis = warmupMillis,
                    measurementMillis = measurementMillis,
                    repetitions = repetitions,
                    maxSamplesPerRepetition = 20_000
                ),
                BenchmarkScenario { iteration ->
                    GLES31.glUniform1f(phaseLocation, (iteration % 1000L).toFloat() * 0.0001f)
                    GLES31.glDispatchCompute(groups, 1, 1)
                    GLES31.glMemoryBarrier(
                        GLES31.GL_SHADER_STORAGE_BARRIER_BIT or GLES31.GL_BUFFER_UPDATE_BARRIER_BIT
                    )
                    // glFinish intentionally measures dispatch-to-completion wall time,
                    // not a fabricated GPU-only timer value.
                    GLES31.glFinish()
                }
            )

            GLES31.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, buffer)
            val mapped = GLES31.glMapBufferRange(
                GLES31.GL_SHADER_STORAGE_BUFFER,
                0,
                vertexCount * Float.SIZE_BYTES,
                GLES31.GL_MAP_READ_BIT
            ) as? ByteBuffer ?: error("Could not map compute output buffer")
            mapped.order(ByteOrder.nativeOrder())
            val validationValue = mapped.getFloat(0)
            val finite = validationValue.isFinite()
            val unmapped = GLES31.glUnmapBuffer(GLES31.GL_SHADER_STORAGE_BUFFER)
            check(unmapped && finite) { "Compute output validation failed" }
            val glError = GLES31.glGetError()
            check(glError == GLES20.GL_NO_ERROR) { "GLES error 0x${glError.toString(16)}" }

            return GlesComputeResult(
                available = true,
                version = version,
                renderer = renderer,
                vertexCount = vertexCount,
                repetitions = result.repetitions,
                validationPassed = true,
                validationValue = validationValue
            )
        } catch (error: Throwable) {
            return GlesComputeResult(
                available = false,
                vertexCount = vertexCount,
                diagnostic = "${error.javaClass.simpleName}: ${error.message}"
            )
        } finally {
            if (program != 0) runCatching { GLES31.glDeleteProgram(program) }
            if (buffer != 0) runCatching { GLES31.glDeleteBuffers(1, intArrayOf(buffer), 0) }
            if (display != EGL14.EGL_NO_DISPLAY) {
                runCatching {
                    EGL14.eglMakeCurrent(
                        display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT
                    )
                }
                if (surface != EGL14.EGL_NO_SURFACE) runCatching { EGL14.eglDestroySurface(display, surface) }
                if (context != EGL14.EGL_NO_CONTEXT) runCatching { EGL14.eglDestroyContext(display, context) }
                runCatching { EGL14.eglTerminate(display) }
            }
        }
    }

    private const val EGL_CONTEXT_MAJOR_VERSION_KHR = 0x3098
    private const val EGL_CONTEXT_MINOR_VERSION_KHR = 0x30FB

    private const val COMPUTE_SHADER = """
        #version 310 es
        layout(local_size_x = 64) in;
        layout(std430, binding = 0) buffer VertexValues { float values[]; };
        uniform int uCount;
        uniform float uPhase;
        void main() {
            uint index = gl_GlobalInvocationID.x;
            if (index >= uint(uCount)) return;
            float value = values[index];
            for (int i = 0; i < 32; ++i) {
                value = sin(value * 1.001 + uPhase) * 0.999;
            }
            values[index] = value;
        }
    """
}
