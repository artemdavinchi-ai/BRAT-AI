package com.bratai.assistant.speech

import com.bratai.assistant.JsonCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Тесты выбора движка и режимов. Android-движки проверяются на устройстве.
class SpeechTest {

    @Test
    fun cloudModeAlwaysUsesCloud() {

        assertEquals(
            EngineSelector.Selection.Cloud,
            EngineSelector.select(RecognitionMode.CLOUD, false, false)
        )

        assertEquals(
            EngineSelector.Selection.Cloud,
            EngineSelector.select(RecognitionMode.CLOUD, true, true)
        )
    }

    @Test
    fun offlineWithoutModelIsHonestError() {

        val result = EngineSelector.select(RecognitionMode.OFFLINE, true, false)

        assertTrue(result is EngineSelector.Selection.Error)
        assertEquals(
            "локальная модель не скачана",
            (result as EngineSelector.Selection.Error).message
        )
    }

    @Test
    fun offlineWithModelUsesOffline() {

        assertEquals(
            EngineSelector.Selection.Offline,
            EngineSelector.select(RecognitionMode.OFFLINE, true, true)
        )
    }

    @Test
    fun autoPicksByNetwork() {

        assertEquals(
            EngineSelector.Selection.Cloud,
            EngineSelector.select(RecognitionMode.AUTO, true, true)
        )

        assertEquals(
            EngineSelector.Selection.Offline,
            EngineSelector.select(RecognitionMode.AUTO, false, true)
        )

        assertTrue(
            EngineSelector.select(RecognitionMode.AUTO, false, false)
                is EngineSelector.Selection.Error
        )
    }

    @Test
    fun modesRoundTrip() {

        assertEquals(RecognitionMode.AUTO, RecognitionMode.fromNumber(0))
        assertEquals(RecognitionMode.CLOUD, RecognitionMode.fromNumber(1))
        assertEquals(RecognitionMode.OFFLINE, RecognitionMode.fromNumber(2))
        assertEquals(RecognitionMode.AUTO, RecognitionMode.fromNumber(42))

        assertEquals(VoiceMode.SYSTEM, VoiceMode.fromNumber(0))
        assertEquals(VoiceMode.LOCAL, VoiceMode.fromNumber(1))
        assertEquals(VoiceMode.SYSTEM, VoiceMode.fromNumber(77))
    }

    @Test
    fun voskResultParsing() {

        val final = JsonCodec.parseObject("""{"text": "который час"}""")

        assertEquals("который час", final["text"])

        val partial = JsonCodec.parseObject("""{"partial": "который"""" + " }")

        assertEquals("который", partial["partial"])

        assertNull(JsonCodec.parseObject("""{"text": ""}""")["text"]?.toString()?.ifEmpty { null })
    }

    @Test
    fun brokenVoskJsonIsHandledByEngineContract() {

        // extractText в движке ловит исключение; здесь проверяем сам кодек.
        val result = try {
            JsonCodec.parseObject("не json")
            "parsed"
        } catch (e: Exception) {
            "failed"
        }

        assertEquals("failed", result)
    }
}
