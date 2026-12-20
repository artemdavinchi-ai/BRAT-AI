package com.bratai.assistant

import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class VoiceAudio(
    val samples: FloatArray,
    val sampleRate: Int,
    val traceId: String? = null
) {
    init {
        require(samples.isNotEmpty()) { "Voice audio must contain samples" }
        require(sampleRate > 0) { "Voice audio sample rate must be positive" }
    }
}

interface VoiceCancellationSignal {
    fun isCancelled(): Boolean
}

interface VoiceSynthesisRuntime {
    val runtimeId: String
    fun prepare(model: VoiceModelDescriptor)
    fun synthesize(text: String, cancellation: VoiceCancellationSignal): VoiceAudio
    fun cancelCurrent()
    fun release()
}

interface VoiceStreamingSynthesisRuntime {
    fun synthesizeStreaming(
        text: String,
        cancellation: VoiceCancellationSignal,
        onChunk: (FloatArray) -> Boolean
    ): QwenStreamingStats
}

interface VoiceAudioStream {
    fun write(samples: FloatArray): Boolean
    fun finish()
    fun cancel()
}

interface StreamingVoiceAudioPlayback {
    fun beginStream(
        sampleRate: Int,
        traceId: String?,
        onPlaybackStarted: () -> Unit = {},
        onCompleted: () -> Unit,
        onError: (Throwable) -> Unit
    ): VoiceAudioStream
}

interface VoiceAudioPlayback {
    fun play(
        audio: VoiceAudio,
        onCompleted: () -> Unit,
        onError: (Throwable) -> Unit
    )
    fun stop()
    fun release()
}

enum class VoiceRequestState {
    RESOLVING_PROFILE,
    RESOLVING_MODEL,
    PREPARING_RUNTIME,
    SYNTHESIZING,
    PLAYING,
    COMPLETED,
    CANCELLED,
    FAILED
}

enum class VoiceRequestFailure {
    EMPTY_TEXT,
    MODEL_NOT_REGISTERED,
    MODEL_NOT_INSTALLED,
    MODEL_NOT_READY,
    AMBIGUOUS_MODEL,
    RUNTIME_MISMATCH,
    RUNTIME_PREPARATION_FAILED,
    SYNTHESIS_FAILED,
    PLAYBACK_FAILED
}

data class VoiceRequestUpdate(
    val requestId: Long,
    val state: VoiceRequestState,
    val mechanismId: String,
    val profileId: String? = null,
    val modelId: String? = null,
    val failure: VoiceRequestFailure? = null,
    val detail: String? = null
)

fun interface VoiceRequestListener {
    fun onUpdate(update: VoiceRequestUpdate)
}

/**
 * Coordinates profile resolution, model lookup, synthesis and playback.
 *
 * A new request replaces the current request, preserving the old TTS
 * QUEUE_FLUSH behavior. The controller never selects a model belonging
 * to a different profile.
 */
