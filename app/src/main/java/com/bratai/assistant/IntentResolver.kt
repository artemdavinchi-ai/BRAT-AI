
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
            "композици",
            "послушать"
        )

        val listeningIntent = listOf(
            "хочу",
            "давай",
            "включи",
            "запусти",
            "поставь",
            "послушать",
            "послушаем",
            "что нибудь",
            "что-нибудь",
            "скучно",
            "настроение"
        )

        val mentionsMusic = musicWords.any {
            text.contains(it)
        }

        val expressesDesire = listeningIntent.any {
            text.contains(it)
        }

        if (mentionsMusic && expressesDesire) {
            return AssistantIntent.ListenToMusic
        }

        return AssistantIntent.Unknown(phrase)
    }
}
