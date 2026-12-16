
package com.bratai.assistant

import com.bratai.assistant.action.Action

object CommandDispatcher {

    // Маппинг команды в действие для реестра исполнителей.
    // MainActivity остаётся без знаний о реестре — только вызов.
    fun toAction(command: AssistantCommand): Action {

        return when (command) {

            is AssistantCommand.OpenApp -> Action.OpenApp(
                targetFor(command.packages)
            )

            is AssistantCommand.MusicControl ->
                Action.Music(command.action)

            AssistantCommand.ListenToMusic -> Action.ListenToMusic

            is AssistantCommand.Clarify -> Action.Clarify(command.question)

            AssistantCommand.TellTime -> Action.TellTime

            AssistantCommand.RepeatPrevious -> Action.RepeatPrevious

            is AssistantCommand.Unknown -> Action.Unknown(command.original)
        }
    }

    private fun targetFor(packages: List<String>): AppTarget {

        return when (packages.firstOrNull()) {

            "com.spotify.music" -> AppTarget.SPOTIFY

            "com.zhiliaoapp.musically" -> AppTarget.TIKTOK

            else -> AppTarget.TELEGRAM
        }
    }

    fun dispatch(phrase: String): AssistantCommand {

        // Сначала проверяем конкретные команды
        val strictCommand = CommandParser.parse(phrase)

        if (strictCommand !is AssistantCommand.Unknown) {
            return strictCommand
        }

        // Затем анализируем общее намерение
        val analysis = IntentResolver.resolve(phrase)

        // Если система не уверена — задаём вопрос
        if (analysis.needsClarification) {

            return AssistantCommand.Clarify(
                "Ты хочешь включить музыку или сделать что-то другое?"
            )
        }

        // Если кандидатов нет — команда неизвестна
        val bestCandidate = analysis.candidates.firstOrNull()
            ?: return AssistantCommand.Unknown(phrase)

        // Преобразуем намерение в исполняемую команду
        return when (val intent = bestCandidate.intent) {

            AssistantIntent.ListenToMusic ->
                AssistantCommand.ListenToMusic

            is AssistantIntent.ControlMusic ->
                AssistantCommand.MusicControl(intent.action)

            else ->
                AssistantCommand.Unknown(phrase)
        }
    }
}
