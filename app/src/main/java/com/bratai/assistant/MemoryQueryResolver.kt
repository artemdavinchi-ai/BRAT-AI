
package com.bratai.assistant

import java.util.Locale

object MemoryQueryResolver {

    fun resolve(
        phrase: String,
        memory: LongTermMemory
    ): String? {

        val text = phrase
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removePrefix("брат ")
            .trim()

        val key = when {

            text.contains("как меня зовут") ||
            text.contains("моё имя") ||
            text.contains("мое имя") ->
                "name"

            text.contains("какая у меня машина") ||
            text.contains("какой у меня автомобиль") ||
            text.contains("моя машина") ||
            text.contains("мой автомобиль") ->
                "vehicle"

            text.contains("что я предпочитаю") ||
            text.contains("какие у меня предпочтения") ||
            text.contains("мои предпочтения") ->
                "preference"

            text.contains("что мне нравится") ||
            text.contains("что я люблю") ||
            text.contains("какие у меня интересы") ->
                "interest"

            else -> return null
        }

        val fact = memory.get(key)

        return if (fact != null) {
            "Ты говорил, что ${fact.label.lowercase(Locale.ROOT)}: ${fact.value}"
        } else {
            when (key) {
                "name" -> "Ты пока не говорил мне своё имя."
                "vehicle" -> "Я пока не знаю, какая у тебя машина."
                "preference" -> "Ты пока не рассказывал мне о своих предпочтениях."
                "interest" -> "Ты пока не рассказывал мне о своих интересах."
                else -> "Я пока не знаю ответа."
            }
        }
    }
}
