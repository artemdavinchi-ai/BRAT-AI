package com.bratai.assistant.speech

import android.content.Context
import com.bratai.assistant.JsonCodec
import java.io.File
import java.io.FileOutputStream
import java.net.URL
import java.security.MessageDigest

// Менеджер офлайн-модели Vosk: скачивание в filesDir (не в APK!),
// проверка контрольной суммы, распаковка, удаление, показ размера.
class ModelManager(
    private val context: Context
) {

    companion object {
        const val MODEL_URL =
            "https://alphacephei.com/vosk/models/vosk-model-small-ru-0.22.zip"

        const val MODEL_NAME = "vosk-model-small-ru-0.22"

        // SHA-256 архива, вычислен заранее; пустая строка — проверка отключена.
        const val MODEL_SHA256 =
            "961d5ff98a17f4aa6de69864d0aa71fa5bac682301d2b5d17a3f24c5c99a46d4"

        // Точный размер архива в байтах, для честного показа перед скачиванием.
        const val MODEL_SIZE_BYTES = 46236750L
    }

    private val zipFile: File
        get() = File(context.filesDir, "$MODEL_NAME.zip")

    fun modelDir(): File {
        return File(context.filesDir, MODEL_NAME)
    }

    // Модель готова, если распакованы ключевые папки движка.
    fun isModelReady(): Boolean {

        val dir = modelDir()

        return dir.exists() &&
            File(dir, "conf").isDirectory &&
            File(dir, "am").isDirectory
    }

    fun sizeText(): String {

        if (!isModelReady()) {
            return "модель не скачана (~" +
                MODEL_SIZE_BYTES / 1024 / 1024 + " МБ)"
        }

        val bytes = modelDir().walkTopDown()
            .filter { it.isFile }
            .map { it.length() }
            .sum()

        return "${bytes / 1024 / 1024} МБ"
    }

    // Скачивание в отдельном потоке: прогресс 0..100, результат в колбэке.
    fun download(
        onProgress: (Int) -> Unit,
        onDone: (Boolean, String) -> Unit
    ) {

        Thread {

            try {

                val connection = URL(MODEL_URL).openConnection()

                connection.connect()

                val total = connection.contentLengthLong

                val input = connection.getInputStream()

                FileOutputStream(zipFile).use { output ->

                    val buffer = ByteArray(64 * 1024)

                    var read = 0L

                    var chunk: Int

                    while (input.read(buffer).also { chunk = it } > 0) {
                        output.write(buffer, 0, chunk)
                        read += chunk
                        if (total > 0) {
                            onProgress((read * 100 / total).toInt())
                        }
                    }

                    input.close()
                }

                val checksumOk = verifyChecksum()

                if (!checksumOk) {
                    zipFile.delete()
                    onDone(false, "контрольная сумма не сошлась, файл удалён")
                    return@Thread
                }

                unzip()

                zipFile.delete()

                onDone(isModelReady(), if (isModelReady()) "модель скачана" else "модель не распаковалась")

            } catch (e: Exception) {
                zipFile.delete()
                onDone(false, "не смог скачать: ${e.message}")
            }
        }.start()
    }

    fun deleteModel() {

        modelDir().deleteRecursively()
        zipFile.delete()
    }

    private fun verifyChecksum(): Boolean {

        if (MODEL_SHA256.isEmpty() || !zipFile.exists()) {
            return zipFile.exists()
        }

        val digest = MessageDigest.getInstance("SHA-256")

        zipFile.inputStream().use { input ->

            val buffer = ByteArray(64 * 1024)

            var chunk: Int

            while (input.read(buffer).also { chunk = it } > 0) {
                digest.update(buffer, 0, chunk)
            }
        }

        val actual = digest.digest()
            .joinToString("") { "%02x".format(it) }

        return actual.equals(MODEL_SHA256, ignoreCase = true)
    }

    private fun unzip() {

        val target = modelDir()
        target.mkdirs()

        java.util.zip.ZipInputStream(zipFile.inputStream().buffered()).use { zip ->

            var entry = zip.nextEntry

            val outputBuffer = ByteArray(64 * 1024)

            while (entry != null) {

                val outFile = File(target, entry.name)

                // Защита от zip-slip: файлы только внутри modelDir.
                if (!outFile.canonicalPath.startsWith(target.canonicalPath)) {
                    entry = zip.nextEntry
                    continue
                }

                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()

                    FileOutputStream(outFile).use { output ->
                        var read: Int
                        while (zip.read(outputBuffer).also { read = it } > 0) {
                            output.write(outputBuffer, 0, read)
                        }
                    }
                }

                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
    }
}
