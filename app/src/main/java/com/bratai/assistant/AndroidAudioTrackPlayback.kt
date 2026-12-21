package com.bratai.assistant

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * AudioTrack sink for buffered and incremental mono Float32 PCM.
 * Streaming sessions use a bounded PCM accumulator so inference applies backpressure
 * without ever performing AudioTrack writes on Qwen's compute worker.
 */
class AndroidAudioTrackPlayback(
    private val journal: VoiceDiagnosticJournal? = null
) : VoiceAudioPlayback, StreamingVoiceAudioPlayback {

    private class Session(
        val id: Long,
        val track: AudioTrack
    ) {
        val cancelled = AtomicBoolean(false)
        val released = AtomicBoolean(false)
        val writeLock = Any()
        @Volatile var thread: Thread? = null
    }

    private data class PcmProducerMessage(
        val block: PcmAccumulator.Block? = null,
        val index: Long = 0L,
        val pcmReadyGapMs: Long = 0L,
        val finish: Boolean = false
    )

    private data class PcmDiagnosticMessage(
        val block: PcmAccumulator.Block? = null,
        val index: Long = 0L,
        val pcmReadyGapMs: Long = 0L,
        val producerTransferMs: Long = 0L,
        val producerQueueDepth: Int = 0,
        val accumulatorDepth: Int = 0,
        val bufferedSamples: Int = 0,
        val finish: Boolean = false
    )

    private class StreamSession(
        val id: Long,
        val track: AudioTrack,
        val sampleRate: Int,
        val traceId: String?,
        val journal: VoiceDiagnosticJournal?,
        val onPlaybackStarted: () -> Unit,
        val onCompleted: () -> Unit,
        val onError: (Throwable) -> Unit
    ) : VoiceAudioStream {
        val cancelled = AtomicBoolean(false)
        val released = AtomicBoolean(false)
        val accumulator = PcmAccumulator(sampleRate, sampleRate * ACCUMULATOR_CAPACITY_MS / 1000)
        // Bounded handoff: the native callback only enqueues owned PCM; this
        // dedicated producer thread transfers it into the playback accumulator.
        val producerQueue = ArrayBlockingQueue<PcmProducerMessage>(PRODUCER_QUEUE_CAPACITY)
        // Bounded and lossy: diagnostics must never backpressure PCM transport.
        val diagnosticQueue = ArrayBlockingQueue<PcmDiagnosticMessage>(DIAGNOSTIC_QUEUE_CAPACITY)
        val diagnosticDrops = AtomicLong(0L)
        val safetySensor = PcmSafetySensor(sampleRate * START_BUFFER_MS / 1000)
        val writeLock = Any()
        val writtenSamples = AtomicLong(0L)
        val maxQueueDepth = AtomicInteger(0)
        val producerBackpressureMs = AtomicLong(0L)
        val queueWaitCount = AtomicLong(0L)
        val lastObservedUnderruns = AtomicInteger(-1)
        val lastProducedAtNs = AtomicLong(0L)
        val totalQueueWaitNs = AtomicLong(0L)
        val maxQueueWaitNs = AtomicLong(0L)
        val producedChunks = AtomicLong(0L)
        val submittedChunks = AtomicLong(0L)
        val producerIngressWaitNs = AtomicLong(0L)
        val maxProducerQueueDepth = AtomicInteger(0)
        val finishRequested = AtomicBoolean(false)
        @Volatile var producerThread: Thread? = null
        @Volatile var diagnosticThread: Thread? = null
        val consumedChunks = AtomicLong(0L)
        val audioWriteNs = AtomicLong(0L)
        val playbackStartedNs = AtomicLong(0L)
        @Volatile var thread: Thread? = null

        override fun write(samples: FloatArray): Boolean {
            if (samples.isEmpty()) return true
            if (cancelled.get() || finishRequested.get()) return false
            val producedAtNs = System.nanoTime()
            val previousProducedAtNs = lastProducedAtNs.getAndSet(producedAtNs)
            val pcmReadyGapMs = if (previousProducedAtNs > 0L) {
                ((producedAtNs - previousProducedAtNs).coerceAtLeast(0L) / 1_000_000L)
            } else 0L
            val index = submittedChunks.incrementAndGet()
            val message = PcmProducerMessage(
                block = PcmAccumulator.Block(samples, producedAtNs, index),
                index = index,
                pcmReadyGapMs = pcmReadyGapMs
            )
            val enqueueStartedNs = System.nanoTime()
            return try {
                while (!cancelled.get()) {
                    if (producerQueue.offer(message, 100, TimeUnit.MILLISECONDS)) {
                        val waitedNs = System.nanoTime() - enqueueStartedNs
                        if (waitedNs > 0L) producerIngressWaitNs.addAndGet(waitedNs)
                        val depth = producerQueue.size
                        maxProducerQueueDepth.updateAndGet { previous -> maxOf(previous, depth) }
                        return true
                    }
                }
                false
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                false
            }
        }

        override fun finish() {
            if (cancelled.get() || !finishRequested.compareAndSet(false, true)) return
            try {
                while (!cancelled.get()) {
                    if (producerQueue.offer(PcmProducerMessage(finish = true), 100, TimeUnit.MILLISECONDS)) return
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }

        override fun cancel() {
            if (!cancelled.compareAndSet(false, true)) return
            accumulator.cancel()
            producerQueue.clear()
            diagnosticQueue.clear()
            producerQueue.offer(PcmProducerMessage(finish = true))
            producerThread?.interrupt()
            diagnosticThread?.interrupt()
            thread?.interrupt()
            synchronized(writeLock) {
                runCatching { track.pause() }
                runCatching { track.flush() }
                runCatching { track.stop() }
            }
        }
    }

    private val lock = Any()
    private val sessionIds = AtomicLong(1L)
    private var activeSession: Session? = null
    private var activeStreamSession: StreamSession? = null
    private var closed = false

    override fun play(
        audio: VoiceAudio,
        onCompleted: () -> Unit,
        onError: (Throwable) -> Unit
    ) {
        require(audio.samples.isNotEmpty()) { "Audio samples are empty" }
        require(audio.sampleRate > 0) { "Audio sample rate must be positive" }
        stop()
        synchronized(lock) { check(!closed) { "Audio playback is closed" } }

        val track = createTrack(audio.sampleRate)
        val session = Session(sessionIds.getAndIncrement(), track)
        synchronized(lock) {
            if (closed) {
                track.release()
                throw IllegalStateException("Audio playback is closed")
            }
            activeSession = session
        }
        val worker = Thread({ streamBuffered(session, audio, onCompleted, onError) }, "BRAT-VoicePlayback-${session.id}")
        session.thread = worker
        worker.start()
    }

    override fun beginStream(
        sampleRate: Int,
        traceId: String?,
        onPlaybackStarted: () -> Unit,
        onCompleted: () -> Unit,
        onError: (Throwable) -> Unit
    ): VoiceAudioStream {
        require(sampleRate > 0) { "Audio sample rate must be positive" }
        stop()
        synchronized(lock) { check(!closed) { "Audio playback is closed" } }

        val track = createTrack(sampleRate)
        val session = StreamSession(
            sessionIds.getAndIncrement(), track, sampleRate, traceId, journal,
            onPlaybackStarted, onCompleted, onError
        )
        synchronized(lock) {
            if (closed) {
                track.release()
                throw IllegalStateException("Audio playback is closed")
            }
            activeStreamSession = session
        }
        val worker = Thread({ streamIncremental(session, sampleRate) }, "BRAT-VoiceStream-${session.id}")
        session.thread = worker
        startPcmDiagnostics(session)
        startPcmProducer(session)
        worker.start()
        traceId?.let { trace ->
            val startThreshold = if (android.os.Build.VERSION.SDK_INT >= 31) {
                runCatching { track.startThresholdInFrames }.getOrDefault(-1)
            } else -1
            journal?.record(VoiceDiagnosticLevel.INFO, "AUDIO_TRACK", "AUDIO_OUTPUT_SESSION_OPENED",
                "Создан реальный AudioTrack streaming session; звук ещё не подтверждён.",
                mapOf("traceId" to trace, "audioOutputEnabled" to "true",
                    "audioTrackCreated" to "true", "sampleRate" to sampleRate.toString(),
                    "bufferSizeInFrames" to track.bufferSizeInFrames.toString(),
                    "bufferCapacityInFrames" to track.bufferCapacityInFrames.toString(),
                    "startThresholdInFrames" to startThreshold.toString(),
                    "accumulatorCapacityMs" to ACCUMULATOR_CAPACITY_MS.toString(),
                    "startBufferMs" to START_BUFFER_MS.toString()))
        }
        return session
    }

    /**
     * PCM inspection is intentionally outside both transport workers.
     * Its bounded queue may drop telemetry, never audio.
     */
    private fun startPcmDiagnostics(session: StreamSession) {
        if (session.traceId == null || session.journal == null) return
        val worker = Thread({
            try {
                while (!session.cancelled.get()) {
                    val message = session.diagnosticQueue.take()
                    if (message.finish) {
                        session.journal.record(VoiceDiagnosticLevel.INFO, "PCM_DIAGNOSTICS",
                            "PCM_DIAGNOSTICS_FINISHED", "PCM diagnostics finished.",
                            mapOf("traceId" to session.traceId,
                                "diagnosticDrops" to session.diagnosticDrops.get().toString()))
                        return@Thread
                    }
                    val block = message.block ?: continue
                    var sum = 0.0
                    var squares = 0.0
                    var peak = 0.0
                    var minimum = Float.POSITIVE_INFINITY
                    var maximum = Float.NEGATIVE_INFINITY
                    var nan = 0
                    var infinite = 0
                    var outOfRange = 0
                    for (sample in block.samples) {
                        if (sample.isNaN()) { nan++; continue }
                        if (sample.isInfinite()) { infinite++; continue }
                        val absolute = kotlin.math.abs(sample.toDouble())
                        if (absolute > 1.0) outOfRange++
                        if (absolute > peak) peak = absolute
                        if (sample < minimum) minimum = sample
                        if (sample > maximum) maximum = sample
                        sum += sample.toDouble()
                        squares += sample.toDouble() * sample.toDouble()
                    }
                    val finite = block.samples.size - nan - infinite
                    session.journal.record(VoiceDiagnosticLevel.DEBUG, "PCM_DIAGNOSTICS",
                        "PCM_BLOCK_ANALYZED", "PCM block analyzed outside audio transport.",
                        mapOf("traceId" to session.traceId, "chunkIndex" to message.index.toString(),
                            "samples" to block.samples.size.toString(),
                            "audioDurationMs" to (block.samples.size * 1000L / session.sampleRate).toString(),
                            "diagnosticThread" to Thread.currentThread().name,
                            "producerTransferMs" to message.producerTransferMs.toString(),
                            "producerIngressQueueDepth" to message.producerQueueDepth.toString(),
                            "bufferedSamplesAtTransfer" to message.bufferedSamples.toString(),
                            "bufferedBlocksAtTransfer" to message.accumulatorDepth.toString(),
                            "pcmReadyGapMs" to message.pcmReadyGapMs.toString(),
                            "pcmMin" to minimum.toString(), "pcmMax" to maximum.toString(),
                            "pcmPeak" to peak.toString(),
                            "pcmRms" to (if (finite > 0) kotlin.math.sqrt(squares / finite) else 0.0).toString(),
                            "pcmMean" to (if (finite > 0) sum / finite else 0.0).toString(),
                            "pcmNan" to nan.toString(), "pcmInf" to infinite.toString(),
                            "pcmOutOfRange" to outOfRange.toString(),
                            "pcmFirst" to block.samples.first().toString(),
                            "pcmLast" to block.samples.last().toString()))
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (error: Throwable) {
                if (!session.cancelled.get()) runCatching {
                    session.journal.record(VoiceDiagnosticLevel.WARNING, "PCM_DIAGNOSTICS",
                        "PCM_DIAGNOSTICS_FAILED", "PCM diagnostics failed without stopping playback.",
                        mapOf("traceId" to session.traceId,
                            "error" to (error.message ?: error.javaClass.simpleName),
                            "diagnosticDrops" to session.diagnosticDrops.get().toString()))
                }
            }
        }, "BRAT-PcmDiagnostics-" + session.id)
        session.diagnosticThread = worker
        worker.start()
    }

    private fun startPcmProducer(session: StreamSession) {
        val worker = Thread({
            try {
                while (!session.cancelled.get()) {
                    val message = session.producerQueue.take()
                    if (message.finish) {
                        session.accumulator.finish()
                        if (session.traceId != null && session.journal != null) {
                            session.diagnosticQueue.offer(PcmDiagnosticMessage(finish = true))
                        }
                        session.traceId?.let { trace ->
                            session.journal?.record(VoiceDiagnosticLevel.INFO, "PCM_PRODUCER", "PCM_PRODUCER_FINISHED",
                                "Отдельный PCM Producer обработал все принятые блоки и закрыл поток.",
                                mapOf("traceId" to trace,
                                    "submittedChunks" to session.submittedChunks.get().toString(),
                                    "producedChunks" to session.producedChunks.get().toString(),
                                    "producerQueueDepth" to session.producerQueue.size.toString(),
                                    "bufferedMs" to session.accumulator.bufferedMs().toString()))
                        }
                        return@Thread
                    }
                    val block = message.block ?: continue
                    val transferStartedNs = System.nanoTime()
                    val accepted = session.accumulator.write(block) { session.cancelled.get() }
                    val transferElapsedNs = System.nanoTime() - transferStartedNs
                    if (!accepted) return@Thread
                    val transferWaitMs = transferElapsedNs / 1_000_000L
                    if (transferWaitMs > 0L) session.producerBackpressureMs.addAndGet(transferWaitMs)
                    val depth = session.accumulator.queuedBlocks()
                    val bufferedSamples = session.accumulator.bufferedSamples()
                    session.maxQueueDepth.updateAndGet { previous -> maxOf(previous, depth) }
                    session.producedChunks.incrementAndGet()
                    if (session.traceId != null && session.journal != null) {
                        val diagnostic = PcmDiagnosticMessage(
                            block = block, index = message.index,
                            pcmReadyGapMs = message.pcmReadyGapMs,
                            producerTransferMs = transferWaitMs,
                            producerQueueDepth = session.producerQueue.size,
                            accumulatorDepth = depth, bufferedSamples = bufferedSamples
                        )
                        // Keep one slot free for the terminal marker. Only
                        // telemetry is lossy; the PCM block is already accepted.
                        if (session.diagnosticQueue.remainingCapacity() > 1) {
                            if (!session.diagnosticQueue.offer(diagnostic)) session.diagnosticDrops.incrementAndGet()
                        } else session.diagnosticDrops.incrementAndGet()
                    }
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (error: Throwable) {
                if (!session.cancelled.get()) {
                    session.traceId?.let { trace ->
                        session.journal?.record(VoiceDiagnosticLevel.ERROR, "PCM_PRODUCER", "PCM_PRODUCER_FAILED",
                            "Отдельный PCM Producer завершился с ошибкой.",
                            mapOf("traceId" to trace, "error" to (error.message ?: error.javaClass.simpleName)))
                    }
                    session.cancel()
                    session.onError(error)
                }
            }
        }, "BRAT-PcmProducer-${session.id}")
        session.producerThread = worker
        worker.start()
    }

    private fun createTrack(sampleRate: Int): AudioTrack {
        val minimumBuffer = AudioTrack.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT
        )
        check(minimumBuffer > 0) { "AudioTrack cannot create a Float32 mono stream: $minimumBuffer" }
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(minimumBuffer, 8192))
            .build()
        check(track.state == AudioTrack.STATE_INITIALIZED) {
            track.release()
            "AudioTrack failed to initialize"
        }
        return track
    }

    private fun streamBuffered(
        session: Session,
        audio: VoiceAudio,
        onCompleted: () -> Unit,
        onError: (Throwable) -> Unit
    ) {
        try {
            session.track.play()
            val started = System.nanoTime()
            audio.traceId?.let { trace ->
                journal?.record(VoiceDiagnosticLevel.INFO, "AUDIO_TRACK", "PLAYBACK_STARTED",
                    "AudioTrack начал воспроизведение", mapOf("traceId" to trace, "sampleCount" to audio.samples.size.toString(), "sampleRate" to audio.sampleRate.toString()))
            }
            var offset = 0
            while (offset < audio.samples.size && !session.cancelled.get()) {
                val written = synchronized(session.writeLock) {
                    if (session.cancelled.get()) 0 else session.track.write(
                        audio.samples, offset, minOf(4096, audio.samples.size - offset), AudioTrack.WRITE_BLOCKING
                    )
                }
                if (session.cancelled.get()) return
                check(written > 0) { "AudioTrack write failed: $written" }
                offset += written
            }
            if (session.cancelled.get()) return
            waitForPlaybackHead(session.track, audio.samples.size.toLong()) { session.cancelled.get() }
            if (!session.cancelled.get()) {
                audio.traceId?.let { trace ->
                    journal?.record(VoiceDiagnosticLevel.INFO, "AUDIO_TRACK", "PLAYBACK_FINISHED",
                        "AudioTrack воспроизвёл весь буфер", mapOf("traceId" to trace, "durationMs" to ((System.nanoTime() - started) / 1_000_000L).toString(), "samplesWritten" to offset.toString()))
                }
                onCompleted()
            }
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            if (!session.cancelled.get()) onError(error)
        } catch (error: Throwable) {
            if (!session.cancelled.get()) onError(error)
        } finally {
            releaseSession(session)
        }
    }

    private fun streamIncremental(session: StreamSession, sampleRate: Int) {
        var started = false
        var playbackHeadAdvanceRecorded = false
        try {
            val startWaitStartedNs = System.nanoTime()
            val mayStart = session.accumulator.awaitStart(session.safetySensor) { session.cancelled.get() }
            val startWaitMs = (System.nanoTime() - startWaitStartedNs) / 1_000_000L
            if (!mayStart || session.cancelled.get()) return
            session.traceId?.let { trace ->
                session.journal?.record(VoiceDiagnosticLevel.INFO, "PCM_SAFETY_SENSOR", "PCM_START_PERMITTED",
                    "Safety Sensor разрешил первоначальный запуск по накопленному PCM-запасу.",
                    mapOf("traceId" to trace, "startWaitMs" to startWaitMs.toString(),
                        "bufferedMs" to session.accumulator.bufferedMs().toString(),
                        "thresholdMs" to START_BUFFER_MS.toString()))
            }
            while (!session.cancelled.get()) {
                val waitStartedNs = System.nanoTime()
                val queuedChunk = session.accumulator.readNext { session.cancelled.get() } ?: break
                val queueWaitNs = System.nanoTime() - waitStartedNs
                if (session.cancelled.get()) return
                val chunk = queuedChunk.samples
                val dequeuedAtNs = System.nanoTime()
                val callbackToDequeueNs = (dequeuedAtNs - queuedChunk.producedAtNs).coerceAtLeast(0L)
                if (queueWaitNs > 1_000_000L) {
                    session.queueWaitCount.incrementAndGet()
                    session.totalQueueWaitNs.addAndGet(queueWaitNs)
                    session.maxQueueWaitNs.updateAndGet { previous -> maxOf(previous, queueWaitNs) }
                    session.traceId?.let { trace ->
                        session.journal?.record(VoiceDiagnosticLevel.WARNING, "AUDIO_QUEUE", "PCM_QUEUE_STARVATION",
                            "AudioTrack consumer ждал следующий PCM-чанк", mapOf(
                                "traceId" to trace, "waitMs" to (queueWaitNs / 1_000_000L).toString(),
                                "bufferedBlocks" to session.accumulator.queuedBlocks().toString(),
                                "bufferedMs" to session.accumulator.bufferedMs().toString(),
                                "chunkIndex" to queuedChunk.index.toString(),
                                "callbackToDequeueMs" to (callbackToDequeueNs / 1_000_000L).toString()
                            ))
                    }
                }
                if (!started) {
                    session.track.play()
                    session.playbackStartedNs.set(System.nanoTime())
                    started = true
                    session.traceId?.let { trace ->
                        journal?.record(VoiceDiagnosticLevel.INFO, "AUDIO_TRACK", "AUDIO_TRACK_PLAY_REQUESTED",
                            "Вызван AudioTrack.play(); фактическое продвижение playback head ещё не подтверждено.",
                            mapOf("traceId" to trace, "sampleRate" to sampleRate.toString(),
                                "firstChunkSamples" to chunk.size.toString(),
                                "startThresholdInFrames" to if (android.os.Build.VERSION.SDK_INT >= 31) runCatching { session.track.startThresholdInFrames }.getOrDefault(-1).toString() else "-1"))
                    }
                }
                val playbackHeadBeforeWrite = Integer.toUnsignedLong(session.track.playbackHeadPosition)
                val bufferedFramesBeforeWrite = (session.writtenSamples.get() - playbackHeadBeforeWrite).coerceAtLeast(0L)
                val underrunsBefore = runCatching { session.track.underrunCount }.getOrDefault(-1)
                if (underrunsBefore >= 0) session.lastObservedUnderruns.compareAndSet(-1, underrunsBefore)
                val underrunsBaseline = session.lastObservedUnderruns.get().let {
                    if (it >= 0) it else underrunsBefore
                }
                val chunkWriteStartedNs = System.nanoTime()
                var offset = 0
                while (offset < chunk.size && !session.cancelled.get()) {
                    val written = synchronized(session.writeLock) {
                        if (session.cancelled.get()) 0 else session.track.write(
                            chunk, offset, chunk.size - offset, AudioTrack.WRITE_BLOCKING
                        )
                    }
                    if (session.cancelled.get()) return
                    check(written > 0) { "AudioTrack streaming write failed: $written" }
                    offset += written
                    session.writtenSamples.addAndGet(written.toLong())
                }
                val writeNs = System.nanoTime() - chunkWriteStartedNs
                val playbackHeadAfterWrite = Integer.toUnsignedLong(session.track.playbackHeadPosition)
                if (!playbackHeadAdvanceRecorded && playbackHeadAfterWrite > 0L) {
                    playbackHeadAdvanceRecorded = true
                    session.onPlaybackStarted()
                    session.traceId?.let { trace ->
                        journal?.record(VoiceDiagnosticLevel.INFO, "AUDIO_TRACK", "AUDIO_TRACK_PLAYBACK_HEAD_ADVANCED",
                            "Playback head начал продвигаться; это подтверждает обработку аудиокадров AudioTrack, но не измеряет акустическую громкость у динамика.",
                            mapOf("traceId" to trace, "playbackHeadFrames" to playbackHeadAfterWrite.toString(),
                                "elapsedSincePlayRequestMs" to ((System.nanoTime() - session.playbackStartedNs.get()) / 1_000_000L).toString()))
                    }
                }
                val underrunsAfter = runCatching { session.track.underrunCount }.getOrDefault(-1)
                if (underrunsAfter >= 0) session.lastObservedUnderruns.set(underrunsAfter)
                session.audioWriteNs.addAndGet(writeNs)
                session.consumedChunks.incrementAndGet()
                session.traceId?.let { trace ->
                    session.journal?.record(VoiceDiagnosticLevel.DEBUG, "AUDIO_TRACK", "PCM_CHUNK_CONSUMED",
                        "AudioTrack записал PCM-чанк", mapOf(
                            "traceId" to trace, "chunkIndex" to queuedChunk.index.toString(),
                            "samples" to chunk.size.toString(),
                            "audioDurationMs" to (chunk.size * 1000L / sampleRate).toString(),
                            "callbackToDequeueMs" to (callbackToDequeueNs / 1_000_000L).toString(),
                            "queueWaitMs" to (queueWaitNs / 1_000_000L).toString(),
                            "writeDurationMs" to (writeNs / 1_000_000L).toString(),
                            "bufferedBlocksAfterRead" to session.accumulator.queuedBlocks().toString(),
                            "bufferedMsAfterRead" to session.accumulator.bufferedMs().toString(),
                            "underrunsBefore" to underrunsBefore.toString(),
                            "underrunsAfter" to underrunsAfter.toString(),
                            "underrunsDelta" to if (underrunsBaseline >= 0 && underrunsAfter >= underrunsBaseline) (underrunsAfter - underrunsBaseline).toString() else "-1",
                            "playbackHeadBeforeWriteSamples" to playbackHeadBeforeWrite.toString(),
                            "bufferedFramesBeforeWrite" to bufferedFramesBeforeWrite.toString(),
                            "bufferedMsBeforeWrite" to (bufferedFramesBeforeWrite * 1000L / sampleRate).toString(),
                            "playbackHeadSamples" to playbackHeadAfterWrite.toString()
                        ))
                }
            }
            if (session.cancelled.get()) return
            val totalSamples = session.writtenSamples.get()
            check(totalSamples > 0L && started) { "Audio stream ended without PCM samples" }
            waitForPlaybackHead(session.track, totalSamples) { session.cancelled.get() }
            if (!session.cancelled.get()) {
                session.traceId?.let { trace ->
                    journal?.record(VoiceDiagnosticLevel.INFO, "AUDIO_TRACK", "STREAM_PLAYBACK_FINISHED",
                        "AudioTrack воспроизвёл поток целиком", mapOf(
                            "traceId" to trace, "sampleCount" to totalSamples.toString(),
                            "consumedChunks" to session.consumedChunks.get().toString(),
                            "maxQueueDepth" to session.maxQueueDepth.get().toString(),
                            "maxAccumulatorBufferedMs" to session.accumulator.maxBufferedMs().toString(),
                            "submittedChunks" to session.submittedChunks.get().toString(),
                            "producerIngressWaitMs" to (session.producerIngressWaitNs.get() / 1_000_000L).toString(),
                            "producerIngressQueueMaxDepth" to session.maxProducerQueueDepth.get().toString(),
                            "queueStarvationCount" to session.queueWaitCount.get().toString(),
                            "queueWaitTotalMs" to (session.totalQueueWaitNs.get() / 1_000_000L).toString(),
                            "queueWaitMaxMs" to (session.maxQueueWaitNs.get() / 1_000_000L).toString(),
                            "producerBackpressureMs" to session.producerBackpressureMs.get().toString(),
                            "audioWriteTotalMs" to (session.audioWriteNs.get() / 1_000_000L).toString(),
                            "audioTrackUnderrunCount" to runCatching { session.track.underrunCount }.getOrDefault(-1).toString(),
                            "playbackElapsedMs" to ((System.nanoTime() - session.playbackStartedNs.get()) / 1_000_000L).toString(),
                            "playbackHeadSamples" to Integer.toUnsignedLong(session.track.playbackHeadPosition).toString()
                        ))
                }
                session.onCompleted()
            }
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            if (!session.cancelled.get()) {
                session.cancel()
                session.onError(error)
            }
        } catch (error: Throwable) {
            if (!session.cancelled.get()) {
                session.cancel()
                session.onError(error)
            }
        } finally {
            releaseStreamSession(session)
        }
    }

    private fun waitForPlaybackHead(track: AudioTrack, expectedSamples: Long, cancelled: () -> Boolean) {
        val startedAtNs = System.nanoTime()
        val expectedDurationMs = expectedSamples * 1000L / track.sampleRate
        val timeoutMs = (expectedDurationMs + PLAYBACK_HEAD_TIMEOUT_MARGIN_MS).coerceAtLeast(PLAYBACK_HEAD_TIMEOUT_MIN_MS)
        while (!cancelled()) {
            val played = Integer.toUnsignedLong(track.playbackHeadPosition)
            if (played >= expectedSamples) return
            val elapsedMs = (System.nanoTime() - startedAtNs) / 1_000_000L
            check(elapsedMs < timeoutMs) {
                "AudioTrack playback head timeout: played=$played expected=$expectedSamples elapsedMs=$elapsedMs timeoutMs=$timeoutMs"
            }
            Thread.sleep(5L)
        }
    }

    override fun stop() {
        val buffered: Session?
        val streaming: StreamSession?
        synchronized(lock) {
            buffered = activeSession
            streaming = activeStreamSession
            activeSession = null
            activeStreamSession = null
            buffered?.cancelled?.set(true)
        }
        buffered?.let { session ->
            session.thread?.interrupt()
            synchronized(session.writeLock) {
                runCatching { session.track.pause() }
                runCatching { session.track.flush() }
                runCatching { session.track.stop() }
            }
            releaseSession(session)
        }
        streaming?.let { session ->
            session.cancel()
            releaseStreamSession(session)
        }
    }

    override fun release() {
        synchronized(lock) {
            if (closed) return
            closed = true
        }
        stop()
    }

    private fun releaseSession(session: Session) {
        if (session.released.compareAndSet(false, true)) runCatching { session.track.release() }
        synchronized(lock) { if (activeSession === session) activeSession = null }
    }

    private fun releaseStreamSession(session: StreamSession) {
        if (session.released.compareAndSet(false, true)) runCatching { session.track.release() }
        synchronized(lock) { if (activeStreamSession === session) activeStreamSession = null }
    }

    private companion object {
        const val ACCUMULATOR_CAPACITY_MS = 2500
        const val PRODUCER_QUEUE_CAPACITY = 2
        const val DIAGNOSTIC_QUEUE_CAPACITY = 9
        // Start after the first complete 80 ms Qwen PCM chunk. The previous
        // 400 ms gate prevented playback when synthesis timed out after one chunk.
        const val START_BUFFER_MS = 80
        const val PLAYBACK_HEAD_TIMEOUT_MARGIN_MS = 5000L
        const val PLAYBACK_HEAD_TIMEOUT_MIN_MS = 10000L
    }
}
