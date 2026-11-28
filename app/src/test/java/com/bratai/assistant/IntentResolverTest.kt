package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntentResolverTest {

    @Test
    fun recognizesMusicPlaybackIntent() {
        val result = IntentResolver.resolve("Включи музыку")

        assertEquals(1, result.candidates.size)
        assertEquals(AssistantIntent.ListenToMusic, result.candidates.first().intent)
        assertFalse(result.needsClarification)
    }

    @Test
    fun recognizesPauseIntent() {
        val result = IntentResolver.resolve("Поставь музыку на паузу")

        assertEquals(1, result.candidates.size)
        assertEquals(
            AssistantIntent.ControlMusic(MusicAction.PAUSE),
            result.candidates.first().intent
        )
        assertFalse(result.needsClarification)
    }

    @Test
    fun asksForClarificationWhenMusicIntentsConflict() {
        val result = IntentResolver.resolve("Включи музыку и поставь на паузу")

        assertTrue(result.needsClarification)
        assertEquals(ConfidenceLevel.LOW, result.confidence)
    }

    @Test
    fun handlesBlankInputSafely() {
        val result = IntentResolver.resolve("   ")

        assertTrue(result.candidates.isEmpty())
        assertTrue(result.needsClarification)
        assertEquals(ConfidenceLevel.LOW, result.confidence)
    }
}
