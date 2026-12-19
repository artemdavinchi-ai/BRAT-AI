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
 * Streaming sessions use a bounded queue so inference can apply backpressure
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

    private class StreamSession(
        val id: Long,
        val track: AudioTrack,
        val traceId: String?,
        val onCompleted: () -> Unit,
        val onError: (Throwable) -> Unit
    ) : VoiceAudioStream {
        val cancelled = AtomicBoolean(false)
        val released = AtomicBoolean(false)
        val queue = ArrayBlockingQueue<FloatArray>(STREAM_QUEUE_CAPACITY)
        val writeLock = Any()
        val writtenSamples = AtomicLong(0L)
        val maxQueueDepth = AtomicInteger(0)
        val producerBackpressureMs = AtomicLong(0L)
        val playbackStartedNs = AtomicLong(0L)
        @Volatile var thread: Thread? = null

        override fun write(samples: FloatArray): Boolean {
            if (samples.isEmpty()) return true
            val enqueueStarted = System.nanoTime()
            while (!cancelled.get()) {
                try {
                    if (queue.offer(samples, STREAM_QUEUE_WAIT_MS, TimeUnit.MILLISECONDS)) {
                        val waitedMs = (System.nanoTime() - enqueueStarted) / 1_000_000L
                        if (waitedMs > 0L) producerBackpressureMs.addAndGet(waitedMs)
                        val depth = queue.size
                        maxQueueDepth.updateAndGet { previous -> maxOf(previous, depth) }
                        return true
                    }
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return false
                }
            }
            return false
        }

        override fun finish() {
            if (cancelled.get()) return
            try {
                // A zero-length array is the end-of-stream marker. It is enqueued
                // after all PCM chunks, preserving exact sample order.
                while (!cancelled.get() && !queue.offer(END_OF_STREAM, STREAM_QUEUE_WAIT_MS, TimeUnit.MILLISECONDS)) {
                    // Consumer drains the bounded queue concurrently.
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                cancel()
            }
        }

        override fun cancel() {
            if (!cancelled.compareAndSet(false, true)) return
            queue.clear()
            queue.offer(END_OF_STREAM)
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
        onCompleted: () -> Unit,
        onError: (Throwable) -> Unit
    ): VoiceAudioStream {
        require(sampleRate > 0) { "Audio sample rate must be positive" }
        stop()
        synchronized(lock) { check(!closed) { "Audio playback is closed" } }

        val track = createTrack(sampleRate)
        val session = StreamSession(
            sessionIds.getAndIncrement(), track, traceId, onCompleted, onError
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
        worker.start()
        return session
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
        try {
            while (!session.cancelled.get()) {
                val chunk = session.queue.take()
                if (chunk === END_OF_STREAM) break
                if (session.cancelled.get()) return
                if (!started) {
                    session.track.play()
                    session.playbackStartedNs.set(System.nanoTime())
                    started = true
                    session.traceId?.let { trace ->
                        journal?.record(VoiceDiagnosticLevel.INFO, "AUDIO_TRACK", "STREAM_PLAYBACK_STARTED",
                            "AudioTrack начал воспроизведение первого PCM-чанка", mapOf("traceId" to trace, "sampleRate" to sampleRate.toString(), "firstChunkSamples" to chunk.size.toString()))
                    }
                }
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
            }
            if (session.cancelled.get()) return
            val totalSamples = session.writtenSamples.get()
            check(totalSamples > 0L && started) { "Audio stream ended without PCM samples" }
            waitForPlaybackHead(session.track, totalSamples) { session.cancelled.get() }
            if (!session.cancelled.get()) {
                session.traceId?.let { trace ->
                    journal?.record(VoiceDiagnosticLevel.INFO, "AUDIO_TRACK", "STREAM_PLAYBACK_FINISHED",
                        "AudioTrack воспроизвёл поток целиком", mapOf("traceId" to trace, "sampleCount" to totalSamples.toString()))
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
        while (!cancelled()) {
            val played = Integer.toUnsignedLong(track.playbackHeadPosition)
            if (played >= expectedSamples) return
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
        const val STREAM_QUEUE_CAPACITY = 8
        const val STREAM_QUEUE_WAIT_MS = 100L
        val END_OF_STREAM = FloatArray(0)
    }
}
