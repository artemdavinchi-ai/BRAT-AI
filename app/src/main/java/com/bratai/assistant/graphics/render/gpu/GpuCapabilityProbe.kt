package com.bratai.assistant.graphics.render.gpu

import android.content.pm.PackageManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLES31
import android.os.Build

/**
 * Runs an isolated off-screen GLES probe. It does not touch Filament's EGL context
 * or allocate resources used by the live renderer.
 */
data class GpuCapabilityReport(
    val device: String,
    val glVendor: String?,
    val glRenderer: String?,
    val glVersion: String?,
    val computeShaderCompiledAndDispatched: Boolean,
    val maxComputeInvocations: Int?,
    val maxShaderStorageBindings: Int?,
    val vulkanHardwareLevel: Int?,
    val vulkanApiVersion: String?,
    val vulkanComputeFeature: Boolean,
    val error: String? = null
) {
    fun compactText(): String {
        val gpu = glRenderer ?: glVendor ?: "GPU unknown"
        val compute = if (computeShaderCompiledAndDispatched) "GLES compute OK" else "GLES compute unavailable"
        val vk = vulkanApiVersion?.let { "Vulkan $it" } ?: "Vulkan unavailable"
        val level = vulkanHardwareLevel?.let { " L$it" } ?: ""
        val vkCompute = if (vulkanComputeFeature) "compute" else "no-compute-feature"
        return "$gpu • GLES ${glVersion ?: "?"} • $compute • $vk$level $vkCompute"
    }
    fun displayText(): String {
        val gpu = glRenderer ?: glVendor ?: "GPU unknown"
        val compute = if (computeShaderCompiledAndDispatched) "GLES compute OK" else "GLES compute unavailable"
        val vk = vulkanApiVersion?.let { "Vulkan $it" } ?: "Vulkan unavailable"
        val vkCompute = if (vulkanComputeFeature) "compute feature" else "base feature only"
        val limits = buildList {
            maxComputeInvocations?.let { add("WG invocations $it") }
            maxShaderStorageBindings?.let { add("SSBO bindings $it") }
        }.joinToString(" • ")
        return buildString {
            appendLine(device)
            appendLine(gpu)
            appendLine("GLES: ${glVersion ?: "unavailable"} • $compute")
            appendLine("$vk • $vkCompute")
            if (limits.isNotEmpty()) appendLine(limits)
            error?.let { appendLine("Probe: $it") }
        }.trim()
    }
}

object GpuCapabilityProbe {
    private const val EGL_OPENGL_ES3_BIT_KHR = 0x0040

    fun run(packageManager: PackageManager): GpuCapabilityReport {
        val features = packageManager.systemAvailableFeatures.associateBy { it.name }
        val vkLevel = features[PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL]?.version
        val vkVersionValue = features[PackageManager.FEATURE_VULKAN_HARDWARE_VERSION]?.version
        val vkVersion = vkVersionValue?.let(::decodeVulkanVersion)
        val vkCompute = features.containsKey(PackageManager.FEATURE_VULKAN_HARDWARE_COMPUTE)

        val gl = runCatching { probeGles() }.getOrElse { failure ->
            GlesResult(error = "${failure.javaClass.simpleName}: ${failure.message}")
        }
        return GpuCapabilityReport(
            device = "${Build.MANUFACTURER} ${Build.MODEL}",
            glVendor = gl.vendor,
            glRenderer = gl.renderer,
            glVersion = gl.version,
            computeShaderCompiledAndDispatched = gl.computeOk,
            maxComputeInvocations = gl.maxComputeInvocations,
            maxShaderStorageBindings = gl.maxShaderStorageBindings,
            vulkanHardwareLevel = vkLevel,
            vulkanApiVersion = vkVersion,
            vulkanComputeFeature = vkCompute,
            error = gl.error
        )
    }

    private data class GlesResult(
        val vendor: String? = null,
        val renderer: String? = null,
        val version: String? = null,
        val computeOk: Boolean = false,
        val maxComputeInvocations: Int? = null,
        val maxShaderStorageBindings: Int? = null,
        val error: String? = null
    )

