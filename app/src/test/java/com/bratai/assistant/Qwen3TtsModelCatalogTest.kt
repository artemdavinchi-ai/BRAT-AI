package com.bratai.assistant

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Qwen3TtsModelCatalogTest {

    @Test
    fun bothExistingVoiceProfilesResolveToQwenSpeakers() {
        val registry = Qwen3TtsModelCatalog.createRegistry()

        val leon = registry.get(Qwen3TtsModelCatalog.MODEL_ID)
        val amelia = registry.get("${Qwen3TtsModelCatalog.MODEL_ID}-amelia")

        assertEquals("leon", leon?.profileId)
        assertEquals("ryan", (leon?.runtimeConfiguration as Qwen3TtsRuntimeConfiguration).speakerName)
        assertEquals("amelia", amelia?.profileId)
        assertEquals("vivian", (amelia?.runtimeConfiguration as Qwen3TtsRuntimeConfiguration).speakerName)
        assertEquals(Qwen3TtsRuntime.RUNTIME_ID, leon?.runtimeId)
        assertEquals(Qwen3TtsRuntime.RUNTIME_ID, amelia?.runtimeId)
    }

    @Test
    fun restoringOneInstalledQwenPackageMakesBothProfilesReady() {
        val root = createTempDir(prefix = "brat-qwen-catalog")
        try {
            val installed = File(
                FileVoiceModelResourceStorage(root).installedDirectory(Qwen3TtsModelCatalog.MODEL_ID),
                ""
            )
            assertTrue(installed.mkdirs())
            Qwen3TtsModelCatalog.packageDefinition.artifacts.forEach { artifact ->
                val file = File(installed, artifact.fileName)
                file.parentFile?.mkdirs()
                val expectedSize = artifact.expectedSizeBytes
                if (expectedSize != null) {
                    java.io.RandomAccessFile(file, "rw").use { it.setLength(expectedSize) }
                } else {
                    file.writeBytes(byteArrayOf(1))
                }
            }

            val registry = Qwen3TtsModelCatalog.createRegistry()
            assertTrue(Qwen3TtsModelCatalog.restoreInstalledModel(root, registry))

            val leon = registry.resolveInstalled("leon") as VoiceModelLookup.Ready
            val amelia = registry.resolveInstalled("amelia") as VoiceModelLookup.Ready
            assertEquals(installed.canonicalPath, leon.model.modelLocation)
            assertEquals(installed.canonicalPath, amelia.model.modelLocation)
            assertEquals("ryan", (leon.model.runtimeConfiguration as Qwen3TtsRuntimeConfiguration).speakerName)
            assertEquals("vivian", (amelia.model.runtimeConfiguration as Qwen3TtsRuntimeConfiguration).speakerName)
        } finally {
            root.deleteRecursively()
        }
    }
}
