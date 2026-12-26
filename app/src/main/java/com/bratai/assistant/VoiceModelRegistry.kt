package com.bratai.assistant

enum class VoiceModelInstallState {
    NOT_INSTALLED,
    DOWNLOADING,
    VERIFYING,
    INSTALLING,
    READY,
    FAILED,
    CANCELLED
}

enum class VoiceModelDelivery {
    BUNDLED,
    DOWNLOADABLE,
    IMPORTED
}

/**
 * Metadata for one concrete model implementation of a voice profile.
 * The profile remains valid even when no model for it is installed.
 */
data class VoiceModelDescriptor(
    val id: String,
    val profileId: String,
    val runtimeId: String,
    val version: String,
    val installState: VoiceModelInstallState,
    val delivery: VoiceModelDelivery,
    val modelLocation: String? = null,
    val checksumSha256: String? = null,
    val runtimeConfiguration: VoiceRuntimeConfiguration? = null,
    val license: VoiceModelLicense? = null
) {
    init {
        require(id.isNotBlank()) { "Voice model id must not be blank" }
        require(profileId.isNotBlank()) { "Voice model profile id must not be blank" }
        require(runtimeId.isNotBlank()) { "Voice model runtime id must not be blank" }
        require(version.isNotBlank()) { "Voice model version must not be blank" }
        if (installState == VoiceModelInstallState.READY) {
            require(!modelLocation.isNullOrBlank()) {
                "A ready voice model must have a model location"
            }
        }
    }
}

sealed class VoiceModelLookup {
    data class Ready(val model: VoiceModelDescriptor) : VoiceModelLookup()
    data class NotReady(val models: List<VoiceModelDescriptor>) : VoiceModelLookup()
    object NotRegistered : VoiceModelLookup()
    object NotInstalled : VoiceModelLookup()
    data class Ambiguous(val models: List<VoiceModelDescriptor>) : VoiceModelLookup()
}

/**
 * Shared catalogue of concrete voice models.
 *
 * Resolution is intentionally strict: the registry never substitutes a
 * different profile and never arbitrarily chooses between multiple ready
 * models for the same profile.
 */
class VoiceModelRegistry(
    initialModels: Collection<VoiceModelDescriptor> = emptyList()
) {
    private val modelsById = linkedMapOf<String, VoiceModelDescriptor>()

    init {
        initialModels.forEach { register(it) }
    }

    @Synchronized
    fun register(model: VoiceModelDescriptor) {
        require(!modelsById.containsKey(model.id)) {
            "Voice model is already registered: ${model.id}"
        }
        modelsById[model.id] = model
    }

    @Synchronized
    fun update(model: VoiceModelDescriptor) {
        require(modelsById.containsKey(model.id)) {
            "Voice model is not registered: ${model.id}"
        }
        modelsById[model.id] = model
    }

    @Synchronized
    fun remove(modelId: String): VoiceModelDescriptor? = modelsById.remove(modelId)

    @Synchronized
    fun get(modelId: String): VoiceModelDescriptor? = modelsById[modelId]

    @Synchronized
    fun getAll(): List<VoiceModelDescriptor> = modelsById.values.toList()

    @Synchronized
    fun getForProfile(profileId: String): List<VoiceModelDescriptor> =
        modelsById.values.filter { it.profileId == profileId }

    @Synchronized
    fun resolveInstalled(profileId: String): VoiceModelLookup {
        val profileModels = getForProfile(profileId)
        if (profileModels.isEmpty()) return VoiceModelLookup.NotRegistered

        val readyModels = profileModels.filter {
            it.installState == VoiceModelInstallState.READY
        }

        return when {
            readyModels.size > 1 -> VoiceModelLookup.Ambiguous(readyModels)
            readyModels.size == 1 -> VoiceModelLookup.Ready(readyModels.single())
            profileModels.all {
                it.installState == VoiceModelInstallState.NOT_INSTALLED
            } -> VoiceModelLookup.NotInstalled
            else -> VoiceModelLookup.NotReady(profileModels)
        }
    }
}
