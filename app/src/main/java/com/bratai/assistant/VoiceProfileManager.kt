package com.bratai.assistant

/**
 * Owns profile identity and profile assignment.
 *
 * This class deliberately knows nothing about model files, downloads,
 * synthesis, playback, or Android UI.
 */
class VoiceProfileManager(
    profiles: Collection<VoiceProfile>,
    defaultProfileId: String
) {
    private val profilesById: Map<String, VoiceProfile>
    private val mechanismAssignments = mutableMapOf<String, String>()

    private var currentDefaultProfileId: String

    init {
        require(profiles.isNotEmpty()) { "At least one voice profile is required" }

        val indexed = profiles.associateBy { it.id }
        require(indexed.size == profiles.size) { "Voice profile ids must be unique" }
        require(indexed.containsKey(defaultProfileId)) {
            "Default voice profile is not registered: $defaultProfileId"
        }

        profilesById = indexed
        currentDefaultProfileId = defaultProfileId
    }

    @Synchronized
    fun getProfiles(): List<VoiceProfile> = profilesById.values.toList()

    @Synchronized
    fun getProfile(profileId: String): VoiceProfile? = profilesById[profileId]

    @Synchronized
    fun getDefaultProfile(): VoiceProfile = profilesById.getValue(currentDefaultProfileId)

    @Synchronized
    fun setDefaultProfile(profileId: String) {
        requireKnownProfile(profileId)
        currentDefaultProfileId = profileId
    }

    @Synchronized
    fun assignProfile(mechanismId: String, profileId: String) {
        require(mechanismId.isNotBlank()) { "Mechanism id must not be blank" }
        requireKnownProfile(profileId)
        mechanismAssignments[mechanismId] = profileId
    }

    @Synchronized
    fun clearAssignment(mechanismId: String) {
        mechanismAssignments.remove(mechanismId)
    }

    @Synchronized
    fun getAssignedProfile(mechanismId: String): VoiceProfile? {
        val profileId = mechanismAssignments[mechanismId] ?: return null
        return profilesById[profileId]
    }

    @Synchronized
    fun resolveProfile(mechanismId: String): VoiceProfile {
        require(mechanismId.isNotBlank()) { "Mechanism id must not be blank" }
        val profileId = mechanismAssignments[mechanismId] ?: currentDefaultProfileId
        return profilesById.getValue(profileId)
    }

    private fun requireKnownProfile(profileId: String) {
        require(profilesById.containsKey(profileId)) {
            "Voice profile is not registered: $profileId"
        }
    }
}
