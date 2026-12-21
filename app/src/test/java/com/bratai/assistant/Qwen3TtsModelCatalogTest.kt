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
        val sirena = registry.get("${Qwen3TtsModelCatalog.MODEL_ID}-sirena")

        assertEquals("leon", leon?.profileId)
        assertEquals("ryan", (leon?.runtimeConfiguration as Qwen3TtsRuntimeConfiguration).speakerName)
        assertEquals("amelia", amelia?.profileId)
        assertEquals("vivian", (amelia?.runtimeConfiguration as Qwen3TtsRuntimeConfiguration).speakerName)
        assertEquals("sirena", sirena?.profileId)
        assertEquals("serena", (sirena?.runtimeConfiguration as Qwen3TtsRuntimeConfiguration).speakerName)
        assertEquals(Qwen3TtsRuntime.RUNTIME_ID, leon?.runtimeId)
        assertEquals(Qwen3TtsRuntime.RUNTIME_ID, amelia?.runtimeId)
        assertEquals(Qwen3TtsRuntime.RUNTIME_ID, sirena?.runtimeId)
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
            val configuration = Qwen3TtsRuntimeConfiguration()
            File(installed, configuration.talkerModelFile).writeBytes(byteArrayOf(1))
            File(installed, configuration.codecModelFile).writeBytes(byteArrayOf(2))

            val registry = Qwen3TtsModelCatalog.createRegistry()
            assertTrue(Qwen3TtsModelCatalog.restoreInstalledModel(root, registry))

            val leon = registry.resolveInstalled("leon") as VoiceModelLookup.Ready
            val amelia = registry.resolveInstalled("amelia") as VoiceModelLookup.Ready
            val sirena = registry.resolveInstalled("sirena") as VoiceModelLookup.Ready
            assertEquals(installed.canonicalPath, leon.model.modelLocation)
            assertEquals(installed.canonicalPath, amelia.model.modelLocation)
            assertEquals("ryan", (leon.model.runtimeConfiguration as Qwen3TtsRuntimeConfiguration).speakerName)
            assertEquals("vivian", (amelia.model.runtimeConfiguration as Qwen3TtsRuntimeConfiguration).speakerName)
            assertEquals(installed.canonicalPath, sirena.model.modelLocation)
            assertEquals("serena", (sirena.model.runtimeConfiguration as Qwen3TtsRuntimeConfiguration).speakerName)
        } finally {
            root.deleteRecursively()
        }
    }
}
