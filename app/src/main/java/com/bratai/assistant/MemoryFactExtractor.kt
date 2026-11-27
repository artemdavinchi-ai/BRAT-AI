
package com.bratai.assistant

data class ExtractedFact(
    val key: String,
    val label: String,
    val value: String
)

object MemoryFactExtractor {

    fun extract(phrase: String): ExtractedFact? {

        var text = phrase.trim()

        // Убираем обращение к помощнику
        text = text.replace(
            Regex("^брат[,.\\s]+", RegexOption.IGNORE_CASE),
            ""
        )

        // Убираем явную просьбу запомнить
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
                Regex("^я люблю\\s+(.+)$", RegexOption.IGNORE_CASE),
                "interest",
                "Интерес"
            ),
            Triple(
                Regex("^мне нравится\\s+(.+)$", RegexOption.IGNORE_CASE),
                "interest",
                "Интерес"
            )
        )

        for ((pattern, key, label) in patterns) {

            val match = pattern.matchEntire(text) ?: continue

            val value = match.groupValues[1]
                .trim()
                .trimEnd('.', '!', '?', ',')

            if (value.isBlank()) return null

            return ExtractedFact(
                key = key,
                label = label,
                value = value
            )
        }

        return null
    }
}
