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

    val descriptor = VoiceModelDescriptor(
        id = MODEL_ID,
        profileId = VoiceProfileCatalog.DEFAULT_PROFILE_ID,
        runtimeId = Qwen3TtsRuntime.RUNTIME_ID,
        version = MODEL_VERSION,
        installState = VoiceModelInstallState.NOT_INSTALLED,
        delivery = VoiceModelDelivery.DOWNLOADABLE,
        runtimeConfiguration = Qwen3TtsRuntimeConfiguration(),
        license = license
    )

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
        VoiceModelRegistry(listOf(descriptor))
}
