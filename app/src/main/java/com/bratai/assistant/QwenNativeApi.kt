package com.bratai.assistant

/**
 * Narrow boundary around the native qwentts.cpp C ABI.
 * Kept injectable so runtime behavior can be tested without loading GGUFs.
 */
data class QwenStreamingStats(
    val sampleCount: Long,
    val chunkCount: Long,
    val firstChunkMs: Long,
    val nativeDurationMs: Long,
    val profilerLines: List<String> = emptyList()
)

fun interface QwenPcmChunkCallback {
    fun onPcmChunk(samples: FloatArray): Boolean
}

internal interface QwenNativeApi {
    fun initialize(talkerPath: String, codecPath: String, cpuThreads: Int = 0): Long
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
        snakeNeonEnabled: Boolean = false,
        maxDurationMs: Long = 0L
    ): FloatArray
    fun synthesizeStreaming(
        handle: Long,
        text: String,
        language: String,
        speaker: String,
        instruction: String?,
        sampling: QwenSamplingParameters,
        maxDurationMs: Long = 0L,
        experimentalArmF16F32: Boolean = false,
        snakeNeonEnabled: Boolean = false,
        fullDiagnostics: Boolean = true,
        onChunk: QwenPcmChunkCallback
    ): QwenStreamingStats {
        val started = System.nanoTime()
        val audio = synthesize(handle, text, language, speaker, instruction, sampling, snakeNeonEnabled, maxDurationMs)
        check(onChunk.onPcmChunk(audio)) { "PCM consumer rejected the buffered audio" }
        val durationMs = (System.nanoTime() - started) / 1_000_000L
        return QwenStreamingStats(audio.size.toLong(), 1L, 0L, durationMs)
    }
    fun cancel(handle: Long)
    fun release(handle: Long)
}

/** JNI declarations implemented by app/src/main/cpp/qwen_jni.cpp. */
class QwenNativeBridge {
    external fun nativeInitialize(talkerPath: String, codecPath: String, cpuThreads: Int): Long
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
        maxDurationMs: Long,
        snakeNeonEnabled: Boolean
    ): FloatArray
    external fun nativeClearProfilerLogs()
    external fun nativeDrainProfilerLogs(): Array<String>
    external fun nativeSynthesizeStreaming(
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
        maxDurationMs: Long,
        experimentalArmF16F32: Boolean,
        snakeNeonEnabled: Boolean,
        fullDiagnostics: Boolean,
        callback: QwenPcmChunkCallback
    ): LongArray
    external fun nativeCancel(handle: Long)
    external fun nativeRelease(handle: Long)
}

internal class JniQwenNativeApi(
    private val bridge: QwenNativeBridge = QwenNativeBridge()
) : QwenNativeApi {
    override fun initialize(talkerPath: String, codecPath: String, cpuThreads: Int): Long {
        require(cpuThreads in 0..8) { "Qwen CPU thread override must be 0 (auto) or 1..8" }
        loadLibrary()
        return bridge.nativeInitialize(talkerPath, codecPath, cpuThreads)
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
        snakeNeonEnabled: Boolean,
        maxDurationMs: Long
    ): FloatArray = bridge.nativeSynthesize(
        handle, text, language, speaker, instruction,
        sampling.seed, sampling.temperature, sampling.topK, sampling.topP,
        sampling.repetitionPenalty, sampling.subtalkerTemperature,
        sampling.subtalkerTopK, sampling.subtalkerTopP, sampling.maxNewTokens,
        maxDurationMs, snakeNeonEnabled
    )

    override fun synthesizeStreaming(
        handle: Long,
        text: String,
        language: String,
        speaker: String,
        instruction: String?,
        sampling: QwenSamplingParameters,
        maxDurationMs: Long,
        experimentalArmF16F32: Boolean,
        snakeNeonEnabled: Boolean,
        fullDiagnostics: Boolean,
        onChunk: QwenPcmChunkCallback
    ): QwenStreamingStats {
        bridge.nativeClearProfilerLogs()
        val result = bridge.nativeSynthesizeStreaming(
            handle, text, language, speaker, instruction,
            sampling.seed, sampling.temperature, sampling.topK, sampling.topP,
            sampling.repetitionPenalty, sampling.subtalkerTemperature,
            sampling.subtalkerTopK, sampling.subtalkerTopP, sampling.maxNewTokens,
            maxDurationMs, experimentalArmF16F32, snakeNeonEnabled, fullDiagnostics, onChunk
        )
        check(result.size >= 4) { "Qwen native streaming returned incomplete statistics" }
        val profilerLines = bridge.nativeDrainProfilerLogs().toList()
        return QwenStreamingStats(result[0], result[1], result[2], result[3], profilerLines)
    }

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
