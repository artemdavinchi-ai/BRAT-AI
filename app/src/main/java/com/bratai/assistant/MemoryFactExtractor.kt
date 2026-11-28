
package com.bratai.assistant

data class ExtractedFact(
    val key: String,
    val label: String,
    val value: String
)

object MemoryFactExtractor {

    fun extract(
        phrase: String,
        context: ConversationContext? = null
    ): ExtractedFact? {

        var text = phrase.trim()

        text = text.replace(
            Regex("^брат[,.\\s]+", RegexOption.IGNORE_CASE),
            ""
        )

        text = text.replaceFirst(
            Regex(
                "^запомни(?:\\s+что)?\\s+",
                RegexOption.IGNORE_CASE
            ),
            ""
        )

        text = text.trim().trimEnd('.', '!', '?', ',')

        if (text.isBlank()) return null

        val patterns = listOf(
            Triple(
                Regex("^меня зовут\\s+(.+)$", RegexOption.IGNORE_CASE),
                "name",
                "Имя"
            ),
            Triple(
                Regex(
                    "^(?:моя машина|мой автомобиль|у меня машина|у меня автомобиль)\\s+(.+)$",
                    RegexOption.IGNORE_CASE
                ),
                "vehicle",
                "Автомобиль"
            ),
            Triple(
                Regex("^я предпочитаю\\s+(.+)$", RegexOption.IGNORE_CASE),
                "preference",
                "Предпочтение"
            ),
            Triple(
                Regex(
                    "^(?:я слушаю|моя любимая музыка|мой любимый жанр музыки)\\s+(.+)$",
                    RegexOption.IGNORE_CASE
                ),
                "favorite_music",
                "Музыкальные предпочтения"
            ),
            Triple(
                Regex("^я люблю\\s+(.+)$", RegexOption.IGNORE_CASE),
                "interest",
                "Интерес"
            ),
            Triple(
                Regex("^мне нравится\\s+(.+)$", RegexOption.IGNORE_CASE),
                "interest",
                "Интерес"
            ),
            Triple(
                Regex(
                    "^(?:я работаю в сфере|я работаю в области|моя сфера деятельности)\\s+(.+)$",
                    RegexOption.IGNORE_CASE
                ),
                "work_field",
                "Сфера деятельности"
            ),
            Triple(
                Regex(
                    "^(?:я работаю|работаю)\\s+(?!в сфере\\s|в области\\s)(.+)$",
                    RegexOption.IGNORE_CASE
                ),
                "work_role",
                "Род занятий"
            )
        )

        for ((pattern, key, label) in patterns) {

            val match = pattern.matchEntire(text) ?: continue

            val value = match.groupValues[1].trim()

            if (value.isBlank()) return null

            if (key == "vehicle") {
                context?.setTopic("vehicle")
            } else if (key == "work_field" || key == "work_role") {
                context?.setTopic("work")
            }

            return ExtractedFact(key, label, value)
        }

        // Уточнение автомобиля по контексту
        if (context?.getTopic() == "vehicle") {

            val colorPattern = Regex(
                "^(?:она\\s+|он\\s+|цвет\\s+)?(бежевая|бежевый|чёрная|черная|чёрный|черный|белая|белый|серая|серый|синяя|синий|красная|красный|зелёная|зеленая|зелёный|зеленый)$",
                RegexOption.IGNORE_CASE
            )

            val match = colorPattern.matchEntire(text)

            if (match != null) {

                context.setTopic("vehicle")

                return ExtractedFact(
                    key = "vehicle_color",
                    label = "Цвет автомобиля",
                    value = match.groupValues[1].lowercase()
                )
            }
        }

        return null
    }
}
