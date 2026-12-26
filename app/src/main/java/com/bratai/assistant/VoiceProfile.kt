package com.bratai.assistant

/**
 * Stable identity and user-facing description of a voice.
 *
 * A profile is independent from any concrete model: removing a model must
 * never remove the profile itself.
 */
data class VoiceProfile(
    val id: String,
    val displayName: String,
    val description: String
) {
    init {
        require(id.isNotBlank()) { "Voice profile id must not be blank" }
        require(displayName.isNotBlank()) { "Voice profile display name must not be blank" }
    }
}
