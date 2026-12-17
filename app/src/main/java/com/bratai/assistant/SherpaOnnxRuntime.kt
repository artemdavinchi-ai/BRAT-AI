package com.bratai.assistant

import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

data class SherpaGeneratedAudio(
    val samples: FloatArray,
    val sampleRate: Int
)

interface SherpaTtsEngine {
    fun generate(
        text: String,
        config: GenerationConfig,
        callback: (FloatArray) -> Int
    ): SherpaGeneratedAudio

    fun release()
}

fun interface SherpaTtsFactory {
    fun create(config: OfflineTtsConfig): SherpaTtsEngine
}

/** Native Sherpa binding kept behind an injectable boundary for JVM tests. */
class NativeSherpaTtsFactory : SherpaTtsFactory {
    override fun create(config: OfflineTtsConfig): SherpaTtsEngine =
        NativeSherpaTtsEngine(config)
}

private class NativeSherpaTtsEngine(config: OfflineTtsConfig) : SherpaTtsEngine {
    private val tts = OfflineTts(config = config)

    override fun generate(
        text: String,
        config: GenerationConfig,
        callback: (FloatArray) -> Int
    ): SherpaGeneratedAudio {
        val audio = tts.generateWithConfigAndCallback(
            text = text,
            config = config,
            callback = callback
        )
        return SherpaGeneratedAudio(audio.samples, audio.sampleRate)
    }

    override fun release() {
        tts.free()
    }
}

/**
 * Sherpa-ONNX 2.0.4 adapter.
 *
 * Model-family details are supplied by the descriptor's runtime configuration.
 * No voice profile IDs or mechanism IDs are hard-coded in this class.
 */
class SherpaOnnxRuntime(
    private val ttsFactory: SherpaTtsFactory = NativeSherpaTtsFactory()
) : VoiceSynthesisRuntime {

    override val runtimeId: String = RUNTIME_ID

    private val lock = Any()
    private val generationCancelled = AtomicBoolean(false)

    private var activeModelId: String? = null
    private var activeConfiguration: SherpaSupertonicRuntimeConfiguration? = null
    private var activeTts: SherpaTtsEngine? = null

    override fun prepare(model: VoiceModelDescriptor) {
        require(model.runtimeId == runtimeId) {
            "Model runtime ${model.runtimeId} is not supported by $runtimeId"
        }

        val runtimeConfiguration = model.runtimeConfiguration
            as? SherpaSupertonicRuntimeConfiguration
            ?: throw IllegalArgumentException(
                "Model ${model.id} has no Sherpa Supertonic runtime configuration"
            )

        val modelDirectory = File(
            model.modelLocation
                ?: throw IllegalArgumentException("Model directory is missing")
        ).canonicalFile

        require(modelDirectory.exists() && modelDirectory.isDirectory) {
            "Model directory does not exist: $modelDirectory"
        }

        synchronized(lock) {
            if (activeModelId == model.id && activeTts != null) {
                return
            }

            activeTts?.release()
            activeTts = null
            activeModelId = null
            activeConfiguration = null

            val sherpaConfiguration = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    supertonic = OfflineTtsSupertonicModelConfig(
                        durationPredictor = resolveModelFile(
                            modelDirectory,
                            runtimeConfiguration.durationPredictorFile
                        ),
                        textEncoder = resolveModelFile(
                            modelDirectory,
                            runtimeConfiguration.textEncoderFile
                        ),
                        vectorEstimator = resolveModelFile(
                            modelDirectory,
                            runtimeConfiguration.vectorEstimatorFile
                        ),
                        vocoder = resolveModelFile(
                            modelDirectory,
                            runtimeConfiguration.vocoderFile
                        ),
                        ttsJson = resolveModelFile(
                            modelDirectory,
                            runtimeConfiguration.ttsJsonFile
                        ),
                        unicodeIndexer = resolveModelFile(
                            modelDirectory,
                            runtimeConfiguration.unicodeIndexerFile
                        ),
                        voiceStyle = resolveModelFile(
                            modelDirectory,
                            runtimeConfiguration.voiceStyleFile
                        )
                    ),
                    numThreads = runtimeConfiguration.numThreads,
                    debug = false,
                    provider = "cpu"
                )
            )

            activeTts = ttsFactory.create(sherpaConfiguration)
            activeModelId = model.id
            activeConfiguration = runtimeConfiguration
        }
    }

    override fun synthesize(
        text: String,
        cancellation: VoiceCancellationSignal
    ): VoiceAudio {
        require(text.isNotBlank()) { "Text must not be blank" }

        val (tts, configuration) = synchronized(lock) {
            val currentTts = activeTts
                ?: throw IllegalStateException("Sherpa runtime has not been prepared")
            val currentConfiguration = activeConfiguration
                ?: throw IllegalStateException("Sherpa model configuration is missing")
            currentTts to currentConfiguration
        }

        generationCancelled.set(false)

        val generationConfig = GenerationConfig(
            sid = configuration.speakerId,
            speed = configuration.speed,
            numSteps = configuration.numSteps,
            extra = mapOf("lang" to configuration.languageCode)
        )

        val generated = tts.generate(
            text = text,
            config = generationConfig,
            callback = {
                if (cancellation.isCancelled() || generationCancelled.get()) 0 else 1
            }
        )

        if (cancellation.isCancelled() || generationCancelled.get()) {
            throw CancellationException("Sherpa synthesis was cancelled")
        }

        return VoiceAudio(
            samples = generated.samples,
            sampleRate = generated.sampleRate
        )
    }

    override fun cancelCurrent() {
        generationCancelled.set(true)
    }

    override fun release() {
        generationCancelled.set(true)
        synchronized(lock) {
            activeTts?.release()
            activeTts = null
            activeModelId = null
            activeConfiguration = null
        }
    }

    private fun resolveModelFile(root: File, relativePath: String): String {
        val candidate = File(root, relativePath).canonicalFile
        val rootPrefix = root.path + File.separator

        require(candidate.path.startsWith(rootPrefix)) {
            "Model file escapes its model directory: $relativePath"
        }
        require(candidate.exists() && candidate.isFile) {
            "Required Sherpa model file is missing: $relativePath"
        }

        return candidate.absolutePath
    }

    companion object {
        const val RUNTIME_ID = "sherpa-onnx-2.0.4"
    }
}
