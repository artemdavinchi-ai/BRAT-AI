package com.bratai.assistant

/**
 * JNI surface for the isolated Pure C engine. It intentionally has no GGML
 * handle, file-pair, or qt_* ABI compatibility.
 */
class PureQwenNativeBridge {
    external fun nativeInitialize(
        modelDirectory: String,
        cpuThreads: Int,
        useInt8: Int,
        useInt4: Int
    ): Long

    external fun nativeModelType(handle: Long): String
    external fun nativeLanguages(handle: Long): Array<String>
    external fun nativeSpeakers(handle: Long): Array<String>

    /** [acceptedSamples, acceptedChunks, firstChunkMs, nativeDurationMs, nativeReturnCode, generatedSamples]. */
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
        maxNewTokens: Int,
        maxDurationMs: Long,
        callback: QwenPcmChunkCallback
    ): LongArray

    external fun nativeCancel(handle: Long)
    external fun nativeRelease(handle: Long)
    external fun nativeClearLogs()
    external fun nativeDrainLogs(): Array<String>

    companion object {
        @Volatile private var loaded = false

        fun load() {
            if (loaded) return
            synchronized(PureQwenNativeBridge::class.java) {
                if (!loaded) {
                    System.loadLibrary("brat_pure")
                    loaded = true
                }
            }
        }
    }
}
