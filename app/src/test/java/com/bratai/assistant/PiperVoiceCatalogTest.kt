package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PiperVoiceCatalogTest {

    @Test
    fun registersDenisForLeonAndIrinaForAmeliaWithPinnedArchives() {
        val registry = PiperVoiceCatalog.createRegistry()
        val denis = PiperVoiceCatalog.packages.single { it.descriptor.id == "piper-denis-medium" }
        val irina = PiperVoiceCatalog.packages.single { it.descriptor.id == "piper-irina-medium" }

        assertEquals("leon", denis.descriptor.profileId)
        assertEquals("amelia", irina.descriptor.profileId)
        assertEquals(SherpaPiperOnnxRuntime.RUNTIME_ID, denis.descriptor.runtimeId)
        assertEquals(SherpaPiperOnnxRuntime.RUNTIME_ID, irina.descriptor.runtimeId)
        assertEquals(
            "efa4c18e0b5e32b81d1b6df36b9d312831e5d545200e27848ef926a4cd930300",
            denis.archiveSha256
        )
        assertEquals(
            "1fc0f54e5e084fe287c07909f2f6e0ba6d857864cf800e3ab80286a4e8233008",
            irina.archiveSha256
        )
        assertTrue(registry.resolveInstalled("leon") is VoiceModelLookup.NotInstalled)
        assertTrue(registry.resolveInstalled("amelia") is VoiceModelLookup.NotInstalled)
    }

    @Test
    fun profileAssignmentsSelectTheCorrespondingRegisteredVoice() {
        val manager = VoiceProfileCatalog.createManager()
        manager.assignProfile("assistant", "amelia")
        assertEquals("amelia", manager.resolveProfile("assistant").id)
        manager.assignProfile("assistant", "leon")
        assertEquals("leon", manager.resolveProfile("assistant").id)
    }
}
