package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceProfileCatalogTest {

    @Test
    fun builtInProfileIdentitiesExistWithoutInstalledModels() {
        val manager = VoiceProfileCatalog.createManager()

        assertEquals(
            listOf("leon", "amelia", "yana", "tessa"),
            manager.getProfiles().map { it.id }
        )
        assertEquals("leon", manager.getDefaultProfile().id)
        assertNotNull(manager.getProfile("yana"))
        assertNotNull(manager.getProfile("tessa"))
    }

    @Test
    fun everyProfileHasAUserFacingDescription() {
        assertTrue(VoiceProfileCatalog.profiles.all { it.description.isNotBlank() })
    }
}
