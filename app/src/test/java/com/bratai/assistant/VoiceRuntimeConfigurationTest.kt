package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VoiceRuntimeConfigurationTest {

    @Test
    fun supertonicConfigurationHasSafeRussianDefaults() {
        val configuration = SherpaSupertonicRuntimeConfiguration()

        assertEquals("ru", configuration.languageCode)
        assertEquals(5, configuration.speakerId)
        assertEquals(8, configuration.numSteps)
        assertEquals(2, configuration.numThreads)
    }

    @Test
    fun rejectsSpeakerIdsOutsideModelRange() {
        assertThrows(IllegalArgumentException::class.java) {
            SherpaSupertonicRuntimeConfiguration(speakerId = 10)
        }
    }

    @Test
    fun rejectsInvalidRuntimeTuningValues() {
        assertThrows(IllegalArgumentException::class.java) {
            SherpaSupertonicRuntimeConfiguration(speed = 0f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SherpaSupertonicRuntimeConfiguration(numThreads = 0)
        }
    }

    @Test
    fun rejectsModelPathsThatEscapeTheModelDirectory() {
        assertThrows(IllegalArgumentException::class.java) {
            SherpaSupertonicRuntimeConfiguration(
                voiceStyleFile = "../outside/voice.bin"
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            SherpaSupertonicRuntimeConfiguration(
                voiceStyleFile = "/outside/voice.bin"
            )
        }
    }
}
