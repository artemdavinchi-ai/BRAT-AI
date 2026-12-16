package com.bratai.assistant.ui

import com.bratai.assistant.wake.WakeMode
import com.bratai.assistant.ui.theme.Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Логика главного экрана: тексты пилюли, подписи ярлыков, подсказка,
// роутинг нажатий, метка сети. Отрисовка проверяется на устройстве.
class MainUiLogicTest {

    @Test
    fun pillTextsForFourStates() {

        assertEquals(
            "Готов · прослушивание выключено",
            PillFormatter.text(PillState.READY, WakeMode.OFF)
        )

        assertEquals("Слушаю", PillFormatter.text(PillState.LISTENING, WakeMode.OFF))
        assertEquals("Выполняю…", PillFormatter.text(PillState.WORKING, WakeMode.OFF))
        assertEquals(
            "Нет доступа к микрофону",
            PillFormatter.text(PillState.MIC_DENIED, WakeMode.OFF)
        )
    }

    @Test
    fun readyTextDependsOnWakeMode() {

        assertEquals(
            "Готов · прослушивание: на экране",
            PillFormatter.text(PillState.READY, WakeMode.SCREEN)
        )

        assertEquals(
            "Готов · прослушивание: постоянно",
            PillFormatter.text(PillState.READY, WakeMode.ALWAYS)
        )
    }

    @Test
    fun dotColorsMatchStates() {

        assertEquals(Theme.SUCCESS, PillFormatter.dotColor(PillState.READY))
        assertEquals(Theme.ACCENT, PillFormatter.dotColor(PillState.LISTENING))
        assertEquals(Theme.ACCENT, PillFormatter.dotColor(PillState.WORKING))
        assertEquals(Theme.ERROR, PillFormatter.dotColor(PillState.MIC_DENIED))
    }

    @Test
    fun onlyListeningPulses() {

        assertFalse(PillFormatter.pulsing(PillState.READY))
        assertTrue(PillFormatter.pulsing(PillState.LISTENING))
        assertFalse(PillFormatter.pulsing(PillState.WORKING))
        assertFalse(PillFormatter.pulsing(PillState.MIC_DENIED))
    }

    @Test
    fun tileSubtitles() {

        assertEquals("12 фактов", TileFormatter.facts(12))
        assertEquals("1 факт", TileFormatter.facts(1))
        assertEquals("2 факта", TileFormatter.facts(2))
        assertEquals("5 фактов", TileFormatter.facts(5))
        assertEquals("21 факт", TileFormatter.facts(21))
        assertEquals("22 факта", TileFormatter.facts(22))
        assertEquals("11 фактов", TileFormatter.facts(11))

        assertEquals("40 фраз", TileFormatter.phrases(40))
        assertEquals("1 фраза", TileFormatter.phrases(1))

        assertEquals("3 важных", TileFormatter.events(3))
        assertEquals("1 важный", TileFormatter.events(1))

        assertEquals("готов", TileFormatter.offline(true))
        assertEquals("нет модели", TileFormatter.offline(false))
    }

    @Test
    fun liveHintIsTruncatedToThreeLines() {

        assertEquals("привет", HintFormatter.liveText("привет"))

        val long = "а".repeat(200)

        val cut = HintFormatter.liveText(long)

        assertTrue(cut.length <= 38 * 3)
        assertTrue(cut.endsWith("…"))
    }

    @Test
    fun idleHintDetection() {

        assertTrue(HintFormatter.isIdle(null))
        assertTrue(HintFormatter.isIdle("  "))
        assertFalse(HintFormatter.isIdle("брат включи музыку"))
    }

    @Test
    fun routesForTilesAndSettings() {

        assertEquals(MainRoutes.MEMORY, MainRoutes.target("memory"))
        assertEquals(MainRoutes.JOURNAL, MainRoutes.target("journal"))
        assertEquals(MainRoutes.EVENTS, MainRoutes.target("events"))
        assertEquals(MainRoutes.OFFLINE, MainRoutes.target("offline"))
        assertEquals(MainRoutes.SETTINGS, MainRoutes.target("settings"))
    }

    @Test
    fun networkLabel() {

        assertEquals(NetworkLabel.GOOD, NetworkLabel.label(true, true))
        assertEquals(NetworkLabel.BAD, NetworkLabel.label(true, false))
        assertEquals(NetworkLabel.NONE, NetworkLabel.label(false, false))
    }
}
