package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceProfileAndRegistryTest {

    private val leon = VoiceProfile("leon", "Leon", "Warm, calm baritone")
    private val amelia = VoiceProfile("amelia", "Amelia", "Warm, natural voice")

    @Test
    fun mechanismAssignmentOverridesGlobalDefault() {
        val manager = VoiceProfileManager(listOf(leon, amelia), "leon")

        manager.assignProfile("speaker", "amelia")

        assertEquals(amelia, manager.resolveProfile("speaker"))
        assertEquals(leon, manager.resolveProfile("another-mechanism"))
    }

    @Test
    fun clearingMechanismAssignmentRestoresGlobalDefault() {
        val manager = VoiceProfileManager(listOf(leon, amelia), "leon")
        manager.assignProfile("speaker", "amelia")

        manager.clearAssignment("speaker")

        assertEquals(leon, manager.resolveProfile("speaker"))
        assertFalse(manager.getAssignedProfile("speaker") != null)
    }

    @Test
    fun globalDefaultCanBeChangedWithoutChangingExplicitAssignments() {
        val manager = VoiceProfileManager(listOf(leon, amelia), "leon")
        manager.assignProfile("speaker", "amelia")

        manager.setDefaultProfile("amelia")

        assertEquals(amelia, manager.resolveProfile("speaker"))
        assertEquals(amelia, manager.resolveProfile("other"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun unknownProfileCannotBeAssigned() {
        VoiceProfileManager(listOf(leon), "leon").assignProfile("speaker", "missing")
    }

    @Test
    fun registryResolvesOnlyTheRequestedProfilesReadyModel() {
        val registry = VoiceModelRegistry(
            listOf(
                VoiceModelDescriptor(
                    id = "leon-piper-1",
                    profileId = "leon",
                    runtimeId = "sherpa-onnx",
                    version = "1.0",
                    installState = VoiceModelInstallState.READY,
                    delivery = VoiceModelDelivery.BUNDLED,
                    modelLocation = "models/leon"
                ),
                VoiceModelDescriptor(
                    id = "amelia-piper-1",
                    profileId = "amelia",
                    runtimeId = "sherpa-onnx",
                    version = "1.0",
                    installState = VoiceModelInstallState.NOT_INSTALLED,
                    delivery = VoiceModelDelivery.DOWNLOADABLE
                )
            )
        )

        assertTrue(registry.resolveInstalled("leon") is VoiceModelLookup.Ready)
        assertTrue(registry.resolveInstalled("amelia") is VoiceModelLookup.NotInstalled)
        assertTrue(registry.resolveInstalled("yana") is VoiceModelLookup.NotRegistered)
    }

    @Test
    fun registryDoesNotChooseArbitrarilyBetweenReadyModels() {
        val registry = VoiceModelRegistry(
            listOf(
                readyModel("leon-v1", "leon"),
                readyModel("leon-v2", "leon")
            )
        )

        val result = registry.resolveInstalled("leon")

        assertTrue(result is VoiceModelLookup.Ambiguous)
    }

    @Test
    fun removingModelDoesNotRemoveProfileIdentity() {
        val manager = VoiceProfileManager(listOf(leon, amelia), "leon")
        val registry = VoiceModelRegistry(listOf(readyModel("leon-v1", "leon")))

        registry.remove("leon-v1")

        assertEquals(leon, manager.resolveProfile("speaker"))
        assertTrue(registry.resolveInstalled("leon") is VoiceModelLookup.NotRegistered)
    }

    private fun readyModel(id: String, profileId: String) = VoiceModelDescriptor(
        id = id,
        profileId = profileId,
        runtimeId = "test-runtime",
        version = "1",
        installState = VoiceModelInstallState.READY,
        delivery = VoiceModelDelivery.IMPORTED,
        modelLocation = "test/$id"
    )
}
