package com.bratai.assistant

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.concurrent.CancellationException

class ApacheCommonsTarBz2ExtractorTest {

    @Test
    fun streamsFilesIntoNestedModelDirectory() {
        val root = Files.createTempDirectory("brat-tarbz2-test").toFile()
        val archive = File(root, "model.tar.bz2")
        val output = File(root, "output")
        val payload = "tiny model fixture".toByteArray()
        createArchive(archive, "supertonic/model.onnx", payload)

        try {
            ApacheCommonsTarBz2Extractor().extract(archive, output) { false }

            assertEquals(
                "tiny model fixture",
                File(output, "supertonic/model.onnx").readText()
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsPathTraversalEntries() {
        val root = Files.createTempDirectory("brat-tarbz2-slip").toFile()
        val archive = File(root, "malicious.tar.bz2")
        createArchive(archive, "../outside.txt", "bad".toByteArray())

        try {
            assertThrows(IllegalArgumentException::class.java) {
                ApacheCommonsTarBz2Extractor().extract(archive, File(root, "output")) { false }
            }
            assertTrue(!File(root, "outside.txt").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun enforcesPerFileExtractionLimit() {
        val root = Files.createTempDirectory("brat-tarbz2-limit").toFile()
        val archive = File(root, "large.tar.bz2")
        createArchive(archive, "model.bin", ByteArray(32) { 1 })

        try {
            assertThrows(IllegalArgumentException::class.java) {
                ApacheCommonsTarBz2Extractor(maxSingleFileBytes = 16)
                    .extract(archive, File(root, "output")) { false }
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun respondsToCancellationBetweenArchiveEntries() {
        val root = Files.createTempDirectory("brat-tarbz2-cancel").toFile()
        val archive = File(root, "model.tar.bz2")
        createArchive(archive, "model.bin", "data".toByteArray())

        try {
            assertThrows(CancellationException::class.java) {
                ApacheCommonsTarBz2Extractor().extract(
                    archive,
                    File(root, "output")
                ) { true }
            }
        } finally {
            root.deleteRecursively()
        }
    }

    private fun createArchive(archive: File, entryName: String, payload: ByteArray) {
        archive.parentFile?.mkdirs()
        TarArchiveOutputStream(
            BZip2CompressorOutputStream(FileOutputStream(archive))
        ).use { tar ->
            val entry = TarArchiveEntry(entryName)
            entry.size = payload.size.toLong()
            tar.putArchiveEntry(entry)
            tar.write(payload)
            tar.closeArchiveEntry()
            tar.finish()
        }
    }
}
