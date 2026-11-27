
package com.bratai.assistant

import java.util.Locale

sealed class AssistantCommand {

    data class OpenApp(
        val packages: List<String>,
        val appName: String
    ) : AssistantCommand()

    object TellTime : AssistantCommand()

    object RepeatPrevious : AssistantCommand()

    data class Unknown(
        val original: String
    ) : AssistantCommand()
}

object CommandParser {

    fun parse(phrase: String): AssistantCommand {

        val command = phrase
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removePrefix("брат")
            .trim()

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
