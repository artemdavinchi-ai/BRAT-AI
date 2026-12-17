package com.bratai.assistant

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.util.concurrent.CancellationException

/**
 * Redistribution and attribution information for a concrete model package.
 * This is metadata for notices and auditing; it does not replace the license.
 */
data class VoiceModelLicense(
    val identifier: String,
    val displayName: String,
    val licenseUrl: String,
    val restrictionsUrl: String? = null,
    val attributionNotice: String? = null
) {
    init {
        require(identifier.isNotBlank()) { "License identifier must not be blank" }
        require(displayName.isNotBlank()) { "License display name must not be blank" }
        require(licenseUrl.startsWith("https://")) { "License URL must use HTTPS" }
        require(restrictionsUrl == null || restrictionsUrl.startsWith("https://")) {
            "Restrictions URL must use HTTPS"
        }
    }
}

/**
 * A downloadable package declaration. The descriptor identifies the model;
 * this object describes how its immutable archive is obtained and validated.
 */
data class VoiceModelPackage(
    val descriptor: VoiceModelDescriptor,
    val downloadUrl: String,
    val archiveSha256: String,
    val expectedArchiveSizeBytes: Long? = null,
    val expectedFiles: Set<String>,
    val license: VoiceModelLicense,
    val modelRootPath: String? = null
) {
    init {
        require(descriptor.delivery == VoiceModelDelivery.DOWNLOADABLE) {
            "A downloadable package must use DOWNLOADABLE delivery"
        }
        require(
            descriptor.installState == VoiceModelInstallState.NOT_INSTALLED ||
                descriptor.installState == VoiceModelInstallState.FAILED ||
                descriptor.installState == VoiceModelInstallState.CANCELLED
        ) { "A package descriptor must not already be installing or ready" }
        require(downloadUrl.startsWith("https://")) { "Model downloads must use HTTPS" }
        require(archiveSha256.matches(Regex("[a-fA-F0-9]{64}"))) {
            "Archive SHA-256 must contain exactly 64 hexadecimal characters"
        }
        require(expectedArchiveSizeBytes == null || expectedArchiveSizeBytes > 0) {
            "Expected archive size must be positive"
        }
        require(expectedFiles.isNotEmpty()) { "At least one expected model file is required" }
        expectedFiles.forEach(::validateRelativePath)
        modelRootPath?.let(::validateRelativePath)
    }
}

fun interface VoiceModelDownloadTransport {
    fun download(
        url: String,
        destination: File,
        isCancelled: () -> Boolean,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit
    )
}

/**
 * Implementations must reject archive entries whose normalized destination
 * escapes the supplied output directory (zip-slip / tar path traversal).
 */
fun interface VoiceModelArchiveExtractor {
    fun extract(archive: File, outputDirectory: File, isCancelled: () -> Boolean)
}

interface VoiceModelResourceStorage {
    fun archiveFile(modelId: String): File
    fun stagingDirectory(modelId: String): File
    fun installedDirectory(modelId: String): File
    fun promote(stagingDirectory: File, installedDirectory: File)
    fun delete(file: File)
}

class FileVoiceModelResourceStorage(
    rootDirectory: File
) : VoiceModelResourceStorage {
    private val rootDirectory = rootDirectory.canonicalFile
    override fun archiveFile(modelId: String): File =
        File(modelDirectory(modelId), "package.archive")

    override fun stagingDirectory(modelId: String): File =
        File(modelDirectory(modelId), "staging")

    override fun installedDirectory(modelId: String): File =
        File(rootDirectory, "installed/${safeModelId(modelId)}")

    override fun promote(stagingDirectory: File, installedDirectory: File) {
        require(stagingDirectory.isDirectory) { "Staging directory is missing" }
        require(!installedDirectory.exists()) { "Model is already installed: ${installedDirectory.name}" }
        installedDirectory.parentFile?.let {
            check(it.exists() || it.mkdirs()) { "Cannot create model installation directory" }
        }
        Files.move(
            stagingDirectory.toPath(),
            installedDirectory.toPath(),
            StandardCopyOption.ATOMIC_MOVE
        )
    }

    override fun delete(file: File) {
        val path = file.toPath()
        val isSymbolicLink = Files.isSymbolicLink(path)
        if (!isSymbolicLink && file.isDirectory) {
            file.listFiles()?.forEach(::delete)
        }
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            check(file.delete()) { "Cannot remove temporary voice resource: ${file.path}" }
        }
    }

    private fun modelDirectory(modelId: String): File =
        File(rootDirectory, "work/${safeModelId(modelId)}")

    private fun safeModelId(modelId: String): String {
        require(modelId.matches(Regex("[A-Za-z0-9._-]+")) && modelId != "." && modelId != "..") {
            "Unsafe model id"
        }
        return modelId
    }
}

data class VoiceModelInstallProgress(
    val modelId: String,
    val state: VoiceModelInstallState,
    val downloadedBytes: Long = 0,
    val totalBytes: Long? = null,
    val detail: String? = null
)

fun interface VoiceModelInstallListener {
    fun onProgress(progress: VoiceModelInstallProgress)
}

/**
 * Coordinates download, checksum verification, safe extraction and atomic
 * promotion. Network and archive-format implementations are injected so the
 * lifecycle remains independent of Android APIs and any single archive type.
 */
