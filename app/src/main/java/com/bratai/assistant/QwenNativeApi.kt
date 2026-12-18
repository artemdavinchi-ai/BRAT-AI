package com.bratai.assistant

/**
 * Narrow boundary around the native qwentts.cpp C ABI.
 * Kept injectable so runtime behavior can be tested without loading GGUFs.
 */
internal interface QwenNativeApi {
    fun initialize(talkerPath: String, codecPath: String): Long
    fun modelType(handle: Long): String
    fun languages(handle: Long): List<String>
    fun speakers(handle: Long): List<String>
    fun synthesize(
        handle: Long,
        text: String,
        language: String,
        speaker: String,
        instruction: String?,
        sampling: QwenSamplingParameters,
        maxDurationMs: Long = 0L
    ): FloatArray
    fun cancel(handle: Long)
    fun release(handle: Long)
}

/** JNI declarations implemented by app/src/main/cpp/qwen_jni.cpp. */
class QwenNativeBridge {
    external fun nativeInitialize(talkerPath: String, codecPath: String): Long
    external fun nativeModelType(handle: Long): String
    external fun nativeLanguages(handle: Long): Array<String>
    external fun nativeSpeakers(handle: Long): Array<String>
    external fun nativeSynthesize(
        handle: Long,
        text: String,
        language: String,
        speaker: String,
        instruction: String?,
        seed: Long,
        temperature: Float,
        topK: Int,
        topP: Float,
        repetitionPenalty: Float,
        subtalkerTemperature: Float,
        subtalkerTopK: Int,
        subtalkerTopP: Float,
        maxNewTokens: Int,
        maxDurationMs: Long
    ): FloatArray
    external fun nativeCancel(handle: Long)
    external fun nativeRelease(handle: Long)
}

internal class JniQwenNativeApi(
    private val bridge: QwenNativeBridge = QwenNativeBridge()
) : QwenNativeApi {
    override fun initialize(talkerPath: String, codecPath: String): Long {
        loadLibrary()
        return bridge.nativeInitialize(talkerPath, codecPath)
    }

    override fun modelType(handle: Long): String = bridge.nativeModelType(handle)

    override fun languages(handle: Long): List<String> =
        bridge.nativeLanguages(handle).toList()

    override fun speakers(handle: Long): List<String> =
        bridge.nativeSpeakers(handle).toList()

    override fun synthesize(
        handle: Long,
        text: String,
        language: String,
        speaker: String,
        instruction: String?,
        sampling: QwenSamplingParameters,
        maxDurationMs: Long
    ): FloatArray = bridge.nativeSynthesize(
        handle, text, language, speaker, instruction,
        sampling.seed, sampling.temperature, sampling.topK, sampling.topP,
        sampling.repetitionPenalty, sampling.subtalkerTemperature,
        sampling.subtalkerTopK, sampling.subtalkerTopP, sampling.maxNewTokens,
        maxDurationMs
    )

    override fun cancel(handle: Long) = bridge.nativeCancel(handle)

    override fun release(handle: Long) = bridge.nativeRelease(handle)

    private fun loadLibrary() {
        if (!libraryLoaded) {
            synchronized(JniQwenNativeApi::class.java) {
                if (!libraryLoaded) {
                    System.loadLibrary("brat_qwen")
                    libraryLoaded = true
                }
            }
        }
    }

    private companion object {
        @Volatile
        var libraryLoaded: Boolean = false
    }
}