    private fun probeGles(): GlesResult {
        var display: EGLDisplay? = null
        var surface: EGLSurface? = null
        var context: android.opengl.EGLContext? = null
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            check(display != EGL14.EGL_NO_DISPLAY) { "eglGetDisplay failed: 0x${EGL14.eglGetError().toString(16)}" }

            val eglVersions = IntArray(2)
            check(EGL14.eglInitialize(display, eglVersions, 0, eglVersions, 1)) {
                "eglInitialize failed: 0x${EGL14.eglGetError().toString(16)}"
            }

            val configAttributes = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val configCount = IntArray(1)
            check(EGL14.eglChooseConfig(display, configAttributes, 0, configs, 0, 1, configCount, 0) &&
                configCount[0] > 0) {
                "No GLES 3 EGL config: 0x${EGL14.eglGetError().toString(16)}"
            }
            val config = checkNotNull(configs[0])
            val contextAttributes = intArrayOf(
                EGL14.EGL_CONTEXT_CLIENT_VERSION, 3,
                EGL14.EGL_NONE
            )
            context = EGL14.eglCreateContext(
                display, config, EGL14.EGL_NO_CONTEXT, contextAttributes, 0
            )
            check(context != EGL14.EGL_NO_CONTEXT) {
                "eglCreateContext failed: 0x${EGL14.eglGetError().toString(16)}"
            }

            val surfaceAttributes = intArrayOf(
                EGL14.EGL_WIDTH, 1,
                EGL14.EGL_HEIGHT, 1,
                EGL14.EGL_NONE
            )
            surface = EGL14.eglCreatePbufferSurface(display, config, surfaceAttributes, 0)
            check(surface != EGL14.EGL_NO_SURFACE) {
                "eglCreatePbufferSurface failed: 0x${EGL14.eglGetError().toString(16)}"
            }
            check(EGL14.eglMakeCurrent(display, surface, surface, context)) {
                "eglMakeCurrent failed: 0x${EGL14.eglGetError().toString(16)}"
            }

            val vendor = GLES20.glGetString(GLES20.GL_VENDOR)
            val renderer = GLES20.glGetString(GLES20.GL_RENDERER)
            val version = GLES20.glGetString(GLES20.GL_VERSION)
            val parsed = Regex("(?:OpenGL ES )?(\\d+)\\.(\\d+)")
                .find(version.orEmpty())
            val major = parsed?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val minor = parsed?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
            val supportsCompute = major > 3 || (major == 3 && minor >= 1)
            if (!supportsCompute) {
                return GlesResult(
                    vendor = vendor,
                    renderer = renderer,
                    version = version,
                    error = "Driver does not expose OpenGL ES 3.1"
                )
            }

            val invocations = intArrayOf(0)
            val ssboBindings = intArrayOf(0)
            GLES31.glGetIntegerv(GLES31.GL_MAX_COMPUTE_WORK_GROUP_INVOCATIONS, invocations, 0)
            GLES31.glGetIntegerv(GLES31.GL_MAX_SHADER_STORAGE_BUFFER_BINDINGS, ssboBindings, 0)

            val shaderSource = """
                #version 310 es
                layout(local_size_x = 1, local_size_y = 1, local_size_z = 1) in;
                void main() { }
            """.trimIndent()
            val shader = GLES31.glCreateShader(GLES31.GL_COMPUTE_SHADER)
            check(shader != 0) { "glCreateShader returned 0" }
            GLES31.glShaderSource(shader, shaderSource)
            GLES31.glCompileShader(shader)
            val compileStatus = IntArray(1)
            GLES31.glGetShaderiv(shader, GLES31.GL_COMPILE_STATUS, compileStatus, 0)
            if (compileStatus[0] == 0) {
                val log = GLES31.glGetShaderInfoLog(shader)
                GLES31.glDeleteShader(shader)
                error("Compute shader compilation failed: $log")
            }

            val program = GLES31.glCreateProgram()
            check(program != 0) { "glCreateProgram returned 0" }
            GLES31.glAttachShader(program, shader)
            GLES31.glLinkProgram(program)
            val linkStatus = IntArray(1)
            GLES31.glGetProgramiv(program, GLES31.GL_LINK_STATUS, linkStatus, 0)
            if (linkStatus[0] == 0) {
                val log = GLES31.glGetProgramInfoLog(program)
                GLES31.glDeleteProgram(program)
                GLES31.glDeleteShader(shader)
                error("Compute program link failed: $log")
            }

            GLES31.glUseProgram(program)
            GLES31.glDispatchCompute(1, 1, 1)
            GLES31.glMemoryBarrier(GLES31.GL_ALL_BARRIER_BITS)
            GLES31.glFinish()
            val glError = GLES20.glGetError()
            GLES31.glUseProgram(0)
            GLES31.glDeleteProgram(program)
            GLES31.glDeleteShader(shader)
            check(glError == GLES20.GL_NO_ERROR) {
                "Compute dispatch produced GL error 0x${glError.toString(16)}"
            }

            return GlesResult(
                vendor = vendor,
                renderer = renderer,
                version = version,
                computeOk = true,
                maxComputeInvocations = invocations[0],
                maxShaderStorageBindings = ssboBindings[0]
            )
        } finally {
            if (display != null && display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(
                    display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT
                )
                if (surface != null && surface != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(display, surface)
                }
                if (context != null && context != EGL14.EGL_NO_CONTEXT) {
                    EGL14.eglDestroyContext(display, context)
                }
                EGL14.eglTerminate(display)
            }
            EGL14.eglReleaseThread()
        }
    }

    private fun decodeVulkanVersion(value: Int): String {
        val major = value ushr 22
        val minor = (value ushr 12) and 0x3ff
        val patch = value and 0xfff
        return "$major.$minor.$patch"
    }
}
