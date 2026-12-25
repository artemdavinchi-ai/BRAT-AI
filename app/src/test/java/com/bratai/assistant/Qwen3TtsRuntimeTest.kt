package com.bratai.assistant

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class Qwen3TtsRuntimeTest {
    @Test
    fun diagnosticSamplingBoundsTokenBudgetByInputLength() {
        val short = QwenSamplingParameters(seed = 42L).boundedForDiagnosticText("Как жизнь.")
        val long = QwenSamplingParameters(seed = 42L).boundedForDiagnosticText(
            "Привет! Как у тебя сегодня дела? Я тут немного задумался о наших планах."
        )
        assertEquals(64, short.maxNewTokens)
        assertEquals(144, long.maxNewTokens)
        assertEquals(22_400L, QwenSamplingParameters.diagnosticTimeoutMs("Как жизнь."))
    }

    @Test
    fun configurationPinsTheSelectedCustomVoiceCheckpoint() {
        val config = Qwen3TtsRuntimeConfiguration()

        assertEquals("qwen-talker-0.6b-customvoice-Q4_K_M.gguf", config.talkerModelFile)
        assertEquals("qwen-tokenizer-12hz-Q4_K_M.gguf", config.codecModelFile)
        assertEquals("russian", config.languageCode)
        assertEquals("ryan", config.speakerName)
        assertEquals(true, config.snakeNeonEnabled)
    }

    @Test
    fun rejectsBaseOrVoiceDesignTalker() {
        assertThrows(IllegalArgumentException::class.java) {
            Qwen3TtsRuntimeConfiguration(
                talkerModelFile = "qwen-talker-0.6b-base-Q4_K_M.gguf"
            )
        }
    }

    @Test
    fun rejectsUnsafeModelPaths() {
        assertThrows(IllegalArgumentException::class.java) {
            Qwen3TtsRuntimeConfiguration(talkerModelFile = "../outside.gguf")
        }
        assertThrows(IllegalArgumentException::class.java) {
            Qwen3TtsRuntimeConfiguration(codecModelFile = "/outside.gguf")
        }
    }

    @Test
    fun prepareVerifiesModelTypeLanguageAndSpeakerBeforeAcceptingHandle() {
        val root = createModelDirectory()
        val fake = FakeQwenNativeApi()
        val runtime = Qwen3TtsRuntime(fake)
        val model = descriptor(root)

        runtime.prepare(model)
        assertEquals("custom_voice", fake.modelType(1L))
        assertEquals(1, fake.initializeCalls)
        runtime.release()
    }

    @Test
    fun prepareRejectsWrongCheckpointAndReleasesIt() {
        val root = createModelDirectory()
        val fake = FakeQwenNativeApi(modelType = "base")
        val runtime = Qwen3TtsRuntime(fake)

        assertThrows(IllegalStateException::class.java) {
            runtime.prepare(descriptor(root))
        }
        assertEquals(1, fake.releaseCalls)
    }

    @Test
    fun changingSpeakerOnSameInstalledModelDoesNotReloadNativeWeights() {
        val root = createModelDirectory()
        val fake = FakeQwenNativeApi()
        val runtime = Qwen3TtsRuntime(fake)
        val first = descriptor(root)
        runtime.prepare(first)
        runtime.prepare(
            first.copy(
                runtimeConfiguration = Qwen3TtsRuntimeConfiguration(speakerName = "vivian")
            )
        )

        runtime.synthesize("Привет!", object : VoiceCancellationSignal {
            override fun isCancelled() = false
        })

        assertEquals(1, fake.initializeCalls)
        assertEquals("vivian", fake.lastSpeaker)
        runtime.release()
    }

    @Test
    fun switchingProfileOnSharedModelFilesReusesResidentNativeWeights() {
        val root = createModelDirectory()
        val fake = FakeQwenNativeApi()
        val runtime = Qwen3TtsRuntime(fake)
        val leon = descriptor(root)
        runtime.prepare(leon)
        runtime.prepare(
            leon.copy(
                id = "${Qwen3TtsModelCatalog.MODEL_ID}-amelia",
                profileId = "amelia",
                runtimeConfiguration = Qwen3TtsRuntimeConfiguration(speakerName = "vivian")
            )
        )

        runtime.synthesize("Привет!", object : VoiceCancellationSignal {
            override fun isCancelled() = false
        })

        assertEquals(1, fake.initializeCalls)
        assertEquals("vivian", fake.lastSpeaker)
        runtime.release()
    }

    @Test
    fun changingSnakeNeonModeOnSameModelDoesNotReloadNativeWeights() {
        val root = createModelDirectory()
        val fake = FakeQwenNativeApi()
        val runtime = Qwen3TtsRuntime(fake)
        val model = descriptor(root)
        runtime.prepare(model)
        runtime.prepare(
            model.copy(
                runtimeConfiguration = Qwen3TtsRuntimeConfiguration(snakeNeonEnabled = false)
            )
        )

        runtime.synthesize("Проверка SnakeBeta OFF", object : VoiceCancellationSignal {
            override fun isCancelled() = false
        })

        assertEquals(1, fake.initializeCalls)
        assertEquals(false, fake.lastSnakeNeonEnabled)
        runtime.release()
    }

    @Test
    fun changingCpuThreadPolicyReinitializesNativeBackend() {
        val root = createModelDirectory()
        val fake = FakeQwenNativeApi()
        val runtime = Qwen3TtsRuntime(fake)
        val automatic = descriptor(root)
        runtime.prepare(automatic)
        runtime.prepare(
            automatic.copy(
                runtimeConfiguration = Qwen3TtsRuntimeConfiguration(cpuThreads = 8)
            )
        )

        assertEquals(2, fake.initializeCalls)
        assertEquals(1, fake.releaseCalls)
        runtime.release()
    }

    @Test
    fun switchingToUnsupportedProfileSpeakerIsRejectedWithoutReloadingModel() {
        val root = createModelDirectory()
        val fake = FakeQwenNativeApi()
        val runtime = Qwen3TtsRuntime(fake)
        val leon = descriptor(root)
        runtime.prepare(leon)

        assertThrows(IllegalStateException::class.java) {
            runtime.prepare(
                leon.copy(
                    id = "${Qwen3TtsModelCatalog.MODEL_ID}-unsupported",
                    profileId = "unsupported",
                    runtimeConfiguration = Qwen3TtsRuntimeConfiguration(speakerName = "missing")
                )
            )
        }

        assertEquals(1, fake.initializeCalls)
        assertEquals(0, fake.releaseCalls)
        runtime.release()
    }

    @Test
    fun synthesizeReturnsQwenTwentyFourKhzPcm() {
        val root = createModelDirectory()
        val fake = FakeQwenNativeApi()
        val runtime = Qwen3TtsRuntime(fake)
        runtime.prepare(descriptor(root))

        val audio = runtime.synthesize("Привет, Артём!", object : VoiceCancellationSignal {
            override fun isCancelled() = false
        })

        assertEquals(24_000, audio.sampleRate)
        assertEquals(3, audio.samples.size)
        // Production VoiceSynthesisRuntime path keeps the original unbounded defaults;
        // diagnostic-only safeguards must never leak into ordinary synthesis.
        assertEquals(2048, fake.lastSampling?.maxNewTokens)
        assertEquals(0L, fake.lastMaxDurationMs)
        assertEquals(true, fake.lastSnakeNeonEnabled)
        runtime.release()
    }


    @Test
    fun streamingSynthesisForwardsPcmChunksAndReportsCounts() {
        val root = createModelDirectory()
        val fake = FakeQwenNativeApi()
        val runtime = Qwen3TtsRuntime(fake)
        runtime.prepare(descriptor(root))
        var receivedSamples = 0
        var receivedChunks = 0

        val stats = runtime.synthesizeStreaming(
            "Потоковая проверка",
            object : VoiceCancellationSignal { override fun isCancelled() = false }
        ) { chunk ->
            receivedSamples += chunk.size
            receivedChunks++
            true
        }

        assertEquals(3, receivedSamples)
        assertEquals(1, receivedChunks)
        assertEquals(3L, stats.sampleCount)
        assertEquals(1L, stats.chunkCount)
        runtime.release()
    }

    @Test
    fun streamingSynthesisPassesSnakeNeonOffModeToNativeApi() {
        val root = createModelDirectory()
        val fake = FakeQwenNativeApi()
        val runtime = Qwen3TtsRuntime(fake)
        runtime.prepare(
            descriptor(root).copy(
                runtimeConfiguration = Qwen3TtsRuntimeConfiguration(snakeNeonEnabled = false)
            )
        )

        runtime.synthesizeStreaming(
            "Потоковая проверка SnakeBeta OFF",
            object : VoiceCancellationSignal { override fun isCancelled() = false }
        ) { true }

        assertEquals(false, fake.lastSnakeNeonEnabled)
        runtime.release()
    }

    @Test
    fun diagnosticSynthesisPassesFixedSeedAndSpeakerOverride() {
        val root = createModelDirectory()
        val fake = FakeQwenNativeApi()
        val runtime = Qwen3TtsRuntime(fake)
        runtime.prepare(descriptor(root))

        runtime.synthesizeDiagnostic(
            "Одна и та же фраза",
            object : VoiceCancellationSignal { override fun isCancelled() = false },
            QwenSamplingParameters(seed = 42L),
            speakerOverride = "vivian"
        )

        assertEquals("vivian", fake.lastSpeaker)
        assertEquals(42L, fake.lastSampling?.seed)
        assertEquals(64, fake.lastSampling?.maxNewTokens)
        assertEquals(QwenSamplingParameters.diagnosticTimeoutMs("Одна и та же фраза"), fake.lastMaxDurationMs)
        assertEquals(0.9f, fake.lastSampling?.temperature ?: -1f, 0.0001f)
        runtime.release()
    }

    private fun descriptor(directory: File) = VoiceModelDescriptor(
        id = "qwen3-tts-0.6b-customvoice-q4",
        profileId = "leon",
        runtimeId = Qwen3TtsRuntime.RUNTIME_ID,
        version = "q4_k_m",
        installState = VoiceModelInstallState.READY,
        delivery = VoiceModelDelivery.IMPORTED,
        modelLocation = directory.absolutePath,
        runtimeConfiguration = Qwen3TtsRuntimeConfiguration()
    )

    private fun createModelDirectory(): File {
        val root = createTempDir(prefix = "brat-qwen-test")
        File(root, "qwen-talker-0.6b-customvoice-Q4_K_M.gguf").writeBytes(byteArrayOf(1))
        File(root, "qwen-tokenizer-12hz-Q4_K_M.gguf").writeBytes(byteArrayOf(1))
        return root
    }

    private class FakeQwenNativeApi(
        private val modelType: String = "custom_voice"
    ) : QwenNativeApi {
        var initializeCalls = 0
        var releaseCalls = 0
        var lastSpeaker: String? = null
        var lastSampling: QwenSamplingParameters? = null
        var lastMaxDurationMs: Long = 0L
        var lastSnakeNeonEnabled: Boolean? = null

        override fun initialize(talkerPath: String, codecPath: String, cpuThreads: Int): Long {
            initializeCalls++
            return 1L
        }

        override fun modelType(handle: Long) = modelType
        override fun languages(handle: Long) = listOf("russian", "english")
        override fun speakers(handle: Long) = listOf("ryan", "vivian")

        override fun synthesize(
            handle: Long,
            text: String,
            language: String,
            speaker: String,
            instruction: String?,
            sampling: QwenSamplingParameters,
            snakeNeonEnabled: Boolean,
            maxDurationMs: Long
        ) = floatArrayOf(0.1f, 0.2f, 0.3f).also {
            lastSpeaker = speaker
            lastSampling = sampling
            lastMaxDurationMs = maxDurationMs
            lastSnakeNeonEnabled = snakeNeonEnabled
        }

        override fun cancel(handle: Long) = Unit

        override fun release(handle: Long) {
            releaseCalls++
        }
    }
}
