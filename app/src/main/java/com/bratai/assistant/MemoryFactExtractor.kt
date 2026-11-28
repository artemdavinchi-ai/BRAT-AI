
package com.bratai.assistant

data class ExtractedFact(
    val key: String,
    val label: String,
    val value: String,
    val additionalFacts: List<ExtractedFact> = emptyList()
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

        // Точная конструкция «руковожу службой безопасности»:
        // сохраняем должность и сферу отдельно, не полагаясь на общий разбор фразы.
        val securityLeadershipMatch = Regex(
            "^(?:я\\s+)?руковожу\\s+службой\\s+безопасности$",
            RegexOption.IGNORE_CASE
        ).matchEntire(text)

        if (securityLeadershipMatch != null) {
            context?.setTopic("work")
            return ExtractedFact(
                key = "work_role",
                label = "Род занятий",
                value = "руководитель службы безопасности",
                additionalFacts = listOf(
                    ExtractedFact(
                        key = "work_field",
                        label = "Сфера деятельности",
                        value = "безопасности"
                    )
                )
            )
        }

        // Нормализация частой ошибки распознавания в устойчивом контексте.
        // «службы/службой безответственности» здесь обычно означает
        // «службы/службой безопасности».
        fun normalizeSecurityPhrase(value: String): String =
            value.replace(
                Regex(
                    "\\bслужб(ы|ой|у|а)\\s+безответственност[ьи]\\b",
                    RegexOption.IGNORE_CASE
                )
            ) { match ->
                val ending = match.groupValues[1].lowercase()
                val serviceForm = when (ending) {
                    "ой" -> "службой"
                    "у" -> "службу"
                    "а" -> "служба"
                    else -> "службы"
                }
                "$serviceForm безопасности"
            }

        // Отдельные естественные формулировки о руководящей должности.
        val leadershipMatch = Regex(
            "^(?:я\\s+)?руковожу\\s+(.+)$",
            RegexOption.IGNORE_CASE
        ).matchEntire(text)

        if (leadershipMatch != null) {
            val responsibility = normalizeSecurityPhrase(
                leadershipMatch.groupValues[1].trim()
            )
            if (responsibility.isNotBlank()) {
                context?.setTopic("work")
                return ExtractedFact(
                    key = "work_role",
                    label = "Род занятий",
                    value = "руководишь $responsibility"
                )
            }
        }

        // Должность, названная существительным: «я начальник охраны».
        val titleMatch = Regex(
            "^я\\s+(начальник|руководитель|директор|менеджер|охранник|безопасник)\\s+(.+)$",
            RegexOption.IGNORE_CASE
        ).matchEntire(text)

        if (titleMatch != null) {
            val title = normalizeSecurityPhrase(
                "${titleMatch.groupValues[1]} ${titleMatch.groupValues[2]}".trim()
            )
            context?.setTopic("work")
            return ExtractedFact(
                key = "work_role",
                label = "Род занятий",
                value = title
            )
        }

        // Короткая формулировка «работаю в охране».
        val securityWorkMatch = Regex(
            "^(?:я\\s+)?работаю\\s+в\\s+(?:охране|службе охраны)$",
            RegexOption.IGNORE_CASE
        ).matchEntire(text)

        if (securityWorkMatch != null) {
            context?.setTopic("work")
            return ExtractedFact(
                key = "work_field",
                label = "Сфера деятельности",
                value = "охраны"
            )
        }

        // Одна фраза может содержать и должность, и сферу деятельности.
        val combinedWorkMatch = Regex(
            "^я работаю\\s+(.+?)\\s+в (?:сфере|области)\\s+(.+)$",
            RegexOption.IGNORE_CASE
        ).matchEntire(text)

        if (combinedWorkMatch != null) {
            val role = combinedWorkMatch.groupValues[1].trim()
            val field = combinedWorkMatch.groupValues[2].trim()

            if (role.isNotBlank() && field.isNotBlank()) {
                context?.setTopic("work")
                return ExtractedFact(
                    key = "work_role",
                    label = "Род занятий",
                    value = role,
                    additionalFacts = listOf(
                        ExtractedFact(
                            key = "work_field",
                            label = "Сфера деятельности",
                            value = field
                        )
                    )
                )
            }
        }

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
