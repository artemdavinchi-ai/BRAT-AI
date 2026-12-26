package com.bratai.assistant

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class PcmAccumulatorTest {

    @Test
    fun preservesBlockOrderAndTracksBufferedAudioDuration() {
        val accumulator = PcmAccumulator(sampleRate = 1000, capacitySamples = 1000)
        assertTrue(accumulator.write(PcmAccumulator.Block(floatArrayOf(1f, 2f), 10L, 1L)) { false })
        assertTrue(accumulator.write(PcmAccumulator.Block(floatArrayOf(3f), 20L, 2L)) { false })

        assertEquals(3, accumulator.bufferedSamples())
        assertEquals(3L, accumulator.bufferedMs())
        assertArrayEquals(floatArrayOf(1f, 2f), accumulator.readNext { false }!!.samples, 0f)
        assertArrayEquals(floatArrayOf(3f), accumulator.readNext { false }!!.samples, 0f)
        assertEquals(0, accumulator.bufferedSamples())
    }

    @Test
    fun safetySensorWaitsForThresholdButAllowsShortFinalUtterance() {
        val sensor = PcmSafetySensor(minimumStartSamples = 600)
        assertFalse(sensor.shouldStart(599, false))
        assertTrue(sensor.shouldStart(600, false))
        assertFalse(sensor.shouldStart(100, false))
        assertTrue(sensor.shouldStart(100, true))
        assertFalse(sensor.shouldStart(0, true))
    }

    @Test
    fun producerUnblocksWhenConsumerFreesAccumulatorCapacity() {
        val accumulator = PcmAccumulator(sampleRate = 1000, capacitySamples = 4)
        assertTrue(accumulator.write(PcmAccumulator.Block(floatArrayOf(1f, 2f, 3f, 4f), 1L, 1L)) { false })
        val finished = CountDownLatch(1)
        var accepted = false
        val producer = thread(start = true) {
            accepted = accumulator.write(PcmAccumulator.Block(floatArrayOf(5f, 6f), 2L, 2L)) { false }
            finished.countDown()
        }

        assertFalse(finished.await(100, TimeUnit.MILLISECONDS))
        assertArrayEquals(floatArrayOf(1f, 2f, 3f, 4f), accumulator.readNext { false }!!.samples, 0f)
        assertTrue(finished.await(1, TimeUnit.SECONDS))
        assertTrue(accepted)
        assertArrayEquals(floatArrayOf(5f, 6f), accumulator.readNext { false }!!.samples, 0f)
        producer.join(1000)
    }

    @Test
    fun finishDrainsExistingBlocksThenReturnsEndOfStream() {
        val accumulator = PcmAccumulator(sampleRate = 1000, capacitySamples = 100)
        val sensor = PcmSafetySensor(50)
        accumulator.write(PcmAccumulator.Block(floatArrayOf(1f, 2f), 1L, 1L)) { false }
        accumulator.finish()

        assertTrue(accumulator.awaitStart(sensor) { false })
        assertArrayEquals(floatArrayOf(1f, 2f), accumulator.readNext { false }!!.samples, 0f)
        assertNull(accumulator.readNext { false })
        assertTrue(accumulator.isFinished())
    }

    @Test
    fun cancelClearsBufferedPcmAndWakesConsumer() {
        val accumulator = PcmAccumulator(sampleRate = 1000, capacitySamples = 100)
        accumulator.write(PcmAccumulator.Block(floatArrayOf(1f, 2f), 1L, 1L)) { false }
        accumulator.cancel()

        assertEquals(0, accumulator.bufferedSamples())
        assertFalse(accumulator.awaitStart(PcmSafetySensor(1)) { false })
        assertNull(accumulator.readNext { false })
    }
}