class VoiceModelResourceManager(
    private val registry: VoiceModelRegistry,
    private val storage: VoiceModelResourceStorage,
    private val transport: VoiceModelDownloadTransport,
    private val extractor: VoiceModelArchiveExtractor
) {
    @Synchronized
    fun install(
        modelPackage: VoiceModelPackage,
        isCancelled: () -> Boolean = { false },
        listener: VoiceModelInstallListener = VoiceModelInstallListener { }
    ): VoiceModelDescriptor {
        val modelId = modelPackage.descriptor.id
        val existing = registry.get(modelId)
        require(existing == null || existing.installState != VoiceModelInstallState.READY) {
            "Model is already installed: $modelId"
        }

        val archive = storage.archiveFile(modelId)
        val staging = storage.stagingDirectory(modelId)
        val installed = storage.installedDirectory(modelId)

        var promoted = false

        fun publish(state: VoiceModelInstallState): VoiceModelDescriptor {
            val descriptor = modelPackage.descriptor.copy(
                installState = state,
                modelLocation = if (state == VoiceModelInstallState.READY) {
                    File(installed, modelPackage.modelRootPath ?: "").canonicalPath
                } else null,
                checksumSha256 = modelPackage.archiveSha256.lowercase(),
                license = modelPackage.license
            )
            if (registry.get(modelId) == null) registry.register(descriptor)
            else registry.update(descriptor)
            runCatching {
                listener.onProgress(VoiceModelInstallProgress(modelId, state))
            }
            return descriptor
        }

        try {
            checkCancelled(isCancelled)
            publish(VoiceModelInstallState.DOWNLOADING)
            archive.parentFile?.let {
                check(it.exists() || it.mkdirs()) { "Cannot create voice download directory" }
            }
            storage.delete(archive)
            storage.delete(staging)

            transport.download(modelPackage.downloadUrl, archive, isCancelled) { downloaded, total ->
                checkCancelled(isCancelled)
                runCatching {
                    listener.onProgress(
                        VoiceModelInstallProgress(
                            modelId,
                            VoiceModelInstallState.DOWNLOADING,
                            downloaded,
                            total
                        )
                    )
                }
            }

            checkCancelled(isCancelled)
            require(archive.isFile) { "Download did not produce an archive" }
            modelPackage.expectedArchiveSizeBytes?.let { expected ->
                require(archive.length() == expected) {
                    "Archive size mismatch: expected $expected, received ${archive.length()}"
                }
            }

            publish(VoiceModelInstallState.VERIFYING)
            val actualChecksum = sha256(archive, isCancelled)
            require(actualChecksum.equals(modelPackage.archiveSha256, ignoreCase = true)) {
                "Model archive SHA-256 mismatch"
            }

            checkCancelled(isCancelled)
            check(staging.mkdirs()) { "Cannot create model staging directory" }
            publish(VoiceModelInstallState.INSTALLING)
            extractor.extract(archive, staging, isCancelled)
            checkCancelled(isCancelled)
            validateExtractedFiles(
                staging,
                modelPackage.modelRootPath,
                modelPackage.expectedFiles
            )

            storage.promote(staging, installed)
            promoted = true
            checkCancelled(isCancelled)
            val ready = publish(VoiceModelInstallState.READY)
            storage.delete(archive)
            return ready
        } catch (error: Throwable) {
            val state = if (error is CancellationException || isCancelled()) {
                VoiceModelInstallState.CANCELLED
            } else {
                VoiceModelInstallState.FAILED
            }
            runCatching { publish(state) }
            runCatching { storage.delete(archive) }
            runCatching { storage.delete(staging) }
            if (promoted) runCatching { storage.delete(installed) }
            throw error
        }
    }

    private fun validateExtractedFiles(
        stagingDirectory: File,
        modelRootPath: String?,
        expectedFiles: Set<String>
    ) {
        val canonicalStaging = stagingDirectory.canonicalFile
        val canonicalModelRoot = File(
            canonicalStaging,
            modelRootPath ?: ""
        ).canonicalFile
        require(
            canonicalModelRoot == canonicalStaging ||
                canonicalModelRoot.path.startsWith(canonicalStaging.path + File.separator)
        ) { "Model root escapes staging directory" }
        require(canonicalModelRoot.isDirectory) { "Extracted model root directory is missing" }

        expectedFiles.forEach { relativePath ->
            validateRelativePath(relativePath)
            val candidate = File(canonicalModelRoot, relativePath).canonicalFile
            require(candidate.path.startsWith(canonicalModelRoot.path + File.separator)) {
                "Expected model file escapes model root: $relativePath"
            }
            require(candidate.isFile) { "Required model file is missing: $relativePath" }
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
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun checkCancelled(isCancelled: () -> Boolean) {
        if (isCancelled()) throw CancellationException("Voice model installation was cancelled")
    }
}

private fun validateRelativePath(path: String) {
    require(path.isNotBlank()) { "Model file path must not be blank" }
    require(!path.startsWith("/") && !path.startsWith("\\")) {
        "Model file paths must be relative"
    }
    require(path.replace("\\", "/").split('/').none { it.isBlank() || it == "." || it == ".." }) {
        "Model file path contains an unsafe segment"
    }
}
