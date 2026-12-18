package com.bratai.assistant

import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicInteger

class SherpaPiperOnnxRuntimeTest {

    @Test
    fun preparesVitsModelAndPassesPhonemeCodepointsToSherpa() {
        val directory = createModelDirectory()
        val phonemizer = FakePhonemizer(arrayOf(intArrayOf(), intArrayOf(42, 43, 44)))
        val factory = FakeFactory()
        val runtime = SherpaPiperOnnxRuntime(phonemizer, factory)

        try {
            runtime.prepare(model(directory))
            runtime.prepare(model(directory))

            assertEquals(1, factory.created)
            assertEquals(
                File(directory, "ru_RU-denis-medium.onnx").canonicalPath,
                factory.lastConfig!!.model.vits.model
            )
            assertEquals(
                File(directory, "tokens.txt").canonicalPath,
                factory.lastConfig!!.model.vits.tokens
            )

            val audio = runtime.synthesize("Привет, БРАТ", NeverCancelled)
            assertEquals("", factory.engine!!.lastText)
            assertArrayEquals(
                intArrayOf(42, 43, 44),
                factory.engine!!.lastConfig!!.phonemeCodepoints!![0]
            )
            assertEquals("ru", phonemizer.lastVoice)
            assertEquals(22050, audio.sampleRate)
            assertEquals(3, audio.samples.size)
        } finally {
            runtime.release()
            directory.deleteRecursively()
        }

        assertTrue(factory.engine!!.released)
    }

    @Test
    fun refusesToGenerateWhenPhonemizerReturnsOnlyEmptySentences() {
        val directory = createModelDirectory()
        val factory = FakeFactory()
        val runtime = SherpaPiperOnnxRuntime(
            FakePhonemizer(arrayOf(intArrayOf(), intArrayOf())),
            factory
        )

        try {
            runtime.prepare(model(directory))
            assertThrows(IllegalArgumentException::class.java) {
                runtime.synthesize("Текст без фонем", NeverCancelled)
            }
            assertFalse(factory.engine!!.generated)
        } finally {
            runtime.release()
            directory.deleteRecursively()
        }
    }

    @Test
    fun cancellationIsPassedToSherpaAndSuppressesReturnedAudio() {
        val directory = createModelDirectory()
        val factory = FakeFactory()
        val runtime = SherpaPiperOnnxRuntime(
            FakePhonemizer(arrayOf(intArrayOf(1, 2))),
            factory
        )

        try {
            runtime.prepare(model(directory))
            assertThrows(CancellationException::class.java) {
                runtime.synthesize("Отмени", CancelDuringGeneration)
            }
            assertEquals(0, factory.engine!!.callbackResult)
        } finally {
            runtime.release()
            directory.deleteRecursively()
        }
    }

    @Test
    fun rejectsMissingRuntimeFilesBeforeCreatingNativeEngine() {
        val directory = createModelDirectory()
        File(directory, "tokens.txt").delete()
        val factory = FakeFactory()
        val runtime = SherpaPiperOnnxRuntime(
            FakePhonemizer(arrayOf(intArrayOf(1))),
            factory
        )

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
        val directory = Files.createTempDirectory("brat-piper-test").toFile()
        File(directory, "ru_RU-denis-medium.onnx").writeText("fixture")
        File(directory, "tokens.txt").writeText("fixture")
        return directory
    }

    private fun model(directory: File) = VoiceModelDescriptor(
        id = "piper-denis-test",
        profileId = "leon",
        runtimeId = SherpaPiperOnnxRuntime.RUNTIME_ID,
        version = "test",
        installState = VoiceModelInstallState.READY,
        delivery = VoiceModelDelivery.IMPORTED,
        modelLocation = directory.absolutePath,
        runtimeConfiguration = SherpaPiperRuntimeConfiguration(
            modelFile = "ru_RU-denis-medium.onnx",
            tokensFile = "tokens.txt",
            phonemizerVoice = "ru"
        )
    )

    private object NeverCancelled : VoiceCancellationSignal {
        override fun isCancelled() = false
    }

    private object CancelDuringGeneration : VoiceCancellationSignal {
        private val checks = AtomicInteger(0)
        override fun isCancelled() = checks.incrementAndGet() >= 2
    }

    private class FakePhonemizer(
        private val result: Array<IntArray>
    ) : PiperPhonemizer {
        var initialized = false
        var lastVoice: String? = null

        override fun initialize() {
            initialized = true
        }

        override fun phonemize(text: String, voice: String): Array<IntArray> {
            check(initialized)
            lastVoice = voice
            return result
        }
    }

    private class FakeFactory : SherpaTtsFactory {
        var created = 0
        var lastConfig: OfflineTtsConfig? = null
        var engine: FakeEngine? = null

        override fun create(config: OfflineTtsConfig): SherpaTtsEngine {
            created++
            lastConfig = config
            return FakeEngine().also { engine = it }
        }
    }

    private class FakeEngine : SherpaTtsEngine {
        var released = false
        var generated = false
        var callbackResult = -1
        var lastText: String? = null
        var lastConfig: GenerationConfig? = null

        override fun generate(
            text: String,
            config: GenerationConfig,
            callback: (FloatArray) -> Int
        ): SherpaGeneratedAudio {
            generated = true
            lastText = text
            lastConfig = config
            callbackResult = callback(floatArrayOf(0.1f))
            return SherpaGeneratedAudio(floatArrayOf(0.1f, 0.2f, 0.3f), 22050)
        }

        override fun release() {
            released = true
        }
    }
}
