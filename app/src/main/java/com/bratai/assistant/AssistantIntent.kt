
package com.bratai.assistant

sealed class AssistantIntent {

    data class OpenApplication(
        val app: AppTarget
    ) : AssistantIntent()

    object ListenToMusic : AssistantIntent()

    data class ControlMusic(
        val action: MusicAction
    ) : AssistantIntent()

    object TellTime : AssistantIntent()

    object RepeatPrevious : AssistantIntent()

    data class Unknown(
        val originalPhrase: String
    ) : AssistantIntent()
}

enum class AppTarget {
    TELEGRAM,
    SPOTIFY,
    TIKTOK
}

// Возможные уровни уверенности системы
enum class ConfidenceLevel {
    LOW,
    MEDIUM,
    HIGH
}

// Один возможный вариант понимания фразы
data class IntentCandidate(
    val intent: AssistantIntent,
    val score: Int
)

// Итог анализа фразы
data class IntentAnalysis(
    val candidates: List<IntentCandidate>,
    val confidence: ConfidenceLevel,
    val needsClarification: Boolean
)
