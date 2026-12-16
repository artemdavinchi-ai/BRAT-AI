package com.bratai.assistant

import java.util.Locale

enum class MusicAction {
    PLAY,
    PAUSE,
    RESUME,
    NEXT,
    PREVIOUS,
    STOP
}

sealed class AssistantCommand {

    data class OpenApp(
        val packages: List<String>,
        val appName: String
    ) : AssistantCommand()

    data class MusicControl(
        val action: MusicAction
    ) : AssistantCommand()

    object ListenToMusic : AssistantCommand()

    data class Clarify(
        val question: String
    ) : AssistantCommand()

    object TellTime : AssistantCommand()

    object RepeatPrevious : AssistantCommand()

    data class Unknown(
        val original: String
    ) : AssistantCommand()

    data class SetAlarm(
        val hour: Int,
        val minute: Int
    ) : AssistantCommand()

    data class SetTimer(
        val seconds: Long
    ) : AssistantCommand()

    data class ReadNotifications(
        val appFilter: String? = null
    ) : AssistantCommand()

    object SummarizeUnread : AssistantCommand()
}

object CommandParser {

    fun parse(phrase: String): AssistantCommand {

        val command = phrase
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removePrefix("брат ")
            .trim()

        val hasMediaObject = containsAny(
            command,
            listOf(
                "трек",
                "песн",
                "музык",
                "воспроизвед",
                "композици"
            )
        )

        val hasSwitchAction = containsAny(
            command,
            listOf(
                "переключи",
                "переключить",
                "пропусти",
                "скипни"
            )
        )

        val hasNextDirection = containsAny(
            command,
            listOf(
                "следующ",
                "вперед",
                "дальше"
            )
        )

        val hasPreviousDirection = containsAny(
            command,
            listOf(
                "предыдущ",
                "прошл",
                "назад"
            )
        )

        val hasStopAction = containsAny(
            command,
            listOf(
                "выключи",
                "выключить",
                "останови",
                "остановить",
                "хватит"
            )
        )

        val hasNegativeDesire = containsAny(
            command,
            listOf(
                "не хочу",
                "не хочется",
                "не желаю",
                "надоело"
            )
        )

        val hasPauseAction = containsAny(
            command,
            listOf(
                "поставь",
                "приостанови"
            )
        )

        val hasPlayAction = containsAny(
            command,
            listOf(
                "включи",
                "запусти",
                "играй",
                "воспроизведи"
            )
        )

        val hasResumeAction = containsAny(
            command,
            listOf(
                "продолжи",
                "возобнови"
            )
        )

        return when {

            containsAny(
                command,
                listOf(
                    "telegram",
                    "телеграм",
                    "телеграмм",
                    "телегу",
                    "телега",
                    "телег"
                )
            ) -> AssistantCommand.OpenApp(
                listOf(
                    "org.telegram.messenger",
                    "org.thunderdog.challegram"
                ),
                "Telegram"
            )

            containsAny(
                command,
                listOf(
                    "spotify",
                    "спотифай",
                    "спотиф",
                    "споти фай",
                    "споти"
                )
            ) -> AssistantCommand.OpenApp(
                listOf("com.spotify.music"),
                "Spotify"
            )

            containsAny(
                command,
                listOf(
                    "tiktok",
                    "tik tok",
                    "тикток",
                    "тик ток"
                )
            ) -> AssistantCommand.OpenApp(
                listOf("com.zhiliaoapp.musically"),
                "TikTok"
            )

            (
                (hasStopAction || hasNegativeDesire) &&
                hasMediaObject
            ) || command == "хватит музыки" ->
                AssistantCommand.MusicControl(
                    MusicAction.STOP
                )

            hasPreviousDirection &&
            (hasMediaObject || hasSwitchAction) ->
                AssistantCommand.MusicControl(
                    MusicAction.PREVIOUS
                )

            hasNextDirection &&
            (hasMediaObject || hasSwitchAction) ->
                AssistantCommand.MusicControl(
                    MusicAction.NEXT
                )

            hasSwitchAction && hasMediaObject ->
                AssistantCommand.MusicControl(
                    MusicAction.NEXT
                )

            hasPlayAction && command.contains("на паузу") ->
                AssistantCommand.Clarify(
                    "Ты хочешь включить музыку или поставить её на паузу?"
                )

            command == "пауза" ||
            command == "поставь на паузу" ||
            ((hasPauseAction || command.contains("на паузу")) &&
                (hasMediaObject || command.contains("на паузу"))) ->
                AssistantCommand.MusicControl(
                    MusicAction.PAUSE
                )

            hasResumeAction && hasMediaObject ->
                AssistantCommand.MusicControl(
                    MusicAction.RESUME
                )

            hasPlayAction && hasMediaObject ->
                AssistantCommand.MusicControl(
                    MusicAction.PLAY
                )

            containsAny(
                command,
                listOf(
                    "который час",
                    "сколько времени",
                    "скажи время"
                )
            ) -> AssistantCommand.TellTime

            command == "повтори" ||
            command == "повтори последнюю фразу" ->
                AssistantCommand.RepeatPrevious

            else -> AssistantCommand.Unknown(phrase)
        }
    }

    private fun containsAny(
        text: String,
        variants: List<String>
    ): Boolean {
        return variants.any { text.contains(it) }
    }
}
