
package com.bratai.assistant

import java.util.Locale

object IntentResolver {

    fun resolve(phrase: String): AssistantIntent {

        val text = phrase
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removePrefix("брат ")
            .trim()

        val musicWords = listOf(
            "музык",
            "песн",
            "трек",
            "композици"
        )

        val desireWords = listOf(
            "хочу",
            "хочется",
            "захотелось",
            "хотелось",
            "давай",
            "послушать",
            "послушаем",
            "послушаю",
            "настроение",
            "скучно",
            "включи",
            "запусти",
            "поставь",
            "сыграй"
        )

        val controlWords = listOf(
            "пауз",
            "останов",
            "следующ",
            "предыдущ",
            "переключ",
            "пропусти",
            "скипни",
            "назад",
            "дальше"
        )

        val mentionsMusic = musicWords.any {
            text.contains(it)
        }

        val expressesDesire = desireWords.any {
            text.contains(it)
        }

        val isSpecificControl = controlWords.any {
            text.contains(it)
        }

        if (
            mentionsMusic &&
            expressesDesire &&
            !isSpecificControl
        ) {
            return AssistantIntent.ListenToMusic
        }

        return AssistantIntent.Unknown(phrase)
    }
}
