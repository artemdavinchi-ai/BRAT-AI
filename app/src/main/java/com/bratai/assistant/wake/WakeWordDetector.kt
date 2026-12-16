package com.bratai.assistant.wake

import java.util.Locale

// Детектор слова-активатора: «брат», «братан», «эй брат».
// Активатор должен стоять В НАЧАЛЕ фразы; «брат» внутри другого
// слова (побратим, собрат) не триггерит. Слова-активаторы не
// передаются в CommandParser — только остаток фразы.
object WakeWordDetector {

    enum class Detection {
        NONE,
        WAKE_ONLY,
        COMMAND
    }

    const val ACTIVATOR = "брат"
    const val ACTIVATOR_2 = "братан"
    const val ACTIVATOR_3 = "эй брат"

    fun detect(phrase: String): Detection {

        val text = normalize(phrase)

        if (text.isBlank()) return Detection.NONE

        if (text == ACTIVATOR_3 || text.startsWith(ACTIVATOR_3 + " ")) {
            val rest = if (text == ACTIVATOR_3) {
                ""
            } else {
                text.removePrefix(ACTIVATOR_3 + " ").trim()
            }
            return if (rest.isEmpty()) Detection.WAKE_ONLY else Detection.COMMAND
        }

        if (text.startsWith(ACTIVATOR_2 + " ")) {
            val rest = text.removePrefix(ACTIVATOR_2 + " ").trim()
            return if (rest.isEmpty()) Detection.WAKE_ONLY else Detection.COMMAND
        }

        if (text.startsWith(ACTIVATOR_2)) {
            return Detection.WAKE_ONLY
        }

        if (text == ACTIVATOR) {
            return Detection.WAKE_ONLY
        }

        if (text.startsWith(ACTIVATOR + " ")) {
            val rest = text.removePrefix(ACTIVATOR + " ").trim()
            return if (rest.isEmpty()) Detection.WAKE_ONLY else Detection.COMMAND
        }

        return Detection.NONE
    }

    // Фраза без активатора: «брат, который час» → «который час».
    fun stripActivator(phrase: String): String {

        val text = normalize(phrase)

        listOf(ACTIVATOR_3, ACTIVATOR_2, ACTIVATOR).forEach { activator ->

            if (text.startsWith(activator + " ")) {
                return text.removePrefix(activator + " ").trim()
            }
        }

        return text
    }

    private fun normalize(phrase: String): String {
        return phrase
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}

// Режим прослушивания: выключено (по умолчанию) / только на экране /
// постоянно. Хранится числом в настройках.
enum class WakeMode {
    OFF,
    SCREEN,
    ALWAYS;

    companion object {
        const val DEFAULT = 0

        fun fromNumber(value: Int): WakeMode {
            return entries.firstOrNull { it.ordinal == value } ?: OFF
        }

        fun toNumber(mode: WakeMode): Int {
            return mode.ordinal
        }
    }
}
