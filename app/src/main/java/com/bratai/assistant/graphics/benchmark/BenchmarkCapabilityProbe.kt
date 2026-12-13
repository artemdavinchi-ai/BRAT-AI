package com.bratai.assistant.graphics.benchmark

import android.content.Context
import android.content.pm.PackageManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLES30
import android.os.Build
import android.os.PowerManager

data class GlesCapability(
    val available: Boolean,
    val version: String? = null,
    val major: Int? = null,
    val minor: Int? = null,
    val vendor: String? = null,
    val renderer: String? = null,
    val supportsComputeShaders: Boolean = false,
    val extensions: List<String> = emptyList(),
    val error: String? = null
)

data class VulkanCapability(
    val featurePresent: Boolean,
    val hardwareLevel: Int?,
    val encodedVersion: Int?,
    val decodedVersion: String?,
    val computeFeaturePresent: Boolean,
    val computeFeatureLevel: Int?,
    val supportsCompute: Boolean,
    val note: String
)

data class DeviceThermalSnapshot(
    val status: Int?,
    val statusLabel: String,
    val sdkInt: Int
)

data class BenchmarkDeviceCapabilities(
    val manufacturer: String,
    val model: String,
    val device: String,
    val androidRelease: String,
    val sdkInt: Int,
    val supportedAbis: List<String>,
    val gles: GlesCapability,
    val vulkan: VulkanCapability,
    val thermal: DeviceThermalSnapshot
)

object BenchmarkCapabilityProbe {
    fun inspect(context: Context): BenchmarkDeviceCapabilities {
        val appContext = context.applicationContext
        val features = appContext.packageManager.systemAvailableFeatures
            .filterNotNull()
        val vulkanLevel = features.firstOrNull {
            it.name == PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL
        }?.version
        val vulkanVersion = features.firstOrNull {
            it.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION
        }?.version
        val vulkanCompute = features.firstOrNull {
            it.name == PackageManager.FEATURE_VULKAN_HARDWARE_COMPUTE
        }?.version
        val thermal = thermalSnapshot(appContext)

        return BenchmarkDeviceCapabilities(
            manufacturer = Build.MANUFACTURER.orEmpty(),
            model = Build.MODEL.orEmpty(),
            device = Build.DEVICE.orEmpty(),
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
            gles = inspectGles(),
            vulkan = VulkanCapability(
                featurePresent = vulkanVersion != null,
                hardwareLevel = vulkanLevel,
                encodedVersion = vulkanVersion,
                decodedVersion = vulkanVersion?.let(::decodeVulkanVersion),
                computeFeaturePresent = vulkanCompute != null,
                computeFeatureLevel = vulkanCompute,
                supportsCompute = vulkanVersion != null,
                note = if (vulkanVersion != null) {
                    "Vulkan hardware/version is declared by Android; compute is part of the Vulkan baseline. The optional compute feature level is separate, and physical-device queues/limits are not queried."
                } else {
                    "Vulkan hardware feature was not declared by PackageManager."
                }
            ),
            thermal = thermal
        )
    }

    private fun inspectGles(): GlesCapability {
        var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        var context: EGLContext = EGL14.EGL_NO_CONTEXT
        var surface: EGLSurface = EGL14.EGL_NO_SURFACE
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            check(display != EGL14.EGL_NO_DISPLAY) { "eglGetDisplay failed: 0x${EGL14.eglGetError().toString(16)}" }
            val versions = IntArray(2)
            check(EGL14.eglInitialize(display, versions, 0, versions, 1)) {
                "eglInitialize failed: 0x${EGL14.eglGetError().toString(16)}"
            }

            val configAttributes = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val configCount = IntArray(1)
            check(EGL14.eglChooseConfig(
                display, configAttributes, 0, configs, 0, configs.size, configCount, 0
            ) && configCount[0] > 0) {
                "No EGL ES3 pbuffer config: 0x${EGL14.eglGetError().toString(16)}"
            }
            val config = configs[0] ?: error("EGL returned a null config")
            val contextCandidates = arrayOf(
                intArrayOf(EGL_CONTEXT_MAJOR_VERSION_KHR, 3, EGL_CONTEXT_MINOR_VERSION_KHR, 2, EGL14.EGL_NONE),
                intArrayOf(EGL_CONTEXT_MAJOR_VERSION_KHR, 3, EGL_CONTEXT_MINOR_VERSION_KHR, 1, EGL14.EGL_NONE),
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
            )
            for (attributes in contextCandidates) {
                context = EGL14.eglCreateContext(
                    display, config, EGL14.EGL_NO_CONTEXT, attributes, 0
                )
                if (context != EGL14.EGL_NO_CONTEXT) break
            }
            check(context != EGL14.EGL_NO_CONTEXT) {
                "eglCreateContext ES3 failed: 0x${EGL14.eglGetError().toString(16)}"
            }
            surface = EGL14.eglCreatePbufferSurface(
                display, config,
                intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE),
                0
            )
            check(surface != EGL14.EGL_NO_SURFACE) {
                "eglCreatePbufferSurface failed: 0x${EGL14.eglGetError().toString(16)}"
            }
            check(EGL14.eglMakeCurrent(display, surface, surface, context)) {
                "eglMakeCurrent failed: 0x${EGL14.eglGetError().toString(16)}"
            }

