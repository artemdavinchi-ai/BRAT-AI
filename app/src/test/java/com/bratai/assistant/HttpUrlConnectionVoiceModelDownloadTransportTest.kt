package com.bratai.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.nio.file.Files

class HttpUrlConnectionVoiceModelDownloadTransportTest {

    @Test
    fun rejectsPlainHttpBeforeOpeningAConnection() {
        val root = Files.createTempDirectory("brat-voice-http").toFile()
        val destination = File(root, "model.archive")

        try {
            assertThrows(IllegalArgumentException::class.java) {
                HttpUrlConnectionVoiceModelDownloadTransport().download(
                    "http://127.0.0.1:1/model.archive",
                    destination,
                    isCancelled = { false },
                    onProgress = { _, _ -> }
                )
            }
            assertFalse(destination.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsInvalidDownloadLimits() {
        assertThrows(IllegalArgumentException::class.java) {
            HttpUrlConnectionVoiceModelDownloadTransport(maxDownloadBytes = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            HttpUrlConnectionVoiceModelDownloadTransport(maxRedirects = 11)
        }
    }
}
