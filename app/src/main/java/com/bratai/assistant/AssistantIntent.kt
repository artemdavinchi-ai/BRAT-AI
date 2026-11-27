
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
    SPOTIFY
}
