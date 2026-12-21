package com.bratai.assistant

/** Verified, pinned GGUF pair for the selected 0.6B CustomVoice runtime. */
object Qwen3TtsModelCatalog {
    const val MODEL_ID = "qwen3-tts-0.6b-customvoice-q4-k-m"
    const val MODEL_VERSION = "serveurperso-gguf-q4-k-m-2026-12"

    private const val TALKER_FILE = "qwen-talker-0.6b-customvoice-Q4_K_M.gguf"
    private const val TOKENIZER_FILE = "qwen-tokenizer-12hz-Q4_K_M.gguf"

    private const val TALKER_SHA256 =
        "b3a7e6613d80f8a703c06267fc1e94d48ce91932ab82ab6e31c50f4ca4868e1e"
    private const val TOKENIZER_SHA256 =
        "cf3788b4d50aaa665fb6e57c170396aae03a3555fea52d2b5d0cda902d658039"

    private const val MODEL_REPOSITORY =
        "https://huggingface.co/Serveurperso/Qwen3-TTS-GGUF/resolve/main"

    val license = VoiceModelLicense(
        identifier = "Apache-2.0",
        displayName = "Apache License 2.0",
        licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
        attributionNotice = "Qwen3-TTS model weights and tokenizer by the Qwen team; GGUF conversion by Serveurperso. Native qwentts.cpp runtime is MIT-licensed."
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

    // Qwen CustomVoice's built-in Serena speaker is exposed in the studio
    // under the character name "Сирена".
    val sirenaDescriptor = leonDescriptor.copy(
        id = "$MODEL_ID-sirena",
        profileId = "sirena",
        runtimeConfiguration = Qwen3TtsRuntimeConfiguration(speakerName = "serena")
    )

    val descriptor: VoiceModelDescriptor
        get() = leonDescriptor

    val packageDefinition = VoiceModelFilesPackage(
        descriptor = descriptor,
        license = license,
        artifacts = listOf(
            VoiceModelFileArtifact(
                fileName = TALKER_FILE,
                downloadUrl = "$MODEL_REPOSITORY/$TALKER_FILE",
                sha256 = TALKER_SHA256
            ),
            VoiceModelFileArtifact(
                fileName = TOKENIZER_FILE,
                downloadUrl = "$MODEL_REPOSITORY/$TOKENIZER_FILE",
                sha256 = TOKENIZER_SHA256
            )
        )
    )

    fun createRegistry(): VoiceModelRegistry =
        VoiceModelRegistry(listOf(leonDescriptor, ameliaDescriptor, sirenaDescriptor))

    /**
     * Restores the model after process restart. The installer verifies both
     * SHA-256 digests before its atomic directory promotion; restoration checks
     * that the complete pair is still present without re-hashing ~860 MB on
     * every app launch.
     */
    fun restoreInstalledModel(
        rootDirectory: java.io.File,
        registry: VoiceModelRegistry
    ): Boolean {
        val storage = FileVoiceModelResourceStorage(rootDirectory)
        val installed = storage.installedDirectory(MODEL_ID)
        val configuration = descriptor.runtimeConfiguration as Qwen3TtsRuntimeConfiguration
        val requiredFiles = listOf(
            configuration.talkerModelFile,
            configuration.codecModelFile
        )
        val valid = installed.isDirectory && requiredFiles.all { relative ->
            java.io.File(installed, relative).let { it.isFile && it.length() > 0L }
        }

        if (!valid) {
            if (installed.exists()) runCatching { storage.delete(installed) }
            registerOrUpdate(registry, leonDescriptor)
            registerOrUpdate(registry, ameliaDescriptor)
            registerOrUpdate(registry, sirenaDescriptor)
            return false
        }

        val checksum = packageChecksum()
        listOf(leonDescriptor, ameliaDescriptor, sirenaDescriptor).forEach { profileDescriptor ->
            registerOrUpdate(
                registry,
                profileDescriptor.copy(
                    installState = VoiceModelInstallState.READY,
                    modelLocation = installed.canonicalPath,
                    checksumSha256 = checksum,
                    license = license
                )
            )
        }
        return true
    }

    private fun registerOrUpdate(
        registry: VoiceModelRegistry,
        model: VoiceModelDescriptor
    ) {
        if (registry.get(model.id) == null) registry.register(model)
        else registry.update(model)
    }

    private fun packageChecksum(): String {
        val manifest = listOf(
            "$TALKER_FILE:$TALKER_SHA256",
            "$TOKENIZER_FILE:$TOKENIZER_SHA256"
        ).sorted().joinToString("\n")
        return java.security.MessageDigest.getInstance("SHA-256")
            .digest(manifest.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
}
