package com.bratai.assistant

/** Explicit sampler values for reproducible Qwen diagnostics. */
data class QwenSamplingParameters(
    val seed: Long = -1L,
    val temperature: Float = 0.9f,
    val topK: Int = 50,
    val topP: Float = 1.0f,
    val repetitionPenalty: Float = 1.05f,
    val subtalkerTemperature: Float = 0.9f,
    val subtalkerTopK: Int = 50,
    val subtalkerTopP: Float = 1.0f,
    val maxNewTokens: Int = 2048
) {
    init {
        require(seed >= -1L) { "Seed must be -1 (upstream random) or non-negative" }
        require(temperature >= 0f && subtalkerTemperature >= 0f)
        require(topK >= 0 && subtalkerTopK >= 0)
        require(topP in 0f..1f && subtalkerTopP in 0f..1f)
        require(repetitionPenalty > 0f)
        require(maxNewTokens > 0)
    }
}
