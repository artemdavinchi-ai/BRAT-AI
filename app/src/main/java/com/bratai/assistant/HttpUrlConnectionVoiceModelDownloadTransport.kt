package com.bratai.assistant

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CancellationException

/**
 * HTTPS-only downloader with bounded redirects, timeouts and byte limits.
 * Redirects are followed manually so HTTPS can never downgrade to HTTP.
 */
class HttpUrlConnectionVoiceModelDownloadTransport(
    private val connectTimeoutMillis: Int = 15_000,
    private val readTimeoutMillis: Int = 30_000,
    private val maxRedirects: Int = 5,
    private val maxDownloadBytes: Long = 2L * 1024 * 1024 * 1024
) : VoiceModelDownloadTransport {

    init {
        require(connectTimeoutMillis > 0) { "Connect timeout must be positive" }
        require(readTimeoutMillis > 0) { "Read timeout must be positive" }
        require(maxRedirects in 0..10) { "Redirect limit must be between 0 and 10" }
        require(maxDownloadBytes > 0) { "Download size limit must be positive" }
    }

    override fun download(
        url: String,
        destination: File,
        isCancelled: () -> Boolean,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit
    ) {
        var currentUrl = URL(url)
        require(currentUrl.protocol.equals("https", ignoreCase = true)) {
            "Voice model downloads must use HTTPS"
        }
        require(currentUrl.host.isNotBlank() && currentUrl.userInfo == null) {
            "Voice model download URL must have a host and must not contain credentials"
        }

        try {
            for (redirectCount in 0..maxRedirects) {
                checkCancelled(isCancelled)
                require(currentUrl.protocol.equals("https", ignoreCase = true)) {
                    "HTTPS downgrade redirect was rejected"
                }

                val connection = currentUrl.openConnection() as? HttpURLConnection
                    ?: throw IOException("Unsupported model download connection")
                connection.instanceFollowRedirects = false
                connection.connectTimeout = connectTimeoutMillis
                connection.readTimeout = readTimeoutMillis
                connection.useCaches = false
                connection.setRequestProperty("Accept-Encoding", "identity")
                connection.setRequestProperty("User-Agent", "BRAT-AI-VoiceResourceManager")

                try {
                    val status = connection.responseCode
                    if (status in REDIRECT_CODES) {
                        if (redirectCount == maxRedirects) {
                            throw IOException("Model download exceeded the redirect limit")
                        }
                        val location = connection.getHeaderField("Location")
                            ?: throw IOException("Model download redirect has no Location header")
                        val redirectedUrl = URL(currentUrl, location)
                        if (!redirectedUrl.protocol.equals("https", ignoreCase = true)) {
                            throw IOException("HTTPS downgrade redirect was rejected")
                        }
                        if (redirectedUrl.host.isBlank() || redirectedUrl.userInfo != null) {
                            throw IOException("Unsafe model download redirect URL")
                        }
                        currentUrl = redirectedUrl
                        continue
                    }

                    if (status !in 200..299) {
                        throw IOException("Model download failed with HTTP status $status")
                    }

                    val contentLength = connection.contentLengthLong.takeIf { it >= 0L }
                    contentLength?.let {
                        require(it <= maxDownloadBytes) {
                            "Model archive exceeds the download size limit"
                        }
                    }

                    destination.parentFile?.let {
                        check(it.isDirectory || it.mkdirs()) {
                            "Cannot create model download directory"
                        }
                    }

                    var downloaded = 0L
                    var lastProgressNanos = 0L
                    BufferedInputStream(connection.inputStream).use { input ->
                        BufferedOutputStream(FileOutputStream(destination, false)).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                checkCancelled(isCancelled)
                                val count = input.read(buffer)
                                if (count < 0) break
                                if (count == 0) continue

                                val increment = count.toLong()
                                require(downloaded <= maxDownloadBytes - increment) {
                                    "Model archive exceeded the download size limit"
                                }
                                downloaded += increment
                                output.write(buffer, 0, count)

                                val nowNanos = System.nanoTime()
                                if (lastProgressNanos == 0L ||
                                    nowNanos - lastProgressNanos >= PROGRESS_INTERVAL_NANOS
                                ) {
                                    onProgress(downloaded, contentLength)
                                    lastProgressNanos = nowNanos
                                }
                            }
                        }
                    }

                    if (contentLength != null) {
                        require(downloaded == contentLength) {
                            "Downloaded archive size does not match Content-Length"
                        }
                    }
                    checkCancelled(isCancelled)
                    onProgress(downloaded, contentLength)
                    return
                } finally {
                    connection.disconnect()
                }
            }

            throw IOException("Model download redirect handling failed")
        } catch (error: Throwable) {
            runCatching { destination.delete() }
            throw error
        }
    }

    private fun checkCancelled(isCancelled: () -> Boolean) {
        if (isCancelled()) {
            throw CancellationException("Voice model download was cancelled")
        }
    }

    companion object {
        private const val PROGRESS_INTERVAL_NANOS = 250_000_000L

        private val REDIRECT_CODES = setOf(
            HttpURLConnection.HTTP_MOVED_PERM,
            HttpURLConnection.HTTP_MOVED_TEMP,
            HttpURLConnection.HTTP_SEE_OTHER,
            307,
            308
        )
    }
}
