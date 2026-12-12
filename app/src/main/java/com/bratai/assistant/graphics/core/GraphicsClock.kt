package com.bratai.assistant.graphics.core

/**
 * Monotonic simulation clock shared by all graphics layers.
 *
 * State changes must never recreate this clock. Pausing resets only the delta baseline,
 * preserving elapsed simulation time and preventing a resume-time jump.
 */
class GraphicsClock(
    private val maxDeltaSeconds: Double = 0.1
) {
    private var lastTimestampNanos: Long? = null
    private var elapsedSeconds = 0.0
    private var frameIndex = 0L
    private var running = false

    init {
        require(maxDeltaSeconds > 0.0 && maxDeltaSeconds.isFinite())
    }

    fun start(nowNanos: Long): GraphicsFrameTime {
        require(nowNanos >= 0L)
        if (!running) {
            running = true
            lastTimestampNanos = nowNanos
        }
        return snapshot(0.0)
    }

    fun advance(nowNanos: Long): GraphicsFrameTime {
        require(nowNanos >= 0L)
        if (!running) return snapshot(0.0)

        val previous = lastTimestampNanos
        lastTimestampNanos = nowNanos
        val rawDelta = if (previous == null || nowNanos < previous) {
            0.0
        } else {
            (nowNanos - previous) / NANOS_PER_SECOND
        }
        val delta = rawDelta.coerceIn(0.0, maxDeltaSeconds)
        elapsedSeconds += delta
        frameIndex += 1L
        return snapshot(delta)
    }

    fun pause() {
        running = false
        lastTimestampNanos = null
    }

    fun resume(nowNanos: Long): GraphicsFrameTime {
        require(nowNanos >= 0L)
        running = true
        lastTimestampNanos = nowNanos
        return snapshot(0.0)
    }

    fun current(): GraphicsFrameTime = snapshot(0.0)

    private fun snapshot(delta: Double) =
        GraphicsFrameTime(elapsedSeconds, delta, frameIndex)

    companion object {
        private const val NANOS_PER_SECOND = 1_000_000_000.0
    }
}

/** Deterministic phase helpers for loops that must not restart on assistant-state changes. */
object MotionPhase {
    fun normalized(elapsedSeconds: Double, periodSeconds: Double, phaseOffset: Double = 0.0): Double {
        require(elapsedSeconds.isFinite())
        require(periodSeconds > 0.0 && periodSeconds.isFinite())
        require(phaseOffset.isFinite())
        val raw = (elapsedSeconds / periodSeconds) + phaseOffset
        return raw - kotlin.math.floor(raw)
    }

    fun radians(elapsedSeconds: Double, periodSeconds: Double, phaseOffset: Double = 0.0): Double =
        normalized(elapsedSeconds, periodSeconds, phaseOffset) * (2.0 * Math.PI)
}
