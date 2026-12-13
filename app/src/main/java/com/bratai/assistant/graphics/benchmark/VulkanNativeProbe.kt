package com.bratai.assistant.graphics.benchmark

object VulkanNativeProbe {
    private val loadFailure: String? = runCatching {
        System.loadLibrary("brat_vulkan_probe")
    }.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message}" }

    fun inspect(): String {
        if (loadFailure != null) {
            return "{\"available\":false,\"stage\":\"loadLibrary\",\"error\":\"native Vulkan probe could not be loaded\"}"
        }
        return runCatching { nativeInspect() }.getOrElse { error ->
            "{\"available\":false,\"stage\":\"jni\",\"error\":\"${error.javaClass.simpleName}\"}"
        }
    }

    private external fun nativeInspect(): String
}
