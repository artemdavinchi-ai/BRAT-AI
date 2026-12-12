package com.bratai.assistant.graphics.core

import org.junit.Assert.assertEquals
import org.junit.Test

class GraphicsClockTest {
    @Test
    fun elapsedTimeUsesMonotonicDeltaAndClampsLongFrames() {
        val clock = GraphicsClock(maxDeltaSeconds = 0.1)
        clock.start(1_000_000_000L)

        val frame = clock.advance(1_500_000_000L)

        assertEquals(0.1, frame.deltaSeconds, 0.000001)
        assertEquals(0.1, frame.elapsedSeconds, 0.000001)
        assertEquals(1L, frame.frameIndex)
    }

    @Test
    fun pauseAndResumeDoNotCreateLargeDeltaOrResetElapsedTime() {
        val clock = GraphicsClock()
        clock.start(1_000_000_000L)
        clock.advance(1_016_000_000L)
        clock.pause()

        val resumed = clock.resume(9_000_000_000L)
        val next = clock.advance(9_016_000_000L)

        assertEquals(0.016, resumed.elapsedSeconds, 0.000001)
        assertEquals(0.0, resumed.deltaSeconds, 0.000001)
        assertEquals(0.016, next.deltaSeconds, 0.000001)
        assertEquals(0.032, next.elapsedSeconds, 0.000001)
    }

    @Test
    fun motionPhaseIsStableAndWrapsWithoutResettingClock() {
        assertEquals(0.25, MotionPhase.normalized(2.5, 10.0), 0.000001)
        assertEquals(0.25, MotionPhase.normalized(12.5, 10.0), 0.000001)
    }
}
