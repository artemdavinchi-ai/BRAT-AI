
package com.bratai.assistant

import java.util.Locale

object IntentResolver {

    private data class Candidate(
        val intent: AssistantIntent,
        val score: Int
    )

    fun resolve(phrase: String): AssistantIntent {

        val text = phrase
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removePrefix("брат ")
            .trim()

        if (text.isBlank()) {
            return AssistantIntent.Unknown(phrase)
        }

        // Признаки музыкальной темы
        val musicWords = listOf(
            "музык",
            "песн",
            "трек",
            "композици"
        )

        // Признаки желания послушать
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

        // Признаки конкретного управления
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

        val hasMusicTopic = musicWords.any {
            text.contains(it)
        }

        val hasDesire = desireWords.any {
            text.contains(it)
        }

        val hasSpecificControl = controlWords.any {
            text.contains(it)
        }

        // Формируем кандидатов
        val candidates = mutableListOf<Candidate>()

        if (hasMusicTopic && !hasSpecificControl) {

            var score = 0

            if (hasMusicTopic) score += 2
            if (hasDesire) score += 2

            candidates.add(
                Candidate(
                    AssistantIntent.ListenToMusic,
                    score
                )
            )
        }

        // Выбираем наиболее подходящее намерение
        val bestCandidate = candidates.maxByOrNull {
            it.score
        }

        // Недостаточно признаков — не угадываем
        if (bestCandidate == null || bestCandidate.score < 4) {
            return AssistantIntent.Unknown(phrase)
        }

        return bestCandidate.intent
    }
}
