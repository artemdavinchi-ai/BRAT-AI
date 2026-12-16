package com.bratai.assistant.ui

import com.bratai.assistant.wake.WakeMode
import com.bratai.assistant.ui.theme.Theme

// Состояния пилюли статуса и сферы — плюс чистая логика текстов,
// которую можно тестировать на JVM без Android.

enum class PillState {
    READY,
    LISTENING,
    WORKING,
    MIC_DENIED
}

enum class OrbState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING
}

object PillFormatter {

    fun text(state: PillState, wakeMode: WakeMode): String {

        return when (state) {

            PillState.READY -> "Готов · " + wakePart(wakeMode)

            PillState.LISTENING -> "Слушаю"

            PillState.WORKING -> "Выполняю…"

            PillState.MIC_DENIED -> "Нет доступа к микрофону"
        }
    }

    fun wakePart(wakeMode: WakeMode): String {

        return when (wakeMode) {

            WakeMode.OFF -> "прослушивание выключено"
            WakeMode.SCREEN -> "прослушивание: на экране"
            WakeMode.ALWAYS -> "прослушивание: постоянно"
        }
    }

    fun dotColor(state: PillState): Int {

        return when (state) {

            PillState.READY -> Theme.SUCCESS
            PillState.LISTENING -> Theme.ACCENT
            PillState.WORKING -> Theme.ACCENT
            PillState.MIC_DENIED -> Theme.ERROR
        }
    }

    fun pulsing(state: PillState): Boolean {
        return state == PillState.LISTENING
    }
}

// Подсказка под сферой: в простое две строки с выделением,
// при распознавании — живой текст (не более трёх строк).
object HintFormatter {

    const val IDLE_FIRST = "Слушаю. Скажи "
    const val IDLE_BOLD = "что-нибудь"
    const val IDLE_SECOND = "или нажми на сферу."

    fun isIdle(recognized: String?): Boolean {
        return recognized.isNullOrBlank()
    }

    // Живой текст: обрезаем до трёх строк по ~38 символов.
    fun liveText(recognized: String): String {

        val text = recognized.trim()

        if (text.length <= 38 * 3) {
            return text
        }

        return text.take(38 * 3 - 1) + "…"
    }
}

// Подписи ярлыков.
object TileFormatter {

    fun facts(count: Int): String = plural(count, "факт", "факта", "фактов")

    fun phrases(count: Int): String = plural(count, "фраза", "фразы", "фраз")

    fun events(count: Int): String = plural(count, "важный", "важных", "важных")

    fun offline(modelReady: Boolean): String {
        return if (modelReady) "готов" else "нет модели"
    }

    // Русские формы: 1 факт / 2 факта / 5 фактов.
    fun plural(n: Int, one: String, few: String, many: String): String {

        val mod100 = n % 100
        val mod10 = n % 10

        return when {
            mod100 in 11..14 -> "$n $many"
            mod10 == 1 -> "$n $one"
            mod10 in 2..4 -> "$n $few"
            else -> "$n $many"
        }
    }
}

// Куда ведут ярлыки и шестерёнка — проверяется тестом.
object MainRoutes {

    const val MEMORY = "MemoryScreen"
    const val JOURNAL = "UnderstandingLogScreen"
    const val EVENTS = "NotificationsScreen"
    const val OFFLINE = "SpeechScreen"
    const val SETTINGS = "SpeechScreen"

    fun target(tile: String): String {

        return when (tile) {

            "memory" -> MEMORY
            "journal" -> JOURNAL
            "events" -> EVENTS
            "offline" -> OFFLINE
            "settings" -> SETTINGS

            else -> MEMORY
        }
    }
}

// Качество сети для строки «Распознавание».
object NetworkLabel {

    const val GOOD = "качество сети: хорошее"
    const val BAD = "качество сети: плохое"
    const val NONE = "нет сети"

    fun label(networkAvailable: Boolean, validated: Boolean): String {

        return when {
            !networkAvailable -> NONE
            validated -> GOOD
            else -> BAD
        }
    }
}
