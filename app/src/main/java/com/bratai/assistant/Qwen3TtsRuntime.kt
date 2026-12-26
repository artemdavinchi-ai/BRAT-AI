package com.bratai.assistant

import java.io.File
import java.util.concurrent.CancellationException

/**
 * BRAT adapter for Qwen3-TTS CustomVoice running locally through GGML.
 *
 * Production synthesis streams decoded PCM chunks into the playback sink.
 */
class Qwen3TtsRuntime internal constructor(
    private val nativeApi: QwenNativeApi = JniQwenNativeApi()
) : VoiceSynthesisRuntime, VoiceStreamingSynthesisRuntime {
    override val runtimeId: String = RUNTIME_ID

    private val lock = Any()

    @Volatile
    private var nativeHandle: Long = 0L

    @Volatile
    private var preparedKey: String? = null

    override fun prepare(model: VoiceModelDescriptor) {
        require(model.runtimeId == runtimeId) {
            "Qwen runtime cannot prepare model runtime ${model.runtimeId}"
        }
        val configuration = model.runtimeConfiguration as? Qwen3TtsRuntimeConfiguration
            ?: throw IllegalArgumentException("Qwen model has no Qwen3TtsRuntimeConfiguration")
        val modelDirectory = File(requireNotNull(model.modelLocation) {
            "Qwen model location is missing"
        }).canonicalFile
        require(modelDirectory.isDirectory) {
            "Qwen model directory does not exist: ${modelDirectory.path}"
        }

        val talker = resolveModelFile(modelDirectory, configuration.talkerModelFile)
        val codec = resolveModelFile(modelDirectory, configuration.codecModelFile)
        // Profile-specific descriptors may share one installed GGUF pair.
        // The resident native model is keyed by its actual immutable artifacts,
        // not by the logical voice profile that selected them.
        val key = "${model.version}:${talker.path}:${codec.path}:threads=${configuration.cpuThreads}"

        synchronized(lock) {
            if (nativeHandle != 0L && preparedKey == key) {
                val metadata = loadedMetadata
                    ?: throw IllegalStateException("Qwen runtime metadata is unavailable")
                check(metadata.languages.any { it.equals(configuration.languageCode, ignoreCase = true) }) {
                    "Qwen checkpoint does not expose language ${configuration.languageCode}; available: ${metadata.languages.joinToString()}"
                }
                check(metadata.speakers.any { it.equals(configuration.speakerName, ignoreCase = true) }) {
                    "Qwen speaker ${configuration.speakerName} is unavailable; available: ${metadata.speakers.joinToString()}"
                }
                activeConfiguration = configuration
                return
            }
            releaseLocked()

            val handle = nativeApi.initialize(talker.path, codec.path, configuration.cpuThreads)
            check(handle != 0L) { "Qwen native initialization returned an invalid handle" }

            try {
                val modelType = nativeApi.modelType(handle)
                check(modelType.equals("custom_voice", ignoreCase = true)) {
                    "Wrong Qwen checkpoint type: expected custom_voice, received $modelType"
                }

                val languages = nativeApi.languages(handle)
                check(languages.any { it.equals(configuration.languageCode, ignoreCase = true) }) {
                    "Qwen checkpoint does not expose language ${configuration.languageCode}; available: ${languages.joinToString()}"
                }

                val speakers = nativeApi.speakers(handle)
                check(speakers.any { it.equals(configuration.speakerName, ignoreCase = true) }) {
                    "Qwen speaker ${configuration.speakerName} is unavailable; available: ${speakers.joinToString()}"
                }

                loadedMetadata = QwenRuntimeMetadata(
                    modelType = modelType,
                    languages = languages,
                    speakers = speakers
                )
                nativeHandle = handle
                preparedKey = key
                activeConfiguration = configuration
            } catch (error: Throwable) {
                runCatching { nativeApi.release(handle) }
                throw error
            }
        }
    }

    override fun synthesize(text: String, cancellation: VoiceCancellationSignal): VoiceAudio =
        synthesizeInternal(text, cancellation, QwenSamplingParameters())

    override fun synthesizeStreaming(
        text: String,
        cancellation: VoiceCancellationSignal,
        onChunk: (FloatArray) -> Boolean
    ): QwenStreamingStats = synthesizeStreamingInternal(
        text, cancellation, QwenSamplingParameters(), null, 0L, true, onChunk
    )

    fun synthesizeDiagnosticStreaming(
        text: String,
        cancellation: VoiceCancellationSignal,
        sampling: QwenSamplingParameters,
        speakerOverride: String? = null,
        maxDurationMsOverride: Long? = null,
        fullDiagnostics: Boolean = true,
        onChunk: (FloatArray) -> Boolean
    ): QwenStreamingStats = synthesizeStreamingInternal(
        text,
        cancellation,
        sampling.boundedForDiagnosticText(text),
        speakerOverride,
        maxDurationMsOverride ?: QwenSamplingParameters.diagnosticTimeoutMs(text),
        fullDiagnostics,
        onChunk
    )

    private fun synthesizeStreamingInternal(
        text: String,
        cancellation: VoiceCancellationSignal,
        sampling: QwenSamplingParameters,
        speakerOverride: String?,
        maxDurationMs: Long,
        fullDiagnostics: Boolean = true,
        onChunk: (FloatArray) -> Boolean
    ): QwenStreamingStats {
        require(text.isNotBlank()) { "Qwen synthesis text must not be blank" }
        if (cancellation.isCancelled()) throw CancellationException("Qwen synthesis cancelled")
        return synchronized(lock) {
            if (cancellation.isCancelled()) throw CancellationException("Qwen synthesis cancelled")
            val handle = nativeHandle
            check(handle != 0L) { "Qwen runtime has not been prepared" }
            val configuration = activeConfiguration
                ?: throw IllegalStateException("Qwen runtime configuration is unavailable")
            val stats = nativeApi.synthesizeStreaming(
                handle = handle,
                text = text,
                language = configuration.languageCode,
                speaker = speakerOverride ?: configuration.speakerName,
                instruction = configuration.instruction,
                sampling = sampling,
                maxDurationMs = maxDurationMs,
                fullDiagnostics = fullDiagnostics,
                snakeNeonEnabled = configuration.snakeNeonEnabled,
                onChunk = QwenPcmChunkCallback { samples ->
                    !cancellation.isCancelled() && onChunk(samples)
                }
            )
            if (cancellation.isCancelled()) throw CancellationException("Qwen synthesis cancelled")
            check(stats.sampleCount > 0L && stats.chunkCount > 0L) {
                "Qwen returned no streamed PCM audio"
            }
            stats
        }
    }

    fun synthesizeDiagnostic(
        text: String,
        cancellation: VoiceCancellationSignal,
        sampling: QwenSamplingParameters,
        speakerOverride: String? = null
    ): VoiceAudio {
        val boundedSampling = sampling.boundedForDiagnosticText(text)
        return synthesizeInternal(
            text, cancellation, boundedSampling, speakerOverride,
            QwenSamplingParameters.diagnosticTimeoutMs(text)
        )
    }

    private fun synthesizeInternal(
        text: String,
        cancellation: VoiceCancellationSignal,
        sampling: QwenSamplingParameters,
        speakerOverride: String? = null,
        maxDurationMs: Long = 0L
    ): VoiceAudio {
        require(text.isNotBlank()) { "Qwen synthesis text must not be blank" }
        if (cancellation.isCancelled()) throw CancellationException("Qwen synthesis cancelled")
        return synchronized(lock) {
            if (cancellation.isCancelled()) throw CancellationException("Qwen synthesis cancelled")
            val handle = nativeHandle
            check(handle != 0L) { "Qwen runtime has not been prepared" }
            val configuration = activeConfiguration
                ?: throw IllegalStateException("Qwen runtime configuration is unavailable")
            val samples = nativeApi.synthesize(
                handle = handle, text = text, language = configuration.languageCode,
                speaker = speakerOverride ?: configuration.speakerName, instruction = configuration.instruction,
                sampling = sampling, maxDurationMs = maxDurationMs,
                snakeNeonEnabled = configuration.snakeNeonEnabled
            )

            if (cancellation.isCancelled()) throw CancellationException("Qwen synthesis cancelled")
            check(samples.isNotEmpty()) { "Qwen returned empty audio" }
            VoiceAudio(samples = samples, sampleRate = OUTPUT_SAMPLE_RATE)
        }
    }

    fun setSnakeNeonEnabled(enabled: Boolean) {
        synchronized(lock) {
            val configuration = activeConfiguration ?: return
            activeConfiguration = configuration.copy(snakeNeonEnabled = enabled)
        }
    }

    override fun cancelCurrent() {
        val handle = nativeHandle
        if (handle != 0L) runCatching { nativeApi.cancel(handle) }
    }

    override fun release() {
        synchronized(lock) { releaseLocked() }
    }

    private var activeConfiguration: Qwen3TtsRuntimeConfiguration? = null

    @Volatile
    private var loadedMetadata: QwenRuntimeMetadata? = null

    fun diagnosticsMetadata(): QwenRuntimeMetadata? = loadedMetadata

    private fun releaseLocked() {
        val handle = nativeHandle
        nativeHandle = 0L
        preparedKey = null
        activeConfiguration = null
        loadedMetadata = null
        if (handle != 0L) nativeApi.release(handle)
    }

    private fun resolveModelFile(directory: File, relativePath: String): File {
        val candidate = File(directory, relativePath).canonicalFile
        require(candidate.toPath().startsWith(directory.toPath())) {
            "Qwen model file escapes its model directory: $relativePath"
        }
        require(candidate.isFile && candidate.length() > 0L) {
            "Qwen model file is missing or empty: ${candidate.path}"
        }
        return candidate
    }

    companion object {
        const val RUNTIME_ID = "qwen3-tts-ggml"
        const val OUTPUT_SAMPLE_RATE = 24_000
    }
}
