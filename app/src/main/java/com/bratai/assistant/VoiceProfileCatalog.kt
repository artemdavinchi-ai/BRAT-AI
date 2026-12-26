package com.bratai.assistant

/**
 * Built-in profile identities. These are available independently of whether
 * their concrete synthesis models have been installed.
 */
object VoiceProfileCatalog {
    const val DEFAULT_PROFILE_ID = "leon"

    val profiles: List<VoiceProfile> = listOf(
        VoiceProfile(
            id = "leon",
            displayName = "Leon",
            description = "Male, low-to-medium-low velvety baritone, subtle natural rasp, calm, warm and confident."
        ),
        VoiceProfile(
            id = "amelia",
            displayName = "Amelia",
            description = "Female, soft, warm, natural, calm and friendly."
        ),
        VoiceProfile(
            id = "yana",
            displayName = "Yana",
            description = "Mature female voice, composed, intelligent and businesslike, confident without sounding cold."
        ),
        VoiceProfile(
            id = "tessa",
            displayName = "Tessa",
            description = "High, bright, expressive and emotionally animated voice with a playful anime-like delivery."
        )
    )

    fun createManager(): VoiceProfileManager =
        VoiceProfileManager(profiles, DEFAULT_PROFILE_ID)
}
