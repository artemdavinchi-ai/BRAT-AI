package com.bratai.assistant

/** Runtime configuration for the pinned 0.6B CustomVoice Safetensors package. */
data class Qwen3TtsRuntimeConfiguration(
    val talkerModelFile: String = "model.safetensors",
    val codecModelFile: String = "speech_tokenizer/model.safetensors",
    val languageCode: String = "russian",
    val speakerName: String = "ryan",
    val instruction: String? = null,
    /** 0 keeps upstream auto selection; 1..8 enables measured device-specific tuning. */
    val cpuThreads: Int = 0
) : VoiceRuntimeConfiguration {
    init {
        validateModelFileName(talkerModelFile)
        validateModelFileName(codecModelFile)
        require(talkerModelFile == "model.safetensors") {
            "Pure requires the main model.safetensors file from the pinned CustomVoice package"
        }
        require(codecModelFile == "speech_tokenizer/model.safetensors") {
            "Pure requires speech_tokenizer/model.safetensors from the same package"
        }
        require(languageCode.matches(Regex("[a-z]+"))) {
            "Qwen language must be a lowercase language name"
        }
        require(speakerName.matches(Regex("[a-z0-9_]+"))) {
            "Qwen speaker name must contain lowercase letters, digits or underscores"
        }
        require(cpuThreads in 0..8) {
            "Qwen CPU thread override must be 0 (auto) or between 1 and 8"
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
