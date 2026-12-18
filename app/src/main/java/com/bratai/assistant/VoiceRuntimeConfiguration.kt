package com.bratai.assistant

/**
 * Runtime-specific implementation details belong to the concrete model
 * descriptor, not to voice profiles or calling mechanisms.
 */
sealed interface VoiceRuntimeConfiguration

data class SherpaSupertonicRuntimeConfiguration(
    val languageCode: String = "ru",
    val speakerId: Int = 5,
    val speed: Float = 1.0f,
    val numSteps: Int = 8,
    val numThreads: Int = 2,
    val durationPredictorFile: String = "duration_predictor.int8.onnx",
    val textEncoderFile: String = "text_encoder.int8.onnx",
    val vectorEstimatorFile: String = "vector_estimator.int8.onnx",
    val vocoderFile: String = "vocoder.int8.onnx",
    val ttsJsonFile: String = "tts.json",
    val unicodeIndexerFile: String = "unicode_indexer.bin",
    val voiceStyleFile: String = "voice.bin"
) : VoiceRuntimeConfiguration {
    init {
        require(languageCode.isNotBlank()) { "Language code must not be blank" }
        require(speakerId in 0..9) { "Supertonic speaker id must be between 0 and 9" }
        require(speed > 0f && speed.isFinite()) { "Speech speed must be finite and positive" }
        require(numSteps in 1..32) { "Supertonic numSteps must be between 1 and 32" }
        require(numThreads in 1..8) { "Thread count must be between 1 and 8" }

        listOf(
            durationPredictorFile,
            textEncoderFile,
            vectorEstimatorFile,
            vocoderFile,
            ttsJsonFile,
            unicodeIndexerFile,
            voiceStyleFile
        ).forEach { fileName ->
            require(fileName.isNotBlank()) { "Model file name must not be blank" }
            require(!fileName.startsWith("/") && !fileName.startsWith("\\")) {
                "Model file names must be relative"
            }
            require(fileName.replace("\\", "/").split('/').none { it == ".." || it.isBlank() }) {
                "Model file names must not escape the model directory"
            }
        }
    }
}


/** Runtime inputs for a Piper VITS model running through Sherpa-ONNX 2.x. */
data class SherpaPiperRuntimeConfiguration(
    val modelFile: String,
    val tokensFile: String = "tokens.txt",
    val phonemizerVoice: String = "ru",
    val speakerId: Int = 0,
    val speed: Float = 1.0f,
    val numThreads: Int = 2
) : VoiceRuntimeConfiguration {
    init {
        require(modelFile.isNotBlank()) { "Piper model file must not be blank" }
        require(tokensFile.isNotBlank()) { "Piper tokens file must not be blank" }
        require(phonemizerVoice.isNotBlank()) { "Piper phonemizer voice must not be blank" }
        require(speakerId >= 0) { "Piper speaker id must not be negative" }
        require(speed > 0f && speed.isFinite()) { "Speech speed must be finite and positive" }
        require(numThreads in 1..8) { "Thread count must be between 1 and 8" }

        listOf(modelFile, tokensFile).forEach { fileName ->
            require(!fileName.startsWith("/") && !fileName.startsWith("\\")) {
                "Piper model file names must be relative"
            }
            require(fileName.replace("\\", "/").split('/').none { it == ".." || it.isBlank() }) {
                "Piper model file names must not escape the model directory"
            }
        }
    }
}
