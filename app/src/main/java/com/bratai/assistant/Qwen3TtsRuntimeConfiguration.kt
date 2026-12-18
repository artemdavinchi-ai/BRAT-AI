package com.bratai.assistant

/**
 * Runtime configuration for the native GGML port of Qwen3-TTS.
 *
 * The model is deliberately pinned to the 0.6B CustomVoice family. The
 * talker and codec are separate GGUF files and must be installed together.
 */
data class Qwen3TtsRuntimeConfiguration(
    val talkerModelFile: String = "qwen-talker-0.6b-customvoice-Q4_K_M.gguf",
    val codecModelFile: String = "qwen-tokenizer-12hz-Q4_K_M.gguf",
    val languageCode: String = "russian",
    val speakerName: String = "ryan",
    val instruction: String? = null
) : VoiceRuntimeConfiguration {
    init {
        validateModelFileName(talkerModelFile)
        validateModelFileName(codecModelFile)
        require(talkerModelFile.contains("0.6b-customvoice", ignoreCase = true)) {
            "Qwen BRAT runtime requires the 0.6B CustomVoice talker, not Base or VoiceDesign"
        }
        require(languageCode.matches(Regex("[a-z]+"))) {
            "Qwen language must be a lowercase language name"
        }
        require(speakerName.matches(Regex("[a-z0-9_]+"))) {
            "Qwen speaker name must contain lowercase letters, digits or underscores"
        }
        require(instruction == null || instruction.length <= 1000) {
            "Qwen style instruction must not exceed 1000 characters"
        }
    }

    private fun validateModelFileName(fileName: String) {
        require(fileName.isNotBlank()) { "Qwen model file name must not be blank" }
        require(!fileName.startsWith("/") && !fileName.startsWith("\\")) {
            "Qwen model file names must be relative"
        }
        require(fileName.replace("\\", "/").split('/').none { it == ".." || it.isBlank() }) {
            "Qwen model file names must not escape the model directory"
        }
    }
}