class VoiceController(
    private val profileManager: VoiceProfileManager,
    private val modelRegistry: VoiceModelRegistry,
    private val runtime: VoiceSynthesisRuntime,
    private val playback: VoiceAudioPlayback,
    private val executor: ExecutorService = Executors.newSingleThreadExecutor(),
    private val journal: VoiceDiagnosticJournal? = null
) {
    private class CancellationToken : VoiceCancellationSignal {
        private val cancelled = AtomicBoolean(false)

        override fun isCancelled(): Boolean = cancelled.get()

        fun cancel() {
            cancelled.set(true)
        }
    }

    private data class Operation(
        val requestId: Long,
        val traceId: String,
        val text: String,
        val mechanismId: String,
        val listener: VoiceRequestListener,
        val cancellation: CancellationToken,
        val startedAtNanos: Long = System.nanoTime(),
        var profileId: String? = null,
        var modelId: String? = null
    )

    private val lock = Any()
    private val commandLock = Any()
    private val requestIds = AtomicLong(1)
    private var activeOperation: Operation? = null
    private var closed = false

    /**
     * Starts speech asynchronously. A new request cancels the previous one.
     * The returned id can be used to cancel this exact request.
     */
    fun speak(
        text: String,
        mechanismId: String,
        traceId: String? = null,
        listener: VoiceRequestListener
    ): Long {
        require(mechanismId.isNotBlank()) { "Mechanism id must not be blank" }

        val requestId = requestIds.getAndIncrement()
        val operation = Operation(
            requestId = requestId,
            traceId = traceId ?: "voice-$requestId",
            text = text,
            mechanismId = mechanismId,
            listener = listener,
            cancellation = CancellationToken()
        )

        val previous = synchronized(commandLock) {
            val cancelled = synchronized(lock) {
                check(!closed) { "VoiceController is closed" }
                detachActiveLocked()
            }

            cancelled?.let { cancelRuntimeAndPlayback() }

            synchronized(lock) {
                activeOperation = operation
                executor.execute { process(operation) }
            }
            cancelled
        }

        record(operation, "REQUEST_ACCEPTED", "VoiceController принял запрос", mapOf("textLength" to text.length.toString(), "mechanismId" to mechanismId))
        previous?.let(::notifyCancelled)
        return requestId
    }

    fun stop() {
        val cancelled = synchronized(commandLock) {
            val operation = synchronized(lock) { detachActiveLocked() }
            operation?.let { cancelRuntimeAndPlayback() }
            operation
        }
        cancelled?.let(::notifyCancelled)
    }

    fun cancel(requestId: Long) {
        val cancelled = synchronized(commandLock) {
            val operation = synchronized(lock) {
                if (activeOperation?.requestId == requestId) detachActiveLocked() else null
            }
            operation?.let { cancelRuntimeAndPlayback() }
            operation
        }
        cancelled?.let(::notifyCancelled)
    }

    private fun process(operation: Operation) {
        val processStarted = System.nanoTime()
        record(operation, "PIPELINE_STARTED", "Начата обработка голосового запроса")
        if (operation.text.isBlank()) {
            fail(operation, VoiceRequestFailure.EMPTY_TEXT, "Text is blank")
            return
        }

        try {
            if (!publish(operation, VoiceRequestState.RESOLVING_PROFILE)) return
            val profileStarted = System.nanoTime()
            val profile = profileManager.resolveProfile(operation.mechanismId)
            operation.profileId = profile.id
            record(operation, "PROFILE_RESOLVED", "Голосовой профиль определён", mapOf("profileId" to profile.id, "durationMs" to elapsedMs(profileStarted).toString()))

            if (!publish(operation, VoiceRequestState.RESOLVING_MODEL)) return
            val model = when (val lookup = modelRegistry.resolveInstalled(profile.id)) {
                is VoiceModelLookup.Ready -> lookup.model
                VoiceModelLookup.NotRegistered -> {
                    fail(operation, VoiceRequestFailure.MODEL_NOT_REGISTERED)
                    return
                }
                VoiceModelLookup.NotInstalled -> {
                    fail(operation, VoiceRequestFailure.MODEL_NOT_INSTALLED)
                    return
                }
                is VoiceModelLookup.NotReady -> {
                    fail(operation, VoiceRequestFailure.MODEL_NOT_READY)
                    return
                }
                is VoiceModelLookup.Ambiguous -> {
                    fail(operation, VoiceRequestFailure.AMBIGUOUS_MODEL)
                    return
                }
            }

            operation.modelId = model.id
            record(operation, "MODEL_RESOLVED", "Модель найдена в реестре", mapOf("modelId" to model.id, "runtimeId" to model.runtimeId, "installState" to model.installState.name))

            if (runtime.runtimeId != model.runtimeId) {
                fail(
                    operation,
                    VoiceRequestFailure.RUNTIME_MISMATCH,
                    "Model requires ${model.runtimeId}; active runtime is ${runtime.runtimeId}"
                )
                return
            }

            if (!publish(operation, VoiceRequestState.PREPARING_RUNTIME)) return
            val prepareStarted = System.nanoTime()
            try {
                runtime.prepare(model)
                record(operation, "RUNTIME_PREPARED", "Runtime готов к синтезу", mapOf("durationMs" to elapsedMs(prepareStarted).toString()))
            } catch (error: Throwable) {
                if (!operation.cancellation.isCancelled()) {
                    fail(
                        operation,
                        VoiceRequestFailure.RUNTIME_PREPARATION_FAILED,
                        error.message
                    )
                }
                return
            }

            if (operation.cancellation.isCancelled()) return
            if (!publish(operation, VoiceRequestState.SYNTHESIZING)) return

            val synthesisStarted = System.nanoTime()
            val synthesisSettings = qwenSynthesisSettings(model)
            record(
                operation,
                "SYNTHESIS_STARTED",
                "Qwen начал синтез готового текста",
                mapOf(
                    "textLength" to operation.text.length.toString(),
                    "speakerProfile" to (operation.profileId ?: "")
                ) + synthesisSettings
            )
            if (runtime is VoiceStreamingSynthesisRuntime && playback is StreamingVoiceAudioPlayback) {
                val firstChunkSeen = AtomicBoolean(false)
                var stream: VoiceAudioStream? = null
                try {
                    val activeStream = playback.beginStream(
                        sampleRate = Qwen3TtsRuntime.OUTPUT_SAMPLE_RATE,
                        traceId = operation.traceId,
                        onPlaybackStarted = {
                            publish(operation, VoiceRequestState.PLAYING)
                            record(operation, "PLAYBACK_ACTUALLY_STARTED",
                                "Playback head подтвердил начало обработки PCM AudioTrack.")
                        },
                        onCompleted = {
                            record(operation, "PLAYBACK_COMPLETED", "Потоковое воспроизведение завершено", mapOf(
                                "pipelineDurationMs" to elapsedMs(operation.startedAtNanos).toString()
                            ))
                            complete(operation)
                        },
                        onError = { error ->
                            fail(operation, VoiceRequestFailure.PLAYBACK_FAILED, error.message)
                        }
                    )
                    stream = activeStream
                    val stats = runtime.synthesizeStreaming(operation.text, operation.cancellation) { samples ->
                        if (operation.cancellation.isCancelled()) {
                            false
                        } else {
                            if (firstChunkSeen.compareAndSet(false, true)) {
                                record(operation, "FIRST_PCM_CHUNK", "Получен первый PCM-чанк от Qwen", mapOf(
                                    "firstChunkMs" to ((System.nanoTime() - synthesisStarted) / 1_000_000L).toString(),
                                    "chunkSamples" to samples.size.toString()
                                ))
                            }
                            activeStream.write(samples)
                        }
                    }
                    check(firstChunkSeen.get()) { "Qwen streaming completed without an audio chunk" }
                    recordNativeRuntimeDiagnostics(operation, stats.profilerLines)
                    activeStream.finish()
                    val synthesisMs = elapsedMs(synthesisStarted)
                    val generatedAudioDurationMs = stats.generatedSampleCount * 1000L / Qwen3TtsRuntime.OUTPUT_SAMPLE_RATE
                    val acceptedAudioDurationMs = stats.sampleCount * 1000L / Qwen3TtsRuntime.OUTPUT_SAMPLE_RATE
                    record(operation, "SYNTHESIS_COMPLETED", "Qwen завершил потоковую генерацию", mapOf(
                        "durationMs" to synthesisMs.toString(),
                        "sampleCount" to stats.sampleCount.toString(),
                        "generatedSampleCount" to stats.generatedSampleCount.toString(),
                        "sampleRate" to Qwen3TtsRuntime.OUTPUT_SAMPLE_RATE.toString(),
                        "audioDurationMs" to generatedAudioDurationMs.toString(),
                        "acceptedAudioDurationMs" to acceptedAudioDurationMs.toString(),
                        "realTimeFactor" to if (generatedAudioDurationMs > 0L) String.format(java.util.Locale.US, "%.3f", stats.nativeDurationMs.toDouble() / generatedAudioDurationMs) else "n/a",
                        "pipelineRealTimeFactor" to if (generatedAudioDurationMs > 0L) String.format(java.util.Locale.US, "%.3f", synthesisMs.toDouble() / generatedAudioDurationMs) else "n/a",
                        "callbackCoverage" to if (stats.generatedSampleCount > 0L) String.format(java.util.Locale.US, "%.3f", stats.sampleCount.toDouble() / stats.generatedSampleCount) else "n/a",
                        "chunkCount" to stats.chunkCount.toString(),
                        "firstChunkMs" to stats.firstChunkMs.toString(),
                        "nativeDurationMs" to stats.nativeDurationMs.toString()
                    ))
                } catch (error: Throwable) {
                    stream?.cancel()
                    if (!operation.cancellation.isCancelled()) {
                        fail(operation, VoiceRequestFailure.SYNTHESIS_FAILED, error.message)
                    }
                }
                return
            }

            val audio = try {
                runtime.synthesize(operation.text, operation.cancellation)
            } catch (error: Throwable) {
                if (!operation.cancellation.isCancelled()) {
                    fail(operation, VoiceRequestFailure.SYNTHESIS_FAILED, error.message)
                }
                return
            }
            val synthesisMs = elapsedMs(synthesisStarted)
            val audioDurationMs = audio.samples.size.toLong() * 1000L / audio.sampleRate
            record(operation, "SYNTHESIS_COMPLETED", "Qwen завершил генерацию аудиобуфера", mapOf("durationMs" to synthesisMs.toString(), "sampleCount" to audio.samples.size.toString(), "sampleRate" to audio.sampleRate.toString(), "audioDurationMs" to audioDurationMs.toString(), "realTimeFactor" to if (audioDurationMs > 0) String.format(java.util.Locale.US, "%.3f", synthesisMs.toDouble() / audioDurationMs) else "n/a"))

            if (operation.cancellation.isCancelled()) return
            if (!publish(operation, VoiceRequestState.PLAYING)) return

            startPlayback(operation, audio.copy(traceId = operation.traceId))
        } catch (error: CancellationException) {
            // Cancellation is reported by the stop/cancel path.
        } catch (error: Throwable) {
            fail(operation, VoiceRequestFailure.SYNTHESIS_FAILED, error.message)
        }
    }


    /**
     * Imports every native diagnostic line into the request journal.
     * Do not filter by known marker names: new engine stages must remain visible
     * without requiring another Kotlin release just to recognize their prefix.
     */
    private fun recordNativeRuntimeDiagnostics(operation: Operation, lines: List<String>) {
        val limit = 65_536
        lines.take(limit).forEachIndexed { index, line ->
            val marker = Regex("\\[([A-Za-z0-9_]+)]").find(line)?.groupValues?.getOrNull(1)
            val eventName = "NATIVE_${marker ?: "RAW_LINE"}"
            journal?.record(
                level = when {
                    line.contains("ERROR", ignoreCase = true) || line.contains("failed", ignoreCase = true) ->
                        VoiceDiagnosticLevel.ERROR
                    line.contains("WARN", ignoreCase = true) || line.contains("warning", ignoreCase = true) ->
                        VoiceDiagnosticLevel.WARNING
                    else -> VoiceDiagnosticLevel.INFO
                },
                component = "NATIVE_RUNTIME",
                event = eventName,
                message = line,
                attributes = mapOf(
                    "nativeLineIndex" to index.toString(),
                    "requestId" to operation.requestId.toString()
                ),
                traceId = operation.traceId,
                spanId = "native-${operation.requestId}",
                parentSpanId = "request-${operation.requestId}",
                source = "native_runtime"
            )
        }
        if (lines.size > limit) {
            journal?.record(
                level = VoiceDiagnosticLevel.WARNING,
                component = "NATIVE_RUNTIME",
                event = "NATIVE_LOG_LINES_OMITTED",
                message = "Native diagnostic buffer exceeded the Kotlin import limit.",
                attributes = mapOf(
                    "captured" to limit.toString(),
                    "omitted" to (lines.size - limit).toString()
                ),
                traceId = operation.traceId,
                source = "native_runtime"
            )
        }

        val errors = lines.count {
            it.contains("ERROR", ignoreCase = true) || it.contains("failed", ignoreCase = true)
        }
        val warnings = lines.count {
            it.contains("WARN", ignoreCase = true) || it.contains("warning", ignoreCase = true)
        }
        val stageLines = lines.filter {
            it.contains("Talker step", ignoreCase = true) ||
                it.contains("Code Predictor", ignoreCase = true) ||
                it.contains("Codec head", ignoreCase = true) ||
                it.contains("Speech decoder", ignoreCase = true) ||
                it.contains("[STAGE]") || it.contains("[F2STAGE]")
        }
        val summary = mapOf(
            "nativeLines" to lines.size.toString(),
            "importedLines" to minOf(lines.size, limit).toString(),
            "errorLines" to errors.toString(),
            "warningLines" to warnings.toString(),
            "stageTimingLines" to stageLines.size.toString(),
            "ttfaLines" to lines.count { it.contains("TTFA", ignoreCase = true) || it.contains("first audio", ignoreCase = true) }.toString(),
            "frameSummary" to lines.firstOrNull { it.contains("Generated ", ignoreCase = true) && it.contains("frames") }.orEmpty(),
            "rtfSummary" to lines.firstOrNull { it.contains("RTF", ignoreCase = true) }.orEmpty()
        )
        journal?.record(
            level = if (errors > 0) VoiceDiagnosticLevel.WARNING else VoiceDiagnosticLevel.INFO,
            component = "NATIVE_RUNTIME",
            event = "NATIVE_RUNTIME_SESSION_SUMMARY",
            message = "Complete native diagnostic stream imported; summary is derived from raw lines.",
            attributes = summary,
            traceId = operation.traceId,
            spanId = "native-summary-${operation.requestId}",
            parentSpanId = "request-${operation.requestId}",
            source = "native_runtime"
        )
    }
    private fun qwenSynthesisSettings(model: VoiceModelDescriptor): Map<String, String> {
        if (runtime !is Qwen3TtsRuntime) {
            return mapOf("synthesisSettings" to "runtime_specific_settings_not_exposed")
        }
        val configuration = model.runtimeConfiguration as? Qwen3TtsRuntimeConfiguration
        val sampling = QwenSamplingParameters()
        return mapOf(
            "language" to (configuration?.languageCode ?: "unknown"),
            "speaker" to (configuration?.speakerName ?: "unknown"),
            "instruction" to (configuration?.instruction ?: "<none>"),
            "seed" to sampling.seed.toString(),
            "temperature" to sampling.temperature.toString(),
            "topK" to sampling.topK.toString(),
            "topP" to sampling.topP.toString(),
            "repetitionPenalty" to sampling.repetitionPenalty.toString(),
            "subtalkerTemperature" to sampling.subtalkerTemperature.toString(),
            "subtalkerTopK" to sampling.subtalkerTopK.toString(),
            "subtalkerTopP" to sampling.subtalkerTopP.toString(),
            "maxNewTokens" to sampling.maxNewTokens.toString(),
            "maxDurationMs" to "0",
            "outputSampleRate" to Qwen3TtsRuntime.OUTPUT_SAMPLE_RATE.toString(),
            "speedControl" to "NOT_AVAILABLE_IN_CURRENT_QWEN_API",
            "speedValue" to "NOT_SET"
        )
    }

    /**
     * Serializes the transition into playback with stop/cancel/new-request commands.
     * Without this gate, a stop issued from the PLAYING callback could stop an idle
     * player, after which this worker would still start the cancelled audio.
     */
    private fun startPlayback(operation: Operation, audio: VoiceAudio) {
        synchronized(commandLock) {
            val mayStart = synchronized(lock) {
                activeOperation === operation && !operation.cancellation.isCancelled()
            }
            if (!mayStart) return

            try {
                record(operation, "PLAYBACK_START_REQUESTED", "AudioTrack получил готовый аудиобуфер", mapOf("sampleCount" to audio.samples.size.toString(), "sampleRate" to audio.sampleRate.toString()))
                playback.play(
                    audio = audio,
                    onCompleted = {
                        record(operation, "PLAYBACK_COMPLETED", "Воспроизведение аудиобуфера завершено", mapOf("pipelineDurationMs" to elapsedMs(operation.startedAtNanos).toString()))
                        complete(operation)
                    },
                    onError = { error ->
                        fail(operation, VoiceRequestFailure.PLAYBACK_FAILED, error.message)
                    }
                )
            } catch (error: Throwable) {
                fail(operation, VoiceRequestFailure.PLAYBACK_FAILED, error.message)
            }
        }
    }

    private fun publish(
        operation: Operation,
        state: VoiceRequestState
    ): Boolean {
        val update = synchronized(lock) {
            if (activeOperation !== operation || operation.cancellation.isCancelled()) {
                return false
            }
            VoiceRequestUpdate(
                requestId = operation.requestId,
                state = state,
                mechanismId = operation.mechanismId,
                profileId = operation.profileId,
                modelId = operation.modelId
            )
        }
        record(operation, "STATE_${state.name}", "VoiceController перешёл в состояние ${state.name}")
        notifyListener(operation, update)
        return true
    }

    private fun complete(operation: Operation) {
        val update = synchronized(lock) {
            if (activeOperation !== operation || operation.cancellation.isCancelled()) {
                return
            }
            activeOperation = null
            VoiceRequestUpdate(
                requestId = operation.requestId,
                state = VoiceRequestState.COMPLETED,
                mechanismId = operation.mechanismId,
                profileId = operation.profileId,
                modelId = operation.modelId
            )
        }
        record(operation, "REQUEST_COMPLETED", "Голосовой запрос завершён")
        notifyListener(operation, update)
    }

    private fun fail(
        operation: Operation,
        failure: VoiceRequestFailure,
        detail: String? = null
    ) {
        val update = synchronized(lock) {
            if (activeOperation !== operation || operation.cancellation.isCancelled()) {
                return
            }
            activeOperation = null
            VoiceRequestUpdate(
                requestId = operation.requestId,
                state = VoiceRequestState.FAILED,
                mechanismId = operation.mechanismId,
                profileId = operation.profileId,
                modelId = operation.modelId,
                failure = failure,
                detail = detail
            )
        }
        record(operation, "REQUEST_FAILED", "Голосовой запрос завершился ошибкой", mapOf("failure" to failure.name, "detail" to (detail ?: "")), VoiceDiagnosticLevel.ERROR)
        notifyListener(operation, update)
    }

    private fun record(operation: Operation, event: String, message: String, attributes: Map<String, String> = emptyMap(), level: VoiceDiagnosticLevel = VoiceDiagnosticLevel.INFO) {
        journal?.record(level, "VOICE_CONTROLLER", event, message, attributes + mapOf("traceId" to operation.traceId, "requestId" to operation.requestId.toString()))
    }

    private fun elapsedMs(startedAtNanos: Long): Long = (System.nanoTime() - startedAtNanos).coerceAtLeast(0L) / 1_000_000L

    private fun detachActiveLocked(): Operation? {
        val operation = activeOperation ?: return null
        activeOperation = null
        operation.cancellation.cancel()
        return operation
    }

    private fun cancelRuntimeAndPlayback() {
        runCatching { runtime.cancelCurrent() }
        runCatching { playback.stop() }
    }

    private fun notifyCancelled(operation: Operation) {
        notifyListener(
            operation,
            VoiceRequestUpdate(
                requestId = operation.requestId,
                state = VoiceRequestState.CANCELLED,
                mechanismId = operation.mechanismId,
                profileId = operation.profileId,
                modelId = operation.modelId
            )
        )
    }

    private fun notifyListener(
        operation: Operation,
        update: VoiceRequestUpdate
    ) {
        runCatching { operation.listener.onUpdate(update) }
    }

    fun close() {
        val cancelled = synchronized(commandLock) {
            val operation = synchronized(lock) {
                if (closed) return
                closed = true
                detachActiveLocked()
            }

            operation?.let { cancelRuntimeAndPlayback() }

            executor.execute {
                runCatching { runtime.release() }
                runCatching { playback.release() }
            }
            executor.shutdown()
            operation
        }

        cancelled?.let(::notifyCancelled)
    }
}
