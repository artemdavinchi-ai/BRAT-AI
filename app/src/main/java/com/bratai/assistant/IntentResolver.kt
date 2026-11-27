
package com.bratai.assistant

import java.util.Locale

object IntentResolver {

    fun resolve(phrase: String): IntentAnalysis {

        val text = phrase
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removePrefix("брат ")
            .trim()

        val candidates = mutableListOf<IntentCandidate>()

        if (text.isBlank()) {
            return IntentAnalysis(
                candidates = emptyList(),
                confidence = ConfidenceLevel.LOW,
                needsClarification = true
            )
        }

        // Общие признаки музыкального намерения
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
            "скучно"
        )

        // Признаки конкретных действий
        val playWords = listOf(
            "включи",
            "запусти",
            "сыграй",
            "воспроизведи",
            "продолжи",
            "возобнови"
        )

        val pauseWords = listOf(
            "пауз",
            "останов",
            "приостанов"
        )

        val nextWords = listOf(
            "следующ",
            "вперед",
            "дальше",
            "пропусти",
            "скипни"
        )

        val previousWords = listOf(
            "предыдущ",
            "прошл",
            "назад"
        )

        val hasMusic = musicWords.any { text.contains(it) }
        val hasDesire = desireWords.any { text.contains(it) }

        val hasPlay = playWords.any { text.contains(it) }
        val hasPause = pauseWords.any { text.contains(it) }
        val hasNext = nextWords.any { text.contains(it) }
        val hasPrevious = previousWords.any { text.contains(it) }

        // Кандидат: послушать музыку
        if (hasMusic && (hasDesire || hasPlay)) 
        {

            var score = 0

            if (hasMusic) score += 2
            if (hasDesire) score += 2
            if (hasPlay) score += 2

            candidates.add(
                IntentCandidate(
                    AssistantIntent.ListenToMusic,
                    score
                )
            )
        }

        // Кандидат: пауза
        if (hasPause && (hasMusic || text.contains("паузу"))) {
            candidates.add(
                IntentCandidate(
                    AssistantIntent.ControlMusic(MusicAction.PAUSE),
                    5
                )
            )
        }

        // Кандидат: следующий трек
        if (hasNext && (hasMusic || text.contains("трек"))) {
            candidates.add(
                IntentCandidate(
                    AssistantIntent.ControlMusic(MusicAction.NEXT),
                    5
                )
            )
        }

        // Кандидат: предыдущий трек
        if (hasPrevious && (hasMusic || text.contains("трек"))) {
            candidates.add(
                IntentCandidate(
                    AssistantIntent.ControlMusic(MusicAction.PREVIOUS),
                    5
                )
            )
        }

        // Если вариантов нет — не угадываем
        if (candidates.isEmpty()) {
            return IntentAnalysis(
                candidates = emptyList(),
                confidence = ConfidenceLevel.LOW,
                needsClarification = false
            )
        }

        // Сортируем кандидатов по баллам
        val sorted = candidates.sortedByDescending {
            it.score
        }

        val best = sorted.first()
        val second = sorted.getOrNull(1)

        // Проверяем разницу между лучшими вариантами
        val ambiguous = second != null &&
            best.score - second.score < 2

        val confidence = when {
            ambiguous -> ConfidenceLevel.LOW
            best.score >= 5 -> ConfidenceLevel.HIGH
            best.score >= 3 -> ConfidenceLevel.MEDIUM
            else -> ConfidenceLevel.LOW
        }

        return IntentAnalysis(
            candidates = sorted,
            confidence = confidence,
            needsClarification = ambiguous ||
                confidence == ConfidenceLevel.LOW
        )
    }
}
