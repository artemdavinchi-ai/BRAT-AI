package com.bratai.assistant

import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.CancellationException

class SherpaOnnxRuntimeTest {

    @Test
    fun preparesAndReusesTheSelectedSupertonicModel() {
        val directory = createModelDirectory()
        val factory = FakeFactory()
        val runtime = SherpaOnnxRuntime(factory)
        val model = model(directory)

        try {
            runtime.prepare(model)
            runtime.prepare(model)

            assertEquals(1, factory.created)
            val sherpaModel = factory.lastConfig!!.model.supertonic
            assertEquals(
                File(directory, "duration_predictor.int8.onnx").canonicalPath,
                sherpaModel.durationPredictor
            )
            assertEquals(
                File(directory, "voice.bin").canonicalPath,
                sherpaModel.voiceStyle
            )

            val audio = runtime.synthesize("Проверка синтеза", NeverCancelled)
            assertEquals(24000, audio.sampleRate)
            assertEquals(3, audio.samples.size)
        } finally {
            runtime.release()
            directory.deleteRecursively()
        }

        assertTrue(factory.lastEngine!!.released)
    }

    @Test
    fun releaseWaitsForGenerationBeforeFreeingNativeEngine() {
        val directory = createModelDirectory()
        val factory = FakeFactory()
        val runtime = SherpaOnnxRuntime(factory)
        val generationEntered = CountDownLatch(1)
        val allowGenerationToFinish = CountDownLatch(1)
        val generationExited = CountDownLatch(1)
        val generationFailure = AtomicReference<Throwable?>()

        try {
            runtime.prepare(model(directory))
            val engine = factory.lastEngine!!
            engine.onGenerate = {
                generationEntered.countDown()
                check(allowGenerationToFinish.await(2, TimeUnit.SECONDS))
            }
            engine.onGenerateFinished = { generationExited.countDown() }

            val generationThread = Thread {
                try {
                    runtime.synthesize("Проверка жизненного цикла", NeverCancelled)
                } catch (error: Throwable) {
                    generationFailure.set(error)
                }
            }
            generationThread.start()
            assertTrue(generationEntered.await(2, TimeUnit.SECONDS))
            runtime.cancelCurrent()

            val releaseFinished = CountDownLatch(1)
            val releaseThread = Thread {
                runtime.release()
                releaseFinished.countDown()
            }
            releaseThread.start()

            assertFalse(releaseFinished.await(100, TimeUnit.MILLISECONDS))
            assertFalse(engine.released)

            allowGenerationToFinish.countDown()
            assertTrue(generationExited.await(2, TimeUnit.SECONDS))
            assertTrue(releaseFinished.await(2, TimeUnit.SECONDS))
            generationThread.join(2000)
            releaseThread.join(2000)

            assertTrue(engine.released)
            assertTrue(
                generationFailure.get() is CancellationException
            )
        } finally {
            allowGenerationToFinish.countDown()
            runtime.release()
            directory.deleteRecursively()
        }
    }

    @Test
    fun failedReplacementKeepsPreviouslyPreparedEngineUsable() {
        val directory = createModelDirectory()
        val factory = FakeFactory()
        val runtime = SherpaOnnxRuntime(factory)

        try {
            runtime.prepare(model(directory))
            val originalEngine = factory.lastEngine!!
            factory.failNextCreate = true

            assertThrows(IllegalStateException::class.java) {
                runtime.prepare(model(directory).copy(id = "replacement-model"))
            }

            val audio = runtime.synthesize("Продолжаем со старой моделью", NeverCancelled)
            assertEquals(24000, audio.sampleRate)
            assertEquals(1, factory.created)
            assertFalse(originalEngine.released)
            assertTrue(factory.lastEngine === originalEngine)
        } finally {
            runtime.release()
            directory.deleteRecursively()
        }
    }

    @Test
    fun reportsCancellationThroughSherpaCallback() {
        val directory = createModelDirectory()
        val factory = FakeFactory()
        val runtime = SherpaOnnxRuntime(factory)

        try {
            runtime.prepare(model(directory))
            assertThrows(CancellationException::class.java) {
                runtime.synthesize("Отмени синтез", AlwaysCancelled)
            }
            assertEquals(0, factory.lastEngine!!.callbackResult)
        } finally {
            runtime.release()
            directory.deleteRecursively()
        }
    }

    @Test
    fun refusesToInitializeWhenARequiredModelFileIsMissing() {
        val directory = createModelDirectory()
        File(directory, "voice.bin").delete()
        val factory = FakeFactory()
        val runtime = SherpaOnnxRuntime(factory)

        try {
            assertThrows(IllegalArgumentException::class.java) {
                runtime.prepare(model(directory))
            }
            assertEquals(0, factory.created)
        } finally {
            runtime.release()
            directory.deleteRecursively()
        }
    }

    private fun createModelDirectory(): File {
        val directory = Files.createTempDirectory("brat-sherpa-test").toFile()
        listOf(
            "duration_predictor.int8.onnx",
            "text_encoder.int8.onnx",
            "vector_estimator.int8.onnx",
            "vocoder.int8.onnx",
            "tts.json",
            "unicode_indexer.bin",
            "voice.bin"
        ).forEach { File(directory, it).writeText("fixture") }
        return directory
    }

    private fun model(directory: File) = VoiceModelDescriptor(
        id = "supertonic-test",
        profileId = "leon",
        runtimeId = SherpaOnnxRuntime.RUNTIME_ID,
        version = "test",
        installState = VoiceModelInstallState.READY,
        delivery = VoiceModelDelivery.IMPORTED,
        modelLocation = directory.absolutePath,
        runtimeConfiguration = SherpaSupertonicRuntimeConfiguration()
    )

    private object NeverCancelled : VoiceCancellationSignal {
        override fun isCancelled() = false
    }

    private object AlwaysCancelled : VoiceCancellationSignal {
        override fun isCancelled() = true
    }

    private class FakeFactory : SherpaTtsFactory {
        var created = 0
        var lastConfig: OfflineTtsConfig? = null
        var lastEngine: FakeEngine? = null
        var failNextCreate = false

        override fun create(config: OfflineTtsConfig): SherpaTtsEngine {
            if (failNextCreate) {
                failNextCreate = false
                throw IllegalStateException("Simulated native initialization failure")
            }
            created++
            lastConfig = config
            return FakeEngine().also { lastEngine = it }
        }
    }

    private class FakeEngine : SherpaTtsEngine {
        var released = false
        var callbackResult = -1
        var onGenerate: (() -> Unit)? = null
        var onGenerateFinished: (() -> Unit)? = null

        override fun generate(
            text: String,
            config: com.k2fsa.sherpa.onnx.GenerationConfig,
            callback: (FloatArray) -> Int
        ): SherpaGeneratedAudio {
            onGenerate?.invoke()
            callbackResult = callback(floatArrayOf(0.1f))
            onGenerateFinished?.invoke()
            return SherpaGeneratedAudio(floatArrayOf(0.1f, 0.2f, 0.3f), 24000)
        }

        override fun release() {
            released = true
        }
    }
}
