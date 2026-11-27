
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

        // Общий вопрос: что помощник помнит о пользователе
        val asksAboutEverything =
            text.contains("что ты обо мне помнишь") ||
            text.contains("что ты знаешь обо мне") ||
            text.contains("что ты запомнил обо мне") ||
            text.contains("расскажи что ты обо мне знаешь")

        if (asksAboutEverything) {

            val facts = memory.getAll()

            if (facts.isEmpty()) {
                return "Я пока ничего о тебе не запомнил."
            }

            val details = facts.joinToString("; ") { fact ->
                "${fact.label.lowercase(Locale.ROOT)}: ${fact.value}"
            }

            return "Вот что я о тебе помню: $details"
        }

        val key = when {

            // Имя
            text.contains("как меня зовут") ||
            text.contains("моё имя") ||
            text.contains("мое имя") ||
            text.contains("напомни моё имя") ||
            text.contains("напомни мое имя") ||
            text.contains("кто я") ->
                "name"

            // Автомобиль
            text.contains("какая у меня машина") ||
            text.contains("какой у меня автомобиль") ||
            text.contains("на какой машине я езжу") ||
            text.contains("напомни какая у меня машина") ||
            text.contains("моя машина") ||
            text.contains("мой автомобиль") ->
                "vehicle"

            // Предпочтения
            text.contains("что я предпочитаю") ||
            text.contains("какие у меня предпочтения") ||
            text.contains("мои предпочтения") ||
            text.contains("напомни мои предпочтения") ->
                "preference"

            // Интересы
            text.contains("что мне нравится") ||
            text.contains("что я люблю") ||
            text.contains("какие у меня интересы") ||
            text.contains("напомни что мне нравится") ->
                "interest"

            else -> return null
        }

        val fact = memory.get(key)

        if (fact == null) {
            return when (key) {
                "name" ->
                    "Ты пока не говорил мне своё имя."

                "vehicle" ->
                    "Я пока не знаю, какая у тебя машина."

                "preference" ->
                    "Ты пока не рассказывал мне о своих предпочтениях."

                "interest" ->
                    "Ты пока не рассказывал мне о своих интересах."

                else ->
                    "Я пока не знаю ответа."
            }
        }

        return when (key) {

            "name" ->
                "Тебя зовут ${fact.value}."

            "vehicle" ->
                "Ты ездишь на ${fact.value}."

            "preference" ->
                "Ты предпочитаешь ${fact.value}."

            "interest" ->
                "Тебе нравится ${fact.value}."

            else ->
                "Я помню: ${fact.label} — ${fact.value}."
        }
    }
}