            val majorValue = IntArray(1)
            val minorValue = IntArray(1)
            GLES30.glGetIntegerv(GLES30.GL_MAJOR_VERSION, majorValue, 0)
            GLES30.glGetIntegerv(GLES30.GL_MINOR_VERSION, minorValue, 0)
            val major = majorValue[0]
            val minor = minorValue[0]
            val extensions = GLES20.glGetString(GLES20.GL_EXTENSIONS)
                ?.split(' ')
                ?.filter(String::isNotBlank)
                .orEmpty()
            val version = GLES20.glGetString(GLES20.GL_VERSION)
            return GlesCapability(
                available = major >= 3,
                version = version,
                major = major,
                minor = minor,
                vendor = GLES20.glGetString(GLES20.GL_VENDOR),
                renderer = GLES20.glGetString(GLES20.GL_RENDERER),
                supportsComputeShaders = major > 3 || (major == 3 && minor >= 1),
                extensions = extensions.sorted()
            )
        } catch (error: Throwable) {
            return GlesCapability(
                available = false,
                error = "${error.javaClass.simpleName}: ${error.message}"
            )
        } finally {
            if (display != EGL14.EGL_NO_DISPLAY) {
                runCatching {
                    EGL14.eglMakeCurrent(
                        display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT
                    )
                }
                if (surface != EGL14.EGL_NO_SURFACE) runCatching {
                    EGL14.eglDestroySurface(display, surface)
                }
                if (context != EGL14.EGL_NO_CONTEXT) runCatching {
                    EGL14.eglDestroyContext(display, context)
                }
                runCatching { EGL14.eglTerminate(display) }
            }
        }
    }

    private fun thermalSnapshot(context: Context): DeviceThermalSnapshot {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return DeviceThermalSnapshot(null, "unavailable", Build.VERSION.SDK_INT)
        }
        val manager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return DeviceThermalSnapshot(null, "unavailable", Build.VERSION.SDK_INT)
        val status = manager.currentThermalStatus
        val label = when (status) {
            PowerManager.THERMAL_STATUS_NONE -> "none"
            PowerManager.THERMAL_STATUS_LIGHT -> "light"
            PowerManager.THERMAL_STATUS_MODERATE -> "moderate"
            PowerManager.THERMAL_STATUS_SEVERE -> "severe"
            PowerManager.THERMAL_STATUS_CRITICAL -> "critical"
            PowerManager.THERMAL_STATUS_EMERGENCY -> "emergency"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "shutdown"
            else -> "unknown"
        }
        return DeviceThermalSnapshot(status, label, Build.VERSION.SDK_INT)
    }

    private fun decodeVulkanVersion(version: Int): String {
        val major = version ushr 22
        val minor = (version ushr 12) and 0x3ff
        val patch = version and 0xfff
        return "$major.$minor.$patch"
    }

    private const val EGL_OPENGL_ES3_BIT_KHR = 0x0040
    private const val EGL_CONTEXT_MAJOR_VERSION_KHR = 0x3098
    private const val EGL_CONTEXT_MINOR_VERSION_KHR = 0x30FB
}
