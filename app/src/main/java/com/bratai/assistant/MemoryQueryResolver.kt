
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

            text.contains("как меня зовут") ||
            text.contains("моё имя") ||
            text.contains("мое имя") ||
            text.contains("напомни моё имя") ||
            text.contains("напомни мое имя") ||
            text.contains("кто я") ->
                "name"

            text.contains("какого она цвета") ||
            text.contains("какого цвета моя машина") ||
            text.contains("какого цвета мой автомобиль") ||
            text.contains("цвет моей машины") ||
            text.contains("цвет моего автомобиля") ||
            text.contains("какой цвет у машины") ->
                "vehicle_color"

            text.contains("какая у меня машина") ||
            text.contains("какой у меня автомобиль") ||
            text.contains("на какой машине я езжу") ||
            text.contains("напомни какая у меня машина") ||
            text.contains("моя машина") ||
            text.contains("мой автомобиль") ->
                "vehicle"

            text.contains("что я предпочитаю") ||
            text.contains("какие у меня предпочтения") ||
            text.contains("мои предпочтения") ||
            text.contains("напомни мои предпочтения") ->
                "preference"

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

                "vehicle_color" ->
                    "Ты пока не говорил мне цвет своей машины."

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

            "vehicle_color" ->
                "Твоя машина ${fact.value}."

            "preference" ->
                "Ты предпочитаешь ${fact.value}."

            "interest" ->
                "Тебе нравится ${fact.value}."

            else ->
                "Я помню: ${fact.label} — ${fact.value}."
        }
    }
}
