package com.bratai.assistant

import android.content.Context
import android.os.Environment
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Diagnostic-only sink. It has no Android audio APIs and cannot create AudioTrack,
 * request audio focus, or route samples to a speaker.
 * PCM is captured as little-endian Float32 and summarized chunk-by-chunk.
 */
class DiagnosticPcmCapturePlayback(
    context: Context,
    private val journal: VoiceDiagnosticJournal
) : VoiceAudioPlayback, StreamingVoiceAudioPlayback {
    private val appContext = context.applicationContext
    @Volatile private var active: CaptureStream? = null

    private inner class CaptureStream(
        private val sampleRate: Int,
        private val traceId: String,
        private val file: File,
        private val onCompleted: () -> Unit,
        private val onError: (Throwable) -> Unit
    ) : VoiceAudioStream {
        private val closed = AtomicBoolean(false)
        private val output = BufferedOutputStream(FileOutputStream(file, false), 64 * 1024)
        private var chunkCount = 0L
        private var sampleCount = 0L
        private var finiteCount = 0L
        private var nanCount = 0L
        private var infiniteCount = 0L
        private var outOfRangeCount = 0L
        private var nearClipCount = 0L
        private var minValue = Float.POSITIVE_INFINITY
        private var maxValue = Float.NEGATIVE_INFINITY
        private var peak = 0.0
        private var sum = 0.0
        private var sumSquares = 0.0
        private var maxDelta = 0.0
        private var previousFinite: Float? = null

        override fun write(samples: FloatArray): Boolean {
            if (closed.get()) return false
            if (samples.isEmpty()) return true
            return try {
                val startedNs = System.nanoTime()
                val bytes = ByteBuffer.allocate(samples.size * 4).order(ByteOrder.LITTLE_ENDIAN)
                var chunkNan = 0L
                var chunkInf = 0L
                var chunkFinite = 0L
                var chunkOutOfRange = 0L
                var chunkPeak = 0.0
                var chunkSumSquares = 0.0
                var chunkMin = Float.POSITIVE_INFINITY
                var chunkMax = Float.NEGATIVE_INFINITY
                for (value in samples) {
                    bytes.putFloat(value)
                    if (value.isNaN()) {
                        nanCount++
                        chunkNan++
                        continue
                    }
                    if (value.isInfinite()) {
                        infiniteCount++
                        chunkInf++
                        continue
                    }
                    finiteCount++
                    chunkFinite++
                    val absolute = kotlin.math.abs(value.toDouble())
                    if (absolute > 1.0) {
                        outOfRangeCount++
                        chunkOutOfRange++
                    }
                    if (absolute >= 0.99999) nearClipCount++
                    if (absolute > peak) peak = absolute
                    if (absolute > chunkPeak) chunkPeak = absolute
                    if (value < minValue) minValue = value
                    if (value > maxValue) maxValue = value
                    if (value < chunkMin) chunkMin = value
                    if (value > chunkMax) chunkMax = value
                    sum += value.toDouble()
                    sumSquares += value.toDouble() * value.toDouble()
                    chunkSumSquares += value.toDouble() * value.toDouble()
                    previousFinite?.let { previous ->
                        val delta = kotlin.math.abs(value.toDouble() - previous.toDouble())
                        if (delta > maxDelta) maxDelta = delta
                    }
                    previousFinite = value
                }
                output.write(bytes.array())
                chunkCount++
                sampleCount += samples.size
                val chunkRms = if (chunkFinite > 0) kotlin.math.sqrt(chunkSumSquares / chunkFinite) else Double.NaN
                val totalRms = if (finiteCount > 0) kotlin.math.sqrt(sumSquares / finiteCount) else Double.NaN
                journal.record(
                    VoiceDiagnosticLevel.INFO, "PCM_CAPTURE", "PCM_CHUNK_CAPTURED",
                    "PCM chunk captured to file; playback is structurally unavailable",
                    mapOf(
                        "traceId" to traceId,
                        "sinkType" to "DIAGNOSTIC_PCM_FILE",
                        "audioOutputEnabled" to "false",
                        "audioTrackCreated" to "false",
                        "chunkIndex" to chunkCount.toString(),
                        "samples" to samples.size.toString(),
                        "sampleRate" to sampleRate.toString(),
                        "durationMs" to (samples.size * 1000L / sampleRate).toString(),
                        "chunkMin" to chunkMin.toString(),
                        "chunkMax" to chunkMax.toString(),
                        "chunkPeak" to chunkPeak.toString(),
                        "chunkRms" to chunkRms.toString(),
                        "chunkFinite" to chunkFinite.toString(),
                        "chunkNaN" to chunkNan.toString(),
                        "chunkInf" to chunkInf.toString(),
                        "chunkOutOfRange" to chunkOutOfRange.toString(),
                        "totalSamples" to sampleCount.toString(),
                        "totalFinite" to finiteCount.toString(),
                        "totalNaN" to nanCount.toString(),
                        "totalInf" to infiniteCount.toString(),
                        "totalOutOfRange" to outOfRangeCount.toString(),
                        "totalNearClip" to nearClipCount.toString(),
                        "totalMin" to minValue.toString(),
                        "totalMax" to maxValue.toString(),
                        "totalPeak" to peak.toString(),
                        "totalRms" to totalRms.toString(),
                        "maxAdjacentDelta" to maxDelta.toString(),
                        "captureWriteMs" to ((System.nanoTime() - startedNs) / 1_000_000L).toString()
                    )
                )
                true
            } catch (error: Throwable) {
                journal.record(VoiceDiagnosticLevel.ERROR, "PCM_CAPTURE", "PCM_CAPTURE_WRITE_FAILED",
                    error.message ?: error.javaClass.name, mapOf("traceId" to traceId, "file" to file.absolutePath))
                onError(error)
                false
            }
        }

        override fun finish() {
            if (!closed.compareAndSet(false, true)) return
            try {
                output.flush()
                output.close()
                val rms = if (finiteCount > 0) kotlin.math.sqrt(sumSquares / finiteCount) else Double.NaN
                journal.record(
                    VoiceDiagnosticLevel.INFO, "PCM_CAPTURE", "PCM_CAPTURE_FINISHED",
                    "Complete PCM stream saved; no audio output was opened",
                    mapOf(
                        "traceId" to traceId,
                        "sinkType" to "DIAGNOSTIC_PCM_FILE",
                        "audioOutputEnabled" to "false",
                        "audioTrackCreated" to "false",
                        "file" to file.absolutePath,
                        "format" to "Float32LE",
                        "sampleRate" to sampleRate.toString(),
                        "channels" to "1",
                        "chunks" to chunkCount.toString(),
                        "samples" to sampleCount.toString(),
                        "durationMs" to (sampleCount * 1000L / sampleRate).toString(),
                        "bytes" to file.length().toString(),
                        "finite" to finiteCount.toString(),
                        "nan" to nanCount.toString(),
                        "infinite" to infiniteCount.toString(),
                        "outOfRange" to outOfRangeCount.toString(),
                        "nearClip" to nearClipCount.toString(),
                        "min" to minValue.toString(),
                        "max" to maxValue.toString(),
                        "peak" to peak.toString(),
                        "mean" to if (finiteCount > 0) (sum / finiteCount).toString() else "NaN",
                        "rms" to rms.toString(),
                        "maxAdjacentDelta" to maxDelta.toString()
                    )
                )
                if (active === this) active = null
                onCompleted()
            } catch (error: Throwable) {
                runCatching { output.close() }
                journal.record(VoiceDiagnosticLevel.ERROR, "PCM_CAPTURE", "PCM_CAPTURE_FINALIZE_FAILED",
                    error.message ?: error.javaClass.name, mapOf("file" to file.absolutePath))
                onError(error)
            }
        }

        override fun cancel() {
            if (!closed.compareAndSet(false, true)) return
            runCatching { output.close() }
            journal.record(VoiceDiagnosticLevel.WARNING, "PCM_CAPTURE", "PCM_CAPTURE_CANCELLED",
                "PCM capture cancelled; partial dump retained", mapOf(
                    "traceId" to traceId, "file" to file.absolutePath,
                    "chunks" to chunkCount.toString(), "samples" to sampleCount.toString()
                ))
            if (active === this) active = null
        }
    }

    override fun beginStream(
        sampleRate: Int,
        traceId: String?,
        onPlaybackStarted: () -> Unit,
        onCompleted: () -> Unit,
        onError: (Throwable) -> Unit
    ): VoiceAudioStream {
        require(sampleRate > 0) { "Sample rate must be positive" }
        stop()
        val id = traceId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val safeId = id.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val documents = appContext.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
            ?: File(appContext.filesDir, "documents")
        val directory = File(documents, "BRAT")
        check(directory.exists() || directory.mkdirs()) {
            "Cannot create PCM capture directory: " + directory.absolutePath
        }
        val file = File(directory, "brat-qwen-" + safeId + "-" + System.currentTimeMillis() + ".f32le")
        val stream = CaptureStream(sampleRate, id, file, onCompleted, onError)
        active = stream
        journal.record(VoiceDiagnosticLevel.INFO, "PCM_CAPTURE", "NO_OUTPUT_SESSION_OPENED",
            "Diagnostic capture initialized. AudioTrack is not referenced by this sink.",
            mapOf("traceId" to id, "sinkType" to "DIAGNOSTIC_PCM_FILE", "audioOutputEnabled" to "false", "audioTrackCreated" to "false", "file" to file.absolutePath, "format" to "Float32LE", "sampleRate" to sampleRate.toString()))
        return stream
    }

    override fun play(audio: VoiceAudio, onCompleted: () -> Unit, onError: (Throwable) -> Unit) {
        try {
            val stream = beginStream(
                sampleRate = audio.sampleRate,
                traceId = audio.traceId,
                onCompleted = onCompleted,
                onError = onError
            )
            if (stream.write(audio.samples)) stream.finish() else stream.cancel()
        } catch (error: Throwable) {
            onError(error)
        }
    }

    override fun stop() {
        active?.cancel()
    }

    override fun release() {
        stop()
    }
}
