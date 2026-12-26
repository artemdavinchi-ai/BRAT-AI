package com.bratai.assistant

import java.util.ArrayDeque
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Bounded PCM storage between synthesis and AudioTrack consumption.
 *
 * The producer only waits when the configured sample capacity is exhausted.
 * The consumer reads independently and never controls synthesis.
 */
internal class PcmAccumulator(
    private val sampleRate: Int,
    private val capacitySamples: Int
) {
    internal data class Block(
        val samples: FloatArray,
        val producedAtNs: Long,
        val index: Long
    )

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val blocks = ArrayDeque<Block>()
    private var bufferedSamples = 0
    private var ended = false
    private var cancelled = false
    private var maxBufferedSamples = 0

    init {
        require(sampleRate > 0) { "Sample rate must be positive" }
        require(capacitySamples > 0) { "Accumulator capacity must be positive" }
    }

    fun write(block: Block, cancelledSignal: () -> Boolean): Boolean {
        require(block.samples.isNotEmpty()) { "PCM block must not be empty" }
        require(block.samples.size <= capacitySamples) { "PCM block exceeds accumulator capacity" }
        lock.lockInterruptibly()
        try {
            while (!cancelled && !ended && !cancelledSignal() &&
                bufferedSamples + block.samples.size > capacitySamples) {
                changed.await(100, TimeUnit.MILLISECONDS)
            }
            if (cancelled || ended || cancelledSignal()) return false
            blocks.addLast(block)
            bufferedSamples += block.samples.size
            if (bufferedSamples > maxBufferedSamples) maxBufferedSamples = bufferedSamples
            changed.signalAll()
            return true
        } finally {
            lock.unlock()
        }
    }

    /** Waits until the start sensor permits playback or the stream terminates. */
    fun awaitStart(sensor: PcmSafetySensor, cancelledSignal: () -> Boolean): Boolean {
        lock.lockInterruptibly()
        try {
            while (!cancelled && !cancelledSignal() &&
                !sensor.shouldStart(bufferedSamples, ended)) {
                changed.await(100, TimeUnit.MILLISECONDS)
            }
            return !cancelled && !cancelledSignal() && bufferedSamples > 0
        } finally {
            lock.unlock()
        }
    }

    fun readNext(cancelledSignal: () -> Boolean): Block? {
        lock.lockInterruptibly()
        try {
            while (blocks.isEmpty() && !ended && !cancelled && !cancelledSignal()) {
                changed.await(100, TimeUnit.MILLISECONDS)
            }
            if (cancelled || cancelledSignal() || blocks.isEmpty()) return null
            val block = blocks.removeFirst()
            bufferedSamples -= block.samples.size
            changed.signalAll()
            return block
        } finally {
            lock.unlock()
        }
    }

    fun finish() {
        lock.withLock {
            ended = true
            changed.signalAll()
        }
    }

    fun cancel() {
        lock.withLock {
            cancelled = true
            blocks.clear()
            bufferedSamples = 0
            changed.signalAll()
        }
    }

    fun signalWaiters() {
        lock.withLock { changed.signalAll() }
    }

    fun bufferedSamples(): Int = lock.withLock { bufferedSamples }
    fun bufferedMs(): Long = bufferedSamples().toLong() * 1000L / sampleRate
    fun queuedBlocks(): Int = lock.withLock { blocks.size }
    fun maxBufferedMs(): Long = lock.withLock { maxBufferedSamples.toLong() * 1000L / sampleRate }
    fun isFinished(): Boolean = lock.withLock { ended && blocks.isEmpty() }
}

/**
 * One-bit initial-start gate. It never touches AudioTrack or PCM ownership.
 */
internal class PcmSafetySensor(
    private val minimumStartSamples: Int
) {
    init {
        require(minimumStartSamples > 0) { "Start threshold must be positive" }
    }

    fun shouldStart(bufferedSamples: Int, endOfStream: Boolean): Boolean =
        bufferedSamples >= minimumStartSamples || (endOfStream && bufferedSamples > 0)
}
