package com.bratai.assistant

/** Immutable Qwen 0.6B CustomVoice Safetensors package for Pure C. */
object Qwen3TtsModelCatalog {
    const val MODEL_ID = "qwen3-tts-0.6b-customvoice-pure"
    const val MODEL_VERSION = "pure-ef339be-model-84120d348217"

    private const val MODEL_REPOSITORY =
        "https://huggingface.co/Qwen/Qwen3-TTS-12Hz-0.6B-CustomVoice/resolve/84120d3482174bce7756cd4bed7a78a57286cbc6"

    private const val MAIN_SHA256 =
        "bc3c7e785eb961179c25450d1acff03f839e0002f2f3a5aeb67b5735c0fa2adb"
    private const val SPEECH_SHA256 =
        "836b7b357f5ea43e889936a3709af68dfe3751881acefe4ecf0dbd30ba571258"

    val license = VoiceModelLicense(
        identifier = "Apache-2.0",
        displayName = "Apache License 2.0",
        licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
        attributionNotice = "Qwen3-TTS-12Hz-0.6B-CustomVoice by Qwen; Pure C inference engine by its upstream authors."
    )

    val leonDescriptor = VoiceModelDescriptor(
        id = MODEL_ID,
        profileId = "leon",
        runtimeId = Qwen3TtsRuntime.RUNTIME_ID,
        version = MODEL_VERSION,
        installState = VoiceModelInstallState.NOT_INSTALLED,
        delivery = VoiceModelDelivery.DOWNLOADABLE,
        runtimeConfiguration = Qwen3TtsRuntimeConfiguration(speakerName = "ryan"),
        license = license
    )

    val ameliaDescriptor = leonDescriptor.copy(
        id = "$MODEL_ID-amelia",
        profileId = "amelia",
        runtimeConfiguration = Qwen3TtsRuntimeConfiguration(speakerName = "vivian")
    )

    val descriptor: VoiceModelDescriptor get() = leonDescriptor

    private fun artifact(
        path: String,
        sha256: String? = null,
        size: Long? = null
    ) = VoiceModelFileArtifact(
        fileName = path,
        downloadUrl = "$MODEL_REPOSITORY/$path",
        sha256 = sha256,
        expectedSizeBytes = size
    )

    val packageDefinition = VoiceModelFilesPackage(
        descriptor = descriptor,
        license = license,
        artifacts = listOf(
            artifact("config.json"),
            artifact("generation_config.json"),
            artifact("tokenizer_config.json"),
            artifact("preprocessor_config.json"),
            artifact("model.safetensors", MAIN_SHA256, 1_811_626_576L),
            artifact("vocab.json"),
            artifact("merges.txt"),
            artifact("speech_tokenizer/config.json"),
            artifact("speech_tokenizer/configuration.json"),
            artifact("speech_tokenizer/model.safetensors", SPEECH_SHA256, 682_293_092L),
            artifact("speech_tokenizer/preprocessor_config.json")
        )
    )

    fun createRegistry(): VoiceModelRegistry =
        VoiceModelRegistry(listOf(leonDescriptor, ameliaDescriptor))

    fun restoreInstalledModel(
        rootDirectory: java.io.File,
        registry: VoiceModelRegistry
    ): Boolean {
        val storage = FileVoiceModelResourceStorage(rootDirectory)
        val installed = storage.installedDirectory(MODEL_ID)
        val requiredFiles = packageDefinition.artifacts.map { it.fileName }
        val valid = installed.isDirectory && requiredFiles.all { relative ->
            java.io.File(installed, relative).let { it.isFile && it.length() > 0L }
        } && java.io.File(installed, "model.safetensors").length() == 1_811_626_576L &&
            java.io.File(installed, "speech_tokenizer/model.safetensors").length() == 682_293_092L

        if (!valid) {
            if (installed.exists()) runCatching { storage.delete(installed) }
            registerOrUpdate(registry, leonDescriptor)
            registerOrUpdate(registry, ameliaDescriptor)
            return false
        }

        val checksum = packageChecksum()
        listOf(leonDescriptor, ameliaDescriptor).forEach { profile ->
            registerOrUpdate(
                registry,
                profile.copy(
                    installState = VoiceModelInstallState.READY,
                    modelLocation = installed.canonicalPath,
                    checksumSha256 = checksum,
                    license = license
                )
            )
        }
        return true
    }

    private fun registerOrUpdate(registry: VoiceModelRegistry, model: VoiceModelDescriptor) {
        if (registry.get(model.id) == null) registry.register(model) else registry.update(model)
    }

    private fun packageChecksum(): String {
        val manifest = "$MODEL_ID:$MODEL_VERSION:$MAIN_SHA256:$SPEECH_SHA256"
        return java.security.MessageDigest.getInstance("SHA-256")
            .digest(manifest.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
}
