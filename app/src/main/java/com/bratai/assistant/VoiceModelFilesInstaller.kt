package com.bratai.assistant

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.concurrent.CancellationException

/** One independently downloaded and SHA-256 verified file in a model package. */
data class VoiceModelFileArtifact(
    val fileName: String,
    val downloadUrl: String,
    val sha256: String,
    val expectedSizeBytes: Long? = null
) {
    init {
        validateModelArtifactPath(fileName)
        require(downloadUrl.startsWith("https://")) { "Model file downloads must use HTTPS" }
        require(sha256.matches(Regex("[a-fA-F0-9]{64}"))) {
            "Model file SHA-256 must contain exactly 64 hexadecimal characters"
        }
        require(expectedSizeBytes == null || expectedSizeBytes > 0L) {
            "Expected model file size must be positive"
        }
    }
}

/**
 * A multi-file model package. Files are staged and verified individually,
 * then promoted together as one atomic model directory.
 */
data class VoiceModelFilesPackage(
    val descriptor: VoiceModelDescriptor,
    val artifacts: List<VoiceModelFileArtifact>,
    val license: VoiceModelLicense
) {
    init {
        require(descriptor.delivery == VoiceModelDelivery.DOWNLOADABLE) {
            "A downloadable file package must use DOWNLOADABLE delivery"
        }
        require(
            descriptor.installState == VoiceModelInstallState.NOT_INSTALLED ||
                descriptor.installState == VoiceModelInstallState.FAILED ||
                descriptor.installState == VoiceModelInstallState.CANCELLED
        ) { "A model file package must not already be installing or ready" }
        require(artifacts.isNotEmpty()) { "At least one model artifact is required" }
        require(artifacts.map { it.fileName }.distinct().size == artifacts.size) {
            "Model artifact file names must be unique"
        }
    }
}

/**
 * Downloads, verifies and atomically installs a package made of separate files.
 * This is used for Qwen GGUF pairs; it does not weaken the existing archive path.
 */
class VoiceModelFilesInstaller(
    private val registry: VoiceModelRegistry,
    private val storage: VoiceModelResourceStorage,
    private val transport: VoiceModelDownloadTransport
) {
    @Synchronized
    fun install(
        modelPackage: VoiceModelFilesPackage,
        isCancelled: () -> Boolean = { false },
        listener: VoiceModelInstallListener = VoiceModelInstallListener { }
    ): VoiceModelDescriptor {
        val modelId = modelPackage.descriptor.id
        val existing = registry.get(modelId)
        require(existing == null || existing.installState != VoiceModelInstallState.READY) {
            "Model is already installed: $modelId"
        }

        val staging = storage.stagingDirectory(modelId)
        val installed = storage.installedDirectory(modelId)
        var promoted = false
        var packageChecksum: String? = null

        fun publish(state: VoiceModelInstallState): VoiceModelDescriptor {
            val descriptor = modelPackage.descriptor.copy(
                installState = state,
                modelLocation = if (state == VoiceModelInstallState.READY) {
                    installed.canonicalPath
                } else null,
                checksumSha256 = if (state == VoiceModelInstallState.READY) packageChecksum else null,
                license = modelPackage.license
            )
            if (registry.get(modelId) == null) registry.register(descriptor)
            else registry.update(descriptor)
            runCatching { listener.onProgress(VoiceModelInstallProgress(modelId, state)) }
            return descriptor
        }

        try {
            checkCancelled(isCancelled)
            require(!installed.exists()) { "Model installation directory already exists: $modelId" }
            storage.delete(staging)
            check(staging.mkdirs()) { "Cannot create model staging directory" }
            publish(VoiceModelInstallState.DOWNLOADING)

            val expectedTotal = modelPackage.artifacts
                .mapNotNull { it.expectedSizeBytes }
                .takeIf { it.size == modelPackage.artifacts.size }
                ?.sum()
            var completedBeforeCurrent = 0L

            modelPackage.artifacts.forEachIndexed { artifactIndex, artifact ->
                checkCancelled(isCancelled)
                val destination = File(staging, artifact.fileName).canonicalFile
                require(destination.toPath().startsWith(staging.canonicalFile.toPath())) {
                    "Model artifact escapes staging directory: ${artifact.fileName}"
                }

                transport.download(
                    url = artifact.downloadUrl,
                    destination = destination,
                    isCancelled = isCancelled
                ) { downloaded, responseTotal ->
                    checkCancelled(isCancelled)
                    runCatching {
                        listener.onProgress(
                            VoiceModelInstallProgress(
                                modelId = modelId,
                                state = VoiceModelInstallState.DOWNLOADING,
                                downloadedBytes = downloaded,
                                totalBytes = responseTotal ?: artifact.expectedSizeBytes,
                                detail = "Файл ${artifactIndex + 1}/${modelPackage.artifacts.size}: ${artifact.fileName}"
                            )
                        )
                    }
                }

                require(destination.isFile && destination.length() > 0L) {
                    "Model download produced an empty file: ${artifact.fileName}"
                }
                artifact.expectedSizeBytes?.let { expected ->
                    require(destination.length() == expected) {
                        "Model file size mismatch for ${artifact.fileName}: expected $expected, received ${destination.length()}"
                    }
                }
                completedBeforeCurrent += destination.length()
            }

            checkCancelled(isCancelled)
            publish(VoiceModelInstallState.VERIFYING)

            val verifiedDigests = modelPackage.artifacts.sortedBy { it.fileName }.map { artifact ->
                val file = File(staging, artifact.fileName).canonicalFile
                require(file.toPath().startsWith(staging.canonicalFile.toPath())) {
                    "Model artifact escapes staging directory: ${artifact.fileName}"
                }
                require(file.isFile) { "Required model file is missing: ${artifact.fileName}" }
                val actual = sha256(file, isCancelled)
                require(actual.equals(artifact.sha256, ignoreCase = true)) {
                    "SHA-256 mismatch for ${artifact.fileName}"
                }
                "${artifact.fileName}:$actual"
            }
            packageChecksum = sha256(verifiedDigests.joinToString("\n").toByteArray())

            checkCancelled(isCancelled)
            publish(VoiceModelInstallState.INSTALLING)
            storage.promote(staging, installed)
            promoted = true
            checkCancelled(isCancelled)
            return publish(VoiceModelInstallState.READY)
        } catch (error: Throwable) {
            val state = if (error is CancellationException || isCancelled()) {
                VoiceModelInstallState.CANCELLED
            } else {
                VoiceModelInstallState.FAILED
            }
            runCatching { publish(state) }
            runCatching { storage.delete(staging) }
            if (promoted) runCatching { storage.delete(installed) }
            throw error
        }
    }

    private fun sha256(file: File, isCancelled: () -> Boolean): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                checkCancelled(isCancelled)
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().toHex()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(it) }

    private fun checkCancelled(isCancelled: () -> Boolean) {
        if (isCancelled()) throw CancellationException("Voice model installation was cancelled")
    }
}

private fun validateModelArtifactPath(path: String) {
    require(path.isNotBlank()) { "Model artifact path must not be blank" }
    require(!path.startsWith("/") && !path.startsWith("\\")) {
        "Model artifact path must be relative"
    }
    require(path.replace("\\", "/").split('/').none { it.isBlank() || it == "." || it == ".." }) {
        "Model artifact path contains an unsafe segment"
    }
}
