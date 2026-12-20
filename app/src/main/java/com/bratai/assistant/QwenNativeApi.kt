package com.bratai.assistant

import java.io.File

data class QwenStreamingStats(
    val sampleCount: Long,
    val chunkCount: Long,
    val firstChunkMs: Long,
    val nativeDurationMs: Long,
    val profilerLines: List<String> = emptyList(),
    val generatedSampleCount: Long = sampleCount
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
        onChunk: QwenPcmChunkCallback
    ): QwenStreamingStats
    fun cancel(handle: Long)
    fun release(handle: Long)
}

/** Adapter from the existing runtime contract to the Pure C JNI ABI. */
internal class JniQwenNativeApi(
    private val bridge: PureQwenNativeBridge = PureQwenNativeBridge()
) : QwenNativeApi {
    override fun initialize(talkerPath: String, codecPath: String, cpuThreads: Int): Long {
        val effectiveThreads = if (cpuThreads == 0) {
            (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 8)
        } else {
            cpuThreads
        }
        require(effectiveThreads in 1..8) { "Pure CPU thread count must be between 1 and 8" }
        val modelFile = File(talkerPath).canonicalFile
        val codecFile = File(codecPath).canonicalFile
        require(modelFile.name == "model.safetensors") { "Pure requires the main model.safetensors file" }
        val modelDirectory = modelFile.parentFile
            ?: throw IllegalArgumentException("Pure model directory is missing")
        require(codecFile == File(modelDirectory, "speech_tokenizer/model.safetensors").canonicalFile) {
            "Pure speech tokenizer must be inside modelDirectory/speech_tokenizer"
        }
        PureQwenNativeBridge.load()
        bridge.nativeClearLogs()
        // INT4 is the initial device profile: Talker weights are quantized by Pure
        // while the speech tokenizer remains the exact upstream Safetensors asset.
        val handle = bridge.nativeInitialize(modelDirectory.path, effectiveThreads, 0, 1)
        if (handle == 0L) {
            val diagnostics = bridge.nativeDrainLogs().takeLast(80).joinToString("\n").takeLast(12_000)
            throw IllegalStateException(
                buildString {
                    append("Pure C failed to load the pinned Safetensors model package")
                    if (diagnostics.isNotBlank()) append("\n").append(diagnostics)
                }
            )
        }
        return handle
    }

    override fun modelType(handle: Long): String = bridge.nativeModelType(handle)
    override fun languages(handle: Long): List<String> = bridge.nativeLanguages(handle).toList()
    override fun speakers(handle: Long): List<String> = bridge.nativeSpeakers(handle).toList()

    override fun synthesize(
        handle: Long,
        text: String,
        language: String,
        speaker: String,
        instruction: String?,
        sampling: QwenSamplingParameters,
        maxDurationMs: Long
    ): FloatArray {
        val chunks = ArrayList<FloatArray>()
        synthesizeStreaming(
            handle, text, language, speaker, instruction, sampling, maxDurationMs,
            QwenPcmChunkCallback { chunk -> chunks.add(chunk); true }
        )
        val size = chunks.sumOf { it.size }
        return FloatArray(size).also { output ->
            var offset = 0
            chunks.forEach { chunk ->
                chunk.copyInto(output, offset)
                offset += chunk.size
            }
        }
    }

    override fun synthesizeStreaming(
        handle: Long,
        text: String,
        language: String,
        speaker: String,
        instruction: String?,
        sampling: QwenSamplingParameters,
        maxDurationMs: Long,
        onChunk: QwenPcmChunkCallback
    ): QwenStreamingStats {
        require(sampling.subtalkerTopP == 1.0f) {
            "Pure C currently exposes subtalker temperature/top-k but not subtalker top-p"
        }
        val result = bridge.nativeSynthesizeStreaming(
            handle = handle,
            text = text,
            language = language,
            speaker = speaker,
            instruction = instruction,
            seed = sampling.seed,
            temperature = sampling.temperature,
            topK = sampling.topK,
            topP = sampling.topP,
            repetitionPenalty = sampling.repetitionPenalty,
            subtalkerTemperature = sampling.subtalkerTemperature,
            subtalkerTopK = sampling.subtalkerTopK,
            maxNewTokens = sampling.maxNewTokens,
            maxDurationMs = maxDurationMs,
            callback = onChunk
        )
        val logs = bridge.nativeDrainLogs().toList()
        check(result.size == 6) {
            "Pure JNI returned an incomplete statistics record. Native log tail: " +
                logs.takeLast(40).joinToString("\n").takeLast(6000)
        }
        if (result[4] != 0L) {
            val status = when (result[4]) {
                -1001L -> "generation budget exceeded"
                -1002L -> "request cancelled"
                -1003L -> "JNI callback exception"
                -1004L -> "PCM consumer rejected a chunk"
                -1005L -> "decoder produced no PCM"
                -1006L -> "generated PCM and accepted PCM counts differ"
                else -> "native engine error"
            }
            throw IllegalStateException(
                "Pure synthesis failed: $status (native code ${result[4]}). Native log tail: " +
                    logs.takeLast(80).joinToString("\n").takeLast(12_000)
            )
        }
        check(result[0] == result[5]) {
            "Pure delivered ${result[0]} PCM samples but decoder generated ${result[5]}. " +
                logs.takeLast(40).joinToString("\n").takeLast(6000)
        }
        return QwenStreamingStats(
            sampleCount = result[0],
            chunkCount = result[1],
            firstChunkMs = result[2],
            nativeDurationMs = result[3],
            profilerLines = logs,
            generatedSampleCount = result[5]
        )
    }

    override fun cancel(handle: Long) = bridge.nativeCancel(handle)
    override fun release(handle: Long) = bridge.nativeRelease(handle)
}
