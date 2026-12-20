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
    /** Conservative bounds used only by the isolated diagnostic smoke test. */
    fun boundedForDiagnosticText(text: String): QwenSamplingParameters {
        val codePoints = text.codePointCount(0, text.length).coerceAtLeast(1)
        val textBound = (codePoints * DIAGNOSTIC_TOKENS_PER_CODE_POINT).coerceIn(
            DIAGNOSTIC_MIN_TOKENS, DIAGNOSTIC_MAX_TOKENS
        )
        return copy(maxNewTokens = minOf(maxNewTokens, textBound))
    }

    companion object {
        private const val DIAGNOSTIC_TOKENS_PER_CODE_POINT = 2
        private const val DIAGNOSTIC_MIN_TOKENS = 64
        private const val DIAGNOSTIC_MAX_TOKENS = 512
        private const val DIAGNOSTIC_BASE_TIMEOUT_MS = 20_000L
        private const val DIAGNOSTIC_TIMEOUT_PER_CODE_POINT_MS = 240L
        private const val DIAGNOSTIC_MAX_TIMEOUT_MS = 90_000L

        fun diagnosticTimeoutMs(text: String): Long {
            val codePoints = text.codePointCount(0, text.length).coerceAtLeast(1)
            return (DIAGNOSTIC_BASE_TIMEOUT_MS + codePoints * DIAGNOSTIC_TIMEOUT_PER_CODE_POINT_MS)
                .coerceAtMost(DIAGNOSTIC_MAX_TIMEOUT_MS)
        }
    }

    init {
        require(seed in -1L..0xFFFF_FFFFL) { "Seed must be -1 (random) or a 32-bit unsigned integer" }
        require(temperature in 0.0001f..2f && subtalkerTemperature in 0.0001f..2f)
        require(topK >= 0 && subtalkerTopK >= 0)
        require(topP in 0.0001f..1f && subtalkerTopP in 0.0001f..1f)
        require(repetitionPenalty in 1f..2f)
        require(maxNewTokens in 1..8192)
    }
}
