package com.bratai.assistant

import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class VoiceAudio(
    val samples: FloatArray,
    val sampleRate: Int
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
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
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
        val text: String,
        val mechanismId: String,
        val listener: VoiceRequestListener,
        val cancellation: CancellationToken,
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
        listener: VoiceRequestListener
    ): Long {
        require(mechanismId.isNotBlank()) { "Mechanism id must not be blank" }

        val requestId = requestIds.getAndIncrement()
        val operation = Operation(
            requestId = requestId,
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
        if (operation.text.isBlank()) {
            fail(operation, VoiceRequestFailure.EMPTY_TEXT, "Text is blank")
            return
        }

        try {
            if (!publish(operation, VoiceRequestState.RESOLVING_PROFILE)) return
            val profile = profileManager.resolveProfile(operation.mechanismId)
            operation.profileId = profile.id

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

            if (runtime.runtimeId != model.runtimeId) {
                fail(
                    operation,
                    VoiceRequestFailure.RUNTIME_MISMATCH,
                    "Model requires ${model.runtimeId}; active runtime is ${runtime.runtimeId}"
                )
                return
            }

            if (!publish(operation, VoiceRequestState.PREPARING_RUNTIME)) return
            try {
                runtime.prepare(model)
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

            val audio = try {
                runtime.synthesize(operation.text, operation.cancellation)
            } catch (error: Throwable) {
                if (!operation.cancellation.isCancelled()) {
                    fail(operation, VoiceRequestFailure.SYNTHESIS_FAILED, error.message)
                }
                return
            }

            if (operation.cancellation.isCancelled()) return
            if (!publish(operation, VoiceRequestState.PLAYING)) return

            startPlayback(operation, audio)
        } catch (error: CancellationException) {
            // Cancellation is reported by the stop/cancel path.
        } catch (error: Throwable) {
            fail(operation, VoiceRequestFailure.SYNTHESIS_FAILED, error.message)
        }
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
                playback.play(
                    audio = audio,
                    onCompleted = { complete(operation) },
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
        notifyListener(operation, update)
    }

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
