package com.bratai.assistant

import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceModelFilesInstallerTest {
    @Test
    fun installsAndVerifiesEveryArtifactBeforeAtomicPromotion() {
        val root = createTempDir(prefix = "brat-qwen-installer-test")
        val registry = VoiceModelRegistry()
        val storage = FileVoiceModelResourceStorage(root)
        val payloadA = "talker-test".toByteArray()
        val payloadB = "codec-test".toByteArray()
        val artifacts = listOf(
            artifact("model.safetensors", payloadA),
            VoiceModelFileArtifact(
                fileName = "speech_tokenizer/model.safetensors",
                downloadUrl = "https://example.test/speech.safetensors",
                sha256 = null
            )
        )
        val packageDefinition = VoiceModelFilesPackage(
            descriptor = descriptor(),
            artifacts = artifacts,
            license = license()
        )
        val transport = VoiceModelDownloadTransport { _, destination, _, onProgress ->
            val payload = if (destination.parentFile?.name == "speech_tokenizer") payloadB else payloadA
            destination.parentFile?.mkdirs()
            destination.writeBytes(payload)
            onProgress(payload.size.toLong(), payload.size.toLong())
        }

        val installed = VoiceModelFilesInstaller(registry, storage, transport)
            .install(packageDefinition)

        assertEquals(VoiceModelInstallState.READY, installed.installState)
        assertTrue(File(installed.modelLocation, "model.safetensors").isFile)
        assertTrue(File(installed.modelLocation, "speech_tokenizer/model.safetensors").isFile)
        assertEquals(installed.id, registry.get(installed.id)?.id)
    }

    @Test
    fun rejectsArtifactChecksumMismatchAndCleansStaging() {
        val root = createTempDir(prefix = "brat-qwen-installer-failure")
        val registry = VoiceModelRegistry()
        val storage = FileVoiceModelResourceStorage(root)
        val payload = "wrong-payload".toByteArray()
        val artifact = VoiceModelFileArtifact(
            fileName = "model.safetensors",
            downloadUrl = "https://example.test/talker.gguf",
            sha256 = "0".repeat(64)
        )
        val packageDefinition = VoiceModelFilesPackage(
            descriptor = descriptor(),
            artifacts = listOf(artifact),
            license = license()
        )
        val transport = VoiceModelDownloadTransport { _, destination, _, _ ->
            destination.parentFile?.mkdirs()
            destination.writeBytes(payload)
        }

        try {
            VoiceModelFilesInstaller(registry, storage, transport).install(packageDefinition)
            throw AssertionError("Expected checksum validation to fail")
        } catch (expected: IllegalArgumentException) {
            assertEquals(VoiceModelInstallState.FAILED, registry.get(descriptor().id)?.installState)
            assertTrue(!storage.stagingDirectory(descriptor().id).exists())
        }
    }

    private fun artifact(name: String, payload: ByteArray) = VoiceModelFileArtifact(
        fileName = name,
        downloadUrl = "https://example.test/$name",
        sha256 = sha256(payload)
    )

    private fun descriptor() = VoiceModelDescriptor(
        id = "qwen-test",
        profileId = "leon",
        runtimeId = Qwen3TtsRuntime.RUNTIME_ID,
        version = "test",
        installState = VoiceModelInstallState.NOT_INSTALLED,
        delivery = VoiceModelDelivery.DOWNLOADABLE,
        runtimeConfiguration = Qwen3TtsRuntimeConfiguration()
    )

    private fun license() = VoiceModelLicense(
        identifier = "Apache-2.0",
        displayName = "Apache License 2.0",
        licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0"
    )

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private fun createTempDir(prefix: String): File =
        File(System.getProperty("java.io.tmpdir"), "$prefix-${System.nanoTime()}").apply {
            check(mkdirs()) { "Cannot create test directory" }
        }
}
