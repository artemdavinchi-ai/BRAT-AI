package com.bratai.assistant

import java.util.Locale

object MemoryQueryResolver {

    fun resolve(
        phrase: String,
        memory: LongTermMemory,
        context: ConversationContext? = null
    ): String? {

        val text = phrase
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .replace("ё", "е")
            .removePrefix("брат ")
            .trim()

        val topic = context?.getTopic()

        val asksAboutEverything =
            text.contains("что ты обо мне помнишь") ||
            text.contains("что еще ты обо мне помнишь") ||
            text.contains("что ты знаешь обо мне") ||
            text.contains("что еще ты знаешь обо мне") ||
            text.contains("что ты запомнил обо мне") ||
            text.contains("что еще ты запомнил обо мне") ||
            text.contains("расскажи что ты обо мне знаешь") ||
            text.contains("расскажи что ты обо мне помнишь") ||
            text.contains("что ты уже знаешь обо мне") ||
            text.contains("что ты уже помнишь обо мне") ||
            text.contains("что ты помнишь обо мне") ||
            text.contains("что помнишь обо мне") ||
            text.contains("что знаешь обо мне") ||
            text.contains("что запомнил обо мне") ||
            text.contains("что ты обо мне запомнил") ||
            text.contains("перечисли что ты обо мне помнишь") ||
            text.contains("перечисли что ты обо мне знаешь") ||
            text.contains("перечисли все что ты обо мне знаешь") ||
            text.contains("перечисли все что ты обо мне помнишь") ||
            text.contains("какие факты ты обо мне помнишь") ||
            text.contains("какие факты ты обо мне знаешь") ||
            text.contains("какую информацию ты обо мне помнишь") ||
            text.contains("какую информацию ты обо мне знаешь") ||
            text.contains("какую информацию ты сохранил обо мне") ||
            text.contains("что тебе известно обо мне") ||
            text.contains("что тебе известно про меня") ||
            text.contains("напомни что ты обо мне знаешь") ||
            text.contains("напомни что ты обо мне помнишь")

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

        // Определяем составной вопрос по двум независимым частям:
        // пользователь спрашивает и о должности, и о сфере деятельности.
        // Так БРАТ понимает новые формулировки, а не только точные заготовки.
        val asksWorkRolePart = listOf(
            "кем я работаю",
            "какая у меня должность",
            "моя должность",
            "какая у меня профессия",
            "кто я по должности",
            "какая моя роль",
            "моя роль на работе"
        ).any { marker -> text.contains(marker) }

        val asksWorkFieldPart = listOf(
            "в какой сфере",
            "в какой области",
            "чем я занимаюсь",
            "сфера деятельности",
            "сфера моей работы",
            "направление моей работы",
            "в какой отрасли"
        ).any { marker -> text.contains(marker) }

        val asksWorkSummary =
            (asksWorkRolePart && asksWorkFieldPart) ||
            text.contains("расскажи о моей должности и сфере деятельности") ||
            text.contains("моя должность и сфера деятельности")

        if (asksWorkSummary) {
            val roleFact = memory.get("work_role")
            val fieldFact = memory.get("work_field")

            if (roleFact == null && fieldFact == null) {
                return "Ты пока не рассказывал мне о своей должности и сфере деятельности."
            }

            val roleAnswer = roleFact?.let { fact ->
                if (fact.value.startsWith("руководишь ", ignoreCase = true)) {
                    "Ты ${fact.value}."
                } else {
                    "Твоя должность — ${fact.value}."
                }
            }

            val fieldAnswer = fieldFact?.let { fact ->
                "Ты работаешь в сфере ${fact.value}."
            }

            return listOfNotNull(roleAnswer, fieldAnswer).joinToString(" ")
        }

        // Вопросы с местоимениями трактуем относительно текущей темы.
        val asksVehicleColorByPronoun =
            topic == "vehicle" && (
                text.contains("какого она цвета") ||
                text.contains("какого цвета она") ||
                text.contains("она какого цвета") ||
                text.contains("а ее цвет какой") ||
                text.contains("а её цвет какой") ||
                text.contains("какой у нее цвет") ||
                text.contains("какой у неё цвет") ||
                text.contains("какого она цвета")
            )

        val asksVehicleByPronoun =
            topic == "vehicle" && (
                text.contains("какая у нее модель") ||
                text.contains("какая у неё модель") ||
                text.contains("что это за машина") ||
                text.contains("что это за автомобиль") ||
                text.contains("напомни какая она")
            )

        // Уточняющие вопросы о работе связываем с ранее названной сферой.
        val asksWorkRoleByContext =
            topic == "work" && (
                text.contains("кем я работаю") ||
                text.contains("какая у меня должность") ||
                text.contains("моя должность") ||
                text.contains("какая у меня профессия")
            )

        val asksWorkByContext =
            topic == "work" && (
                text.contains("что ты знаешь о моей работе") ||
                text.contains("что ты помнишь о моей работе") ||
                text.contains("что тебе известно о моей работе") ||
                text.contains("расскажи о моей работе") ||
                text.contains("напомни о моей работе") ||
                text.contains("а в какой сфере") ||
                text.contains("в какой сфере") ||
                text.contains("а чем я занимаюсь") ||
                text.contains("чем я занимаюсь") ||
                text.contains("какая у меня работа") ||
                text.contains("что за работа у меня") ||
                text == "моя работа"
            )

        val key = when {

            text.contains("как меня зовут") ||
            text.contains("моё имя") ||
            text.contains("мое имя") ||
            text.contains("напомни моё имя") ||
            text.contains("напомни мое имя") ||
            text.contains("кто я") ->
                "name"

            asksVehicleColorByPronoun ||
            text.contains("какого цвета моя машина") ||
            text.contains("какого цвета мой автомобиль") ||
            text.contains("цвет моей машины") ||
            text.contains("цвет моего автомобиля") ||
            text.contains("какой цвет у машины") ->
                "vehicle_color"

            asksVehicleByPronoun ||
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

            text.contains("какую музыку я слушаю") ||
            text.contains("какую музыку я люблю") ||
            text.contains("какая музыка мне нравится") ||
            text.contains("мои музыкальные предпочтения") ||
            text.contains("какой мой любимый жанр музыки") ->
                "favorite_music"

            text.contains("что мне нравится") ||
            text.contains("что я люблю") ||
            text.contains("какие у меня интересы") ||
            text.contains("напомни что мне нравится") ->
                "interest"

            asksWorkRoleByContext ||
            text.contains("кем я работаю") ||
            text.contains("какая у меня должность") ||
            text.contains("моя должность") ||
            text.contains("какая у меня профессия") ->
                "work_role"

            asksWorkByContext ||
            text.contains("в какой сфере я работаю") ||
            text.contains("в какой области я работаю") ||
            text.contains("какая у меня сфера деятельности") ||
            text.contains("моя сфера деятельности") ||
            text.contains("сфера моей работы") ||
            text.contains("что ты знаешь о моей работе") ||
            text.contains("что ты помнишь о моей работе") ||
            text.contains("что тебе известно о моей работе") ||
            text.contains("расскажи о моей работе") ||
            text.contains("напомни о моей работе") ||
            text.contains("какая у меня работа") ||
            text.contains("чем я занимаюсь") ||
            text.contains("где я работаю") ||
            text.contains("напомни где я работаю") ->
                "work_field"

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

                "favorite_music" ->
                    "Ты пока не рассказывал мне, какую музыку слушаешь."

                "work_field" ->
                    "Ты пока не рассказывал мне, в какой сфере работаешь."

                "work_role" ->
                    "Ты пока не рассказывал мне, кем работаешь."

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

            "favorite_music" ->
                "Ты слушаешь ${fact.value}."

            "work_field" ->
                "Ты работаешь в сфере ${fact.value}."

            "work_role" -> when {
                fact.value.startsWith("руководишь ", ignoreCase = true) ->
                    "Ты ${fact.value}."

                Regex(
                    "^(начальник|руководитель|директор|менеджер|охранник|безопасник)\\b",
                    RegexOption.IGNORE_CASE
                ).containsMatchIn(fact.value) ->
                    "Твоя должность — ${fact.value}."

                else ->
                    "Ты работаешь ${fact.value}."
            }

            else ->
                "Я помню: ${fact.label} — ${fact.value}."
        }
    }
}
