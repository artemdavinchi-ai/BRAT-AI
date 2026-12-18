package com.bratai.assistant

import java.io.File

/** Pinned Sherpa-converted Piper packages and their profile assignments. */
object PiperVoiceCatalog {
    private const val VERSION = "tts-models-2026-12-18"

    private fun modelLicense(modelCardUrl: String) = VoiceModelLicense(
        identifier = "UNSPECIFIED",
        displayName = "Not specified in the upstream model card",
        licenseUrl = modelCardUrl
    )

    val packages: List<VoiceModelPackage> = listOf(
        VoiceModelPackage(
            descriptor = VoiceModelDescriptor(
                id = "piper-denis-medium",
                profileId = "leon",
                runtimeId = SherpaPiperOnnxRuntime.RUNTIME_ID,
                version = VERSION,
                installState = VoiceModelInstallState.NOT_INSTALLED,
                delivery = VoiceModelDelivery.DOWNLOADABLE,
                runtimeConfiguration = SherpaPiperRuntimeConfiguration(
                    modelFile = "ru_RU-denis-medium.onnx",
                    tokensFile = "tokens.txt",
                    phonemizerVoice = "ru"
                )
            ),
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-ru_RU-denis-medium.tar.bz2",
            archiveSha256 = "efa4c18e0b5e32b81d1b6df36b9d312831e5d545200e27848ef926a4cd930300",
            expectedArchiveSizeBytes = 67_190_991L,
            expectedFiles = setOf("ru_RU-denis-medium.onnx", "tokens.txt"),
            license = modelLicense(
                "https://huggingface.co/rhasspy/piper-voices/blob/main/ru/ru_RU/denis/medium/MODEL_CARD"
            ),
            modelRootPath = "vits-piper-ru_RU-denis-medium"
        ),
        VoiceModelPackage(
            descriptor = VoiceModelDescriptor(
                id = "piper-irina-medium",
                profileId = "amelia",
                runtimeId = SherpaPiperOnnxRuntime.RUNTIME_ID,
                version = VERSION,
                installState = VoiceModelInstallState.NOT_INSTALLED,
                delivery = VoiceModelDelivery.DOWNLOADABLE,
                runtimeConfiguration = SherpaPiperRuntimeConfiguration(
                    modelFile = "ru_RU-irina-medium.onnx",
                    tokensFile = "tokens.txt",
                    phonemizerVoice = "ru"
                )
            ),
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-ru_RU-irina-medium.tar.bz2",
            archiveSha256 = "1fc0f54e5e084fe287c07909f2f6e0ba6d857864cf800e3ab80286a4e8233008",
            expectedArchiveSizeBytes = 67_153_308L,
            expectedFiles = setOf("ru_RU-irina-medium.onnx", "tokens.txt"),
            license = modelLicense(
                "https://huggingface.co/rhasspy/piper-voices/blob/main/ru/ru_RU/irina/medium/MODEL_CARD"
            ),
            modelRootPath = "vits-piper-ru_RU-irina-medium"
        )
    )

    fun createRegistry(): VoiceModelRegistry =
        VoiceModelRegistry(packages.map { it.descriptor })

    /**
     * Re-registers previously installed models after process restart.
     * The archive was SHA-256 verified before atomic installation; here we
     * verify the installed runtime inputs exist before marking them READY.
     */
    fun restoreInstalledModels(
        rootDirectory: File,
        registry: VoiceModelRegistry
    ): Set<String> {
        val storage = FileVoiceModelResourceStorage(rootDirectory)
        val restoredProfiles = linkedSetOf<String>()

        packages.forEach { modelPackage ->
            val installedDirectory = storage.installedDirectory(modelPackage.descriptor.id)
            val modelRoot = File(installedDirectory, modelPackage.modelRootPath ?: "")
            val valid = modelRoot.isDirectory && modelPackage.expectedFiles.all { relative ->
                File(modelRoot, relative).let { it.isFile && it.length() > 0L }
            }

            if (valid) {
                registry.update(
                    modelPackage.descriptor.copy(
                        installState = VoiceModelInstallState.READY,
                        modelLocation = modelRoot.canonicalPath,
                        checksumSha256 = modelPackage.archiveSha256,
                        license = modelPackage.license
                    )
                )
                restoredProfiles += modelPackage.descriptor.profileId
            } else if (installedDirectory.exists()) {
                storage.delete(installedDirectory)
            }
        }

        return restoredProfiles
    }
}
