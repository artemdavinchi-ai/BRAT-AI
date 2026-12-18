package com.bratai.assistant

import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Sherpa-ONNX 2.0.4 runtime for Piper VITS models.
 *
 * Text is phonemized by Piper Phonemize and supplied to Sherpa as Unicode
 * codepoints. This is required by Sherpa 2.x, which no longer bundles the
 * Piper/eSpeak text frontend.
 */
class SherpaPiperOnnxRuntime(
    private val phonemizer: PiperPhonemizer,
    private val ttsFactory: SherpaTtsFactory = NativeSherpaTtsFactory()
) : VoiceSynthesisRuntime {

    override val runtimeId: String = RUNTIME_ID

    private val lifecycleLock = Any()
    private val generationCancelled = AtomicBoolean(false)

    private data class ActiveModelKey(
        val modelId: String,
        val modelVersion: String,
        val canonicalDirectory: String,
        val configuration: SherpaPiperRuntimeConfiguration
    )

    private var activeModelKey: ActiveModelKey? = null
    private var activeConfiguration: SherpaPiperRuntimeConfiguration? = null
    private var activeTts: SherpaTtsEngine? = null

    override fun prepare(model: VoiceModelDescriptor) {
        require(model.runtimeId == runtimeId) {
            "Model runtime ${model.runtimeId} is not supported by $runtimeId"
        }

        val configuration = model.runtimeConfiguration as? SherpaPiperRuntimeConfiguration
            ?: throw IllegalArgumentException(
                "Model ${model.id} has no Sherpa Piper runtime configuration"
            )

        val modelDirectory = File(
            model.modelLocation
                ?: throw IllegalArgumentException("Model directory is missing")
        ).canonicalFile

        require(modelDirectory.exists() && modelDirectory.isDirectory) {
            "Model directory does not exist: $modelDirectory"
        }

        val modelFile = resolveModelFile(modelDirectory, configuration.modelFile)
        val tokensFile = resolveModelFile(modelDirectory, configuration.tokensFile)

        // Initialize the shared eSpeak frontend before replacing a live engine.
        phonemizer.initialize()

        val modelKey = ActiveModelKey(
            modelId = model.id,
            modelVersion = model.version,
            canonicalDirectory = modelDirectory.path,
            configuration = configuration
        )

        val vitsConfiguration = OfflineTtsVitsModelConfig.builder()
            .setModel(modelFile)
            .setTokens(tokensFile)
            .build()

        val modelConfiguration = OfflineTtsModelConfig.builder()
            .setVits(vitsConfiguration)
            .setNumThreads(configuration.numThreads)
            .setDebug(false)
            .setProvider("cpu")
            .build()

        val sherpaConfiguration = OfflineTtsConfig.builder()
            .setModel(modelConfiguration)
            .setMaxNumSentences(1)
            .build()

        synchronized(lifecycleLock) {
            if (activeModelKey == modelKey && activeTts != null) return

            // Create first; if native initialization fails, keep the old engine.
            val replacement = ttsFactory.create(sherpaConfiguration)
            val previous = activeTts
            activeTts = replacement
            activeModelKey = modelKey
            activeConfiguration = configuration
            previous?.release()
        }
    }

    override fun synthesize(
        text: String,
        cancellation: VoiceCancellationSignal
    ): VoiceAudio {
        require(text.isNotBlank()) { "Text must not be blank" }

        return synchronized(lifecycleLock) {
            val tts = activeTts
                ?: throw IllegalStateException("Sherpa Piper runtime has not been prepared")
            val configuration = activeConfiguration
                ?: throw IllegalStateException("Sherpa Piper model configuration is missing")

            generationCancelled.set(false)

            val phonemeSentences = phonemizer.phonemize(
                text = text,
                voice = configuration.phonemizerVoice
            ).filter { it.isNotEmpty() }

            require(phonemeSentences.isNotEmpty()) {
                "Piper phonemizer returned no phonemes"
            }
            if (cancellation.isCancelled() || generationCancelled.get()) {
                throw CancellationException("Piper synthesis was cancelled")
            }

            val generationConfiguration = GenerationConfig().apply {
                sid = configuration.speakerId
                speed = configuration.speed
                phonemeCodepoints = phonemeSentences.toTypedArray()
            }

            // Empty text is intentional: Sherpa receives pre-phonemized codepoints.
            val generated = tts.generate(
                text = "",
                config = generationConfiguration,
                callback = {
                    if (cancellation.isCancelled() || generationCancelled.get()) 0 else 1
                }
            )

            if (cancellation.isCancelled() || generationCancelled.get()) {
                throw CancellationException("Piper synthesis was cancelled")
            }

            VoiceAudio(
                samples = generated.samples,
                sampleRate = generated.sampleRate
            )
        }
    }

    override fun cancelCurrent() {
        // Do not acquire lifecycleLock: stop must remain non-blocking during JNI generation.
        generationCancelled.set(true)
    }

    override fun release() {
        generationCancelled.set(true)
        synchronized(lifecycleLock) {
            val previous = activeTts
            activeTts = null
            activeModelKey = null
            activeConfiguration = null
            previous?.release()
        }
    }

    private fun resolveModelFile(root: File, relativePath: String): String {
        val candidate = File(root, relativePath).canonicalFile
        require(candidate.path.startsWith(root.path + File.separator)) {
            "Model file escapes its model directory: $relativePath"
        }
        require(candidate.isFile) {
            "Required Piper model file is missing: $relativePath"
        }
        return candidate.absolutePath
    }

    companion object {
        const val RUNTIME_ID = "sherpa-onnx-2.0.4-piper-vits"
    }
}
