package com.bratai.assistant

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.CancellationException

/**
 * Streaming TAR.BZ2 extractor backed by Apache Commons Compress.
 *
 * Only regular files and directories are accepted. Links, devices, sparse
 * files, path traversal, duplicate paths and oversized archives are rejected.
 */
class ApacheCommonsTarBz2Extractor(
    private val maxEntries: Int = 256,
    private val maxTotalExtractedBytes: Long = 2L * 1024 * 1024 * 1024,
    private val maxSingleFileBytes: Long = 1024L * 1024 * 1024
) : VoiceModelArchiveExtractor {

    init {
        require(maxEntries > 0) { "Maximum archive entry count must be positive" }
        require(maxTotalExtractedBytes > 0) { "Maximum extracted size must be positive" }
        require(maxSingleFileBytes > 0) { "Maximum file size must be positive" }
        require(maxSingleFileBytes <= maxTotalExtractedBytes) {
            "Maximum file size cannot exceed total extracted size"
        }
    }

    override fun extract(
        archive: File,
        outputDirectory: File,
        isCancelled: () -> Boolean
    ) {
        require(archive.isFile) { "TAR.BZ2 archive does not exist" }
        require(outputDirectory.exists() || outputDirectory.mkdirs()) {
            "Cannot create archive extraction directory"
        }

        val root = outputDirectory.canonicalFile
        val seenPaths = HashSet<String>()
        var entryCount = 0
        var totalBytes = 0L

        BufferedInputStream(FileInputStream(archive)).use { source ->
            BZip2CompressorInputStream(source, true).use { decompressed ->
                TarArchiveInputStream(decompressed).use { tar ->
                    while (true) {
                        checkCancelled(isCancelled)
                        val entry = tar.nextEntry ?: break
                        entryCount++
                        require(entryCount <= maxEntries) {
                            "Archive contains too many entries"
                        }

                        val relativePath = normalizeEntryPath(entry.name)
                        val target = File(root, relativePath).canonicalFile
                        require(target.path.startsWith(root.path + File.separator)) {
                            "Archive entry escapes extraction directory: ${entry.name}"
                        }
                        require(seenPaths.add(target.path)) {
                            "Archive contains a duplicate path: ${entry.name}"
                        }

                        when {
                            entry.isDirectory -> {
                                require(entry.size == 0L) {
                                    "Directory entry unexpectedly contains data: ${entry.name}"
                                }
                                require(target.exists() || target.mkdirs()) {
                                    "Cannot create extracted directory: ${entry.name}"
                                }
                                require(target.isDirectory) {
                                    "Archive directory conflicts with an existing file: ${entry.name}"
                                }
                            }

                            isSupportedRegularFile(entry) -> {
                                require(entry.size >= 0) {
                                    "Archive entry has an unknown size: ${entry.name}"
                                }
                                require(entry.size <= maxSingleFileBytes) {
                                    "Archive entry exceeds the per-file size limit: ${entry.name}"
                                }
                                val parent = target.parentFile
                                require(parent != null && (parent.isDirectory || parent.mkdirs())) {
                                    "Cannot create parent directory for: ${entry.name}"
                                }
                                require(parent.isDirectory) {
                                    "Parent path is not a directory for: ${entry.name}"
                                }
                                require(!target.exists()) {
                                    "Archive entry would overwrite an existing path: ${entry.name}"
                                }

                                var fileBytes = 0L
                                FileOutputStream(target, false).buffered().use { output ->
                                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                                    while (true) {
                                        checkCancelled(isCancelled)
                                        val count = tar.read(buffer)
                                        if (count < 0) break
                                        if (count == 0) continue

                                        val increment = count.toLong()
                                        require(fileBytes <= maxSingleFileBytes - increment) {
                                            "Extracted file exceeded its size limit: ${entry.name}"
                                        }
                                        require(totalBytes <= maxTotalExtractedBytes - increment) {
                                            "Archive exceeded its total extracted size limit"
                                        }

                                        fileBytes += increment
                                        totalBytes += increment
                                        output.write(buffer, 0, count)
                                    }
                                }

                                require(fileBytes == entry.size) {
                                    "Extracted file size does not match TAR metadata: ${entry.name}"
                                }
                            }

                            else -> throw IllegalArgumentException(
                                "Unsupported TAR entry type: ${entry.name}"
                            )
                        }
                    }
                }
            }
        }
    }

    private fun isSupportedRegularFile(
        entry: org.apache.commons.compress.archivers.tar.TarArchiveEntry
    ): Boolean =
        entry.isFile &&
            !entry.isSymbolicLink &&
            !entry.isLink &&
            !entry.isGNUSparse &&
            !entry.isOldGNUSparse &&
            !entry.isPaxGNUSparse &&
            !entry.isPaxGNU1XSparse

    private fun normalizeEntryPath(rawPath: String): String {
        require(rawPath.isNotBlank()) { "Archive entry path must not be blank" }
        val normalized = rawPath.replace('\\', '/')
        require(!normalized.startsWith("/") && !normalized.matches(Regex("^[A-Za-z]:.*"))) {
            "Archive entry path must be relative: $rawPath"
        }

        val segments = normalized.split('/').filter { it.isNotEmpty() }
        require(segments.isNotEmpty()) { "Archive entry path is empty" }
        require(segments.none { it == "." || it == ".." }) {
            "Archive entry path contains an unsafe segment: $rawPath"
        }
        return segments.joinToString(File.separator)
    }

    private fun checkCancelled(isCancelled: () -> Boolean) {
        if (isCancelled()) {
            throw CancellationException("TAR.BZ2 extraction was cancelled")
        }
    }
}
