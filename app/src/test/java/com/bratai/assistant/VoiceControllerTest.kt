package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class VoiceControllerTest {

    private val leon = VoiceProfile("leon", "Leon", "Test voice")
    private val amelia = VoiceProfile("amelia", "Amelia", "Test voice")

    @Test
    fun controllerSynthesizesWithTheModelForTheResolvedProfile() {
        val runtime = FakeRuntime()
        val playback = FakePlayback()
        val completed = CountDownLatch(1)
        val updates = mutableListOf<VoiceRequestUpdate>()
        val controller = VoiceController(
            VoiceProfileManager(listOf(leon, amelia), "leon"),
            VoiceModelRegistry(listOf(readyModel("leon-model", "leon"))),
            runtime,
            playback
        )

        try {
            controller.speak("Привет", "speaker") {
                synchronized(updates) { updates.add(it) }
                if (it.state == VoiceRequestState.COMPLETED) completed.countDown()
            }

            assertTrue("Speech did not complete", completed.await(3, TimeUnit.SECONDS))
            assertEquals("leon-model", runtime.preparedModel.get()?.id)
            assertTrue(playback.played.get())
            assertEquals(
                VoiceRequestState.COMPLETED,
                synchronized(updates) { updates.last().state }
            )
        } finally {
            controller.close()
        }
    }

    @Test
    fun controllerStartsPlaybackOnFirstStreamingPcmChunk() {
        val runtime = object : FakeRuntime(), VoiceStreamingSynthesisRuntime {
            override fun synthesizeStreaming(
                text: String,
                cancellation: VoiceCancellationSignal,
                onChunk: (FloatArray) -> Boolean
            ): QwenStreamingStats {
                val samples = floatArrayOf(0.1f, 0.2f, 0.3f)
                check(onChunk(samples))
                return QwenStreamingStats(3L, 1L, 35L, 120L)
            }
        }
        val completed = CountDownLatch(1)
        val states = mutableListOf<VoiceRequestState>()
        val streamingPlayback = object : VoiceAudioPlayback, StreamingVoiceAudioPlayback {
            override fun play(audio: VoiceAudio, onCompleted: () -> Unit, onError: (Throwable) -> Unit) {
                onCompleted()
            }
            override fun stop() = Unit
            override fun release() = Unit
            override fun beginStream(
                sampleRate: Int,
                traceId: String?,
                onPlaybackStarted: () -> Unit,
                onCompleted: () -> Unit,
                onError: (Throwable) -> Unit
            ): VoiceAudioStream = object : VoiceAudioStream {
                var sampleCount = 0
                override fun write(samples: FloatArray): Boolean {
                    sampleCount += samples.size
                    return true
                }
                override fun finish() {
                    assertEquals(24_000, sampleRate)
                    assertEquals(3, sampleCount)
                    onPlaybackStarted()
                    onCompleted()
                }
                override fun cancel() = Unit
            }
        }
        val controller = VoiceController(
            VoiceProfileManager(listOf(leon), "leon"),
            VoiceModelRegistry(listOf(readyModel("leon-model", "leon"))),
            runtime,
            streamingPlayback
        )

        try {
            controller.speak("Проверка потоковой речи", "speaker") {
                synchronized(states) { states.add(it.state) }
                if (it.state == VoiceRequestState.COMPLETED) completed.countDown()
            }
            assertTrue("Streaming request did not complete", completed.await(3, TimeUnit.SECONDS))
            assertTrue(states.contains(VoiceRequestState.PLAYING))
            assertEquals(VoiceRequestState.COMPLETED, states.last())
        } finally {
            controller.close()
        }
    }

    @Test
    fun unavailableSelectedProfileDoesNotFallBackToAnotherVoice() {
        val runtime = FakeRuntime()
        val failed = CountDownLatch(1)
        val failure = AtomicReference<VoiceRequestUpdate?>()
        val controller = VoiceController(
            VoiceProfileManager(listOf(leon, amelia), "amelia"),
            VoiceModelRegistry(listOf(readyModel("leon-model", "leon"))),
            runtime,
            FakePlayback()
        )

        try {
            controller.speak("Привет", "speaker") {
                if (it.state == VoiceRequestState.FAILED) {
                    failure.set(it)
                    failed.countDown()
                }
            }

            assertTrue("Failure was not reported", failed.await(3, TimeUnit.SECONDS))
            assertEquals(VoiceRequestFailure.MODEL_NOT_REGISTERED, failure.get()?.failure)
            assertFalse(runtime.preparedModel.get() != null)
        } finally {
            controller.close()
        }
    }

    @Test
    fun stopCancelsSynthesisAndPlayback() {
        val runtime = BlockingRuntime()
        val playback = FakePlayback()
        val cancelled = CountDownLatch(1)
        val lastUpdate = AtomicReference<VoiceRequestUpdate?>()
        val controller = VoiceController(
            VoiceProfileManager(listOf(leon), "leon"),
            VoiceModelRegistry(listOf(readyModel("leon-model", "leon"))),
            runtime,
            playback
        )

        try {
            controller.speak("Длинная фраза", "speaker") {
                lastUpdate.set(it)
                if (it.state == VoiceRequestState.CANCELLED) cancelled.countDown()
            }

            assertTrue("Synthesis did not start", runtime.started.await(3, TimeUnit.SECONDS))
            controller.stop()

            assertTrue("Cancellation was not reported", cancelled.await(1, TimeUnit.SECONDS))
            assertEquals(VoiceRequestState.CANCELLED, lastUpdate.get()?.state)
            assertTrue(runtime.cancelled.get())
            assertTrue(playback.stopped.get())
            assertFalse(playback.played.get())
        } finally {
            controller.close()
        }
    }

    @Test
    fun stopFromPlayingStateCallbackPreventsPlaybackStart() {
        val runtime = FakeRuntime()
        val playback = FakePlayback()
        val cancelled = CountDownLatch(1)
        lateinit var controller: VoiceController
        controller = VoiceController(
            VoiceProfileManager(listOf(leon), "leon"),
            VoiceModelRegistry(listOf(readyModel("leon-model", "leon"))),
            runtime,
            playback
        )

        try {
            controller.speak("Привет", "speaker") {
                if (it.state == VoiceRequestState.PLAYING) {
                    controller.stop()
                }
                if (it.state == VoiceRequestState.CANCELLED) {
                    cancelled.countDown()
                }
            }

            assertTrue("Cancellation was not reported", cancelled.await(3, TimeUnit.SECONDS))
            // The PLAYING callback stops synchronously before startPlayback acquires
            // commandLock. The cancelled operation must never reach the audio device.
            assertFalse(playback.played.get())
            assertTrue(playback.stopped.get())
        } finally {
            controller.close()
        }
    }

    private fun readyModel(id: String, profileId: String) = VoiceModelDescriptor(
        id = id,
        profileId = profileId,
        runtimeId = "test-runtime",
        version = "1",
        installState = VoiceModelInstallState.READY,
        delivery = VoiceModelDelivery.IMPORTED,
        modelLocation = "test/$id"
    )

    private open class FakeRuntime : VoiceSynthesisRuntime {
        override val runtimeId = "test-runtime"
        val preparedModel = AtomicReference<VoiceModelDescriptor?>()
        val cancelled = AtomicBoolean(false)

        override fun prepare(model: VoiceModelDescriptor) {
            preparedModel.set(model)
        }

        override fun synthesize(
            text: String,
            cancellation: VoiceCancellationSignal
        ): VoiceAudio = VoiceAudio(floatArrayOf(0.1f, 0.2f), 22050)

        override fun cancelCurrent() {
            cancelled.set(true)
        }

        override fun release() {}
    }

    private class BlockingRuntime : FakeRuntime() {
        val started = CountDownLatch(1)
        private val releaseSynthesis = CountDownLatch(1)

        override fun synthesize(
            text: String,
            cancellation: VoiceCancellationSignal
        ): VoiceAudio {
            started.countDown()
            while (!cancellation.isCancelled()) {
                releaseSynthesis.await(20, TimeUnit.MILLISECONDS)
            }
            throw java.util.concurrent.CancellationException()
        }

        override fun cancelCurrent() {
            super.cancelCurrent()
            releaseSynthesis.countDown()
        }
    }

    private class FakePlayback : VoiceAudioPlayback {
        val played = AtomicBoolean(false)
        val stopped = AtomicBoolean(false)

        override fun play(
            audio: VoiceAudio,
            onCompleted: () -> Unit,
            onError: (Throwable) -> Unit
        ) {
            played.set(true)
            onCompleted()
        }

        override fun stop() {
            stopped.set(true)
        }

        override fun release() {}
    }
}
