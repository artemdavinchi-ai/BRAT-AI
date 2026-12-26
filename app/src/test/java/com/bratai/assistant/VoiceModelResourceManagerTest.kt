package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.CancellationException

class VoiceModelResourceManagerTest {

    @Test
    fun downloadsVerifiesInstallsAndRegistersModel() {
        val root = Files.createTempDirectory("brat-voice-resources").toFile()
        val archiveBytes = "test-model-archive".toByteArray()
        val registry = VoiceModelRegistry()
        val manager = manager(root, registry, archiveBytes)
        val packageSpec = packageSpec(archiveBytes)
        val progress = mutableListOf<VoiceModelInstallProgress>()

        try {
            val installed = manager.install(
                packageSpec,
                listener = VoiceModelInstallListener { progress += it }
            )

            assertEquals(VoiceModelInstallState.READY, installed.installState)
            assertEquals("leon", installed.profileId)
            assertEquals(packageSpec.license, installed.license)
            assertNotNull(installed.modelLocation)
            assertTrue(File(installed.modelLocation!!, "model.onnx").isFile)
            assertEquals(installed, registry.get(installed.id))
            assertTrue(progress.any { it.state == VoiceModelInstallState.DOWNLOADING })
            assertTrue(progress.any { it.state == VoiceModelInstallState.VERIFYING })
            assertTrue(progress.any { it.state == VoiceModelInstallState.INSTALLING })
            assertTrue(progress.any { it.state == VoiceModelInstallState.READY })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun pointsRegistryAtNestedModelRootWhenArchiveContainsTopLevelDirectory() {
        val root = Files.createTempDirectory("brat-voice-nested-root").toFile()
        val archiveBytes = "nested-model-archive".toByteArray()
        val registry = VoiceModelRegistry()
        val manager = manager(root, registry, archiveBytes)
        val packageSpec = packageSpec(archiveBytes, modelRootPath = "supertonic")

        try {
            val installed = manager.install(packageSpec)
            assertEquals(
                File(root, "installed/leon-model/supertonic").canonicalPath,
                installed.modelLocation
            )
            assertTrue(File(installed.modelLocation!!, "model.onnx").isFile)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsArchiveWithWrongChecksumAndMarksModelFailed() {
        val root = Files.createTempDirectory("brat-voice-bad-checksum").toFile()
        val registry = VoiceModelRegistry()
        val manager = manager(root, registry, "tampered".toByteArray())
        val packageSpec = packageSpec("original".toByteArray())

        try {
            assertThrows(IllegalArgumentException::class.java) {
                manager.install(packageSpec)
            }
            assertEquals(
                VoiceModelInstallState.FAILED,
                registry.get("leon-model")!!.installState
            )
            assertFalse(File(root, "installed/leon-model").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun cancellationIsVisibleAndDoesNotLeaveAnInstalledModel() {
        val root = Files.createTempDirectory("brat-voice-cancel").toFile()
        val registry = VoiceModelRegistry()
        val manager = manager(root, registry, "archive".toByteArray())

        try {
            assertThrows(CancellationException::class.java) {
                manager.install(packageSpec("archive".toByteArray()), isCancelled = { true })
            }
            assertEquals(
                VoiceModelInstallState.CANCELLED,
                registry.get("leon-model")!!.installState
            )
            assertFalse(File(root, "installed/leon-model").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun refusesPackageWithUnsafeExpectedPath() {
        assertThrows(IllegalArgumentException::class.java) {
            packageSpec("archive".toByteArray(), expectedFiles = setOf("../outside.onnx"))
        }
    }

    private fun manager(
        root: File,
        registry: VoiceModelRegistry,
        downloadedBytes: ByteArray
    ) = VoiceModelResourceManager(
        registry = registry,
        storage = FileVoiceModelResourceStorage(root),
        transport = VoiceModelDownloadTransport { _, destination, isCancelled, onProgress ->
            if (isCancelled()) throw CancellationException()
            destination.parentFile?.mkdirs()
            destination.writeBytes(downloadedBytes)
            onProgress(downloadedBytes.size.toLong(), downloadedBytes.size.toLong())
        },
        extractor = VoiceModelArchiveExtractor { _, output, isCancelled ->
            if (isCancelled()) throw CancellationException()
            output.mkdirs()
            File(output, "model.onnx").writeText("verified fixture")
            File(output, "supertonic").mkdirs()
            File(output, "supertonic/model.onnx").writeText("nested verified fixture")
        }
    )

    private fun packageSpec(
        archiveBytes: ByteArray,
        expectedFiles: Set<String> = setOf("model.onnx"),
        modelRootPath: String? = null
    ) = VoiceModelPackage(
        descriptor = VoiceModelDescriptor(
            id = "leon-model",
            profileId = "leon",
            runtimeId = "test-runtime",
            version = "1.0",
            installState = VoiceModelInstallState.NOT_INSTALLED,
            delivery = VoiceModelDelivery.DOWNLOADABLE
        ),
        downloadUrl = "https://models.example.invalid/leon.tar",
        archiveSha256 = sha256(archiveBytes),
        expectedArchiveSizeBytes = archiveBytes.size.toLong(),
        expectedFiles = expectedFiles,
        license = VoiceModelLicense(
            identifier = "OpenRAIL-M",
            displayName = "OpenRAIL-M",
            licenseUrl = "https://example.invalid/license",
            restrictionsUrl = "https://example.invalid/restrictions"
        ),
        modelRootPath = modelRootPath
    )

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
}
