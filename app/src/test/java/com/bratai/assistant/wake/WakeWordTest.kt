package com.bratai.assistant.wake

import org.junit.Assert.assertEquals
import org.junit.Test

// Тесты слова-активатора и режимов прослушивания.
class WakeWordTest {

    @Test
    fun threeActivatorVariants() {

        assertEquals(
            WakeWordDetector.Detection.COMMAND,
            WakeWordDetector.detect("брат, который час")
        )

        assertEquals(
            WakeWordDetector.Detection.COMMAND,
            WakeWordDetector.detect("братан включи музыку")
        )

        assertEquals(
            WakeWordDetector.Detection.COMMAND,
            WakeWordDetector.detect("Эй брат, открой телеграм")
        )
    }

    @Test
    fun bareActivatorIsWakeOnly() {

        assertEquals(
            WakeWordDetector.Detection.WAKE_ONLY,
            WakeWordDetector.detect("Брат")
        )

        assertEquals(
            WakeWordDetector.Detection.WAKE_ONLY,
            WakeWordDetector.detect("братан")
        )

        assertEquals(
            WakeWordDetector.Detection.WAKE_ONLY,
            WakeWordDetector.detect("эй брат")
        )
    }

    @Test
    fun activatorInsideWordDoesNotTrigger() {

        assertEquals(
            WakeWordDetector.Detection.NONE,
            WakeWordDetector.detect("побратим, привет")
        )

        assertEquals(
            WakeWordDetector.Detection.NONE,
            WakeWordDetector.detect("собрался уже?")
        )
    }

    @Test
    fun phraseWithoutActivatorDoesNotStart() {

        assertEquals(
            WakeWordDetector.Detection.NONE,
            WakeWordDetector.detect("который час")
        )

        assertEquals(
            WakeWordDetector.Detection.NONE,
            WakeWordDetector.detect("включи музыку")
        )
    }

    @Test
    fun activatorInMiddleDoesNotTrigger() {

        // «Брат» не в начале фразы — не активатор.
        assertEquals(
            WakeWordDetector.Detection.NONE,
            WakeWordDetector.detect("а брат ты где был")
        )
    }

    @Test
    fun stripActivatorLeavesCommand() {

        assertEquals("который час", WakeWordDetector.stripActivator("брат, который час"))
        assertEquals("включи музыку", WakeWordDetector.stripActivator("Братан включи музыку"))
        assertEquals("открой телеграм", WakeWordDetector.stripActivator("эй брат открой телеграм"))
        assertEquals("который час", WakeWordDetector.stripActivator("который час"))
    }

    @Test
    fun wakeModeRoundTrip() {

        assertEquals(WakeMode.OFF, WakeMode.fromNumber(0))
        assertEquals(WakeMode.SCREEN, WakeMode.fromNumber(1))
        assertEquals(WakeMode.ALWAYS, WakeMode.fromNumber(2))

        // Мусорное число не роняет — возвращается выключено.
        assertEquals(WakeMode.OFF, WakeMode.fromNumber(99))

        assertEquals(0, WakeMode.toNumber(WakeMode.OFF))
        assertEquals(2, WakeMode.toNumber(WakeMode.ALWAYS))
    }

    @Test
    fun offIsDefault() {
        assertEquals(WakeMode.OFF, WakeMode.fromNumber(WakeMode.DEFAULT))
    }
}
