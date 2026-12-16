
package com.bratai.assistant

import com.bratai.assistant.action.Action
import com.bratai.assistant.notifications.NotificationCommands
import com.bratai.assistant.scenario.AlarmCommandParser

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

            is AssistantCommand.SetAlarm -> Action.SetAlarm(command.hour, command.minute)

            is AssistantCommand.SetTimer -> Action.SetTimer(command.seconds)

            is AssistantCommand.ReadNotifications ->
                Action.ReadNotifications(command.appFilter)

            AssistantCommand.SummarizeUnread -> Action.SummarizeUnread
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
        return dispatchDetailed(phrase).command
    }

    // Разбор с деталями для журнала понимания: команда, уверенность
    // и тип того, что понял.
    class DispatchDetailed(
        val command: AssistantCommand,
        val confidence: ConfidenceLevel,
        val resolved: String
    )

    fun dispatchDetailed(phrase: String): DispatchDetailed {

        // Сначала проверяем конкретные команды
        val strictCommand = CommandParser.parse(phrase)

        if (strictCommand !is AssistantCommand.Unknown) {
            return DispatchDetailed(
                command = strictCommand,
                confidence = ConfidenceLevel.HIGH,
                resolved = strictCommand::class.simpleName ?: "Command"
            )
        }

        // Затем будильник/таймер — отдельный строгий разбор.
        val alarmCommand = AlarmCommandParser.parse(phrase)

        if (alarmCommand != null) {
            return DispatchDetailed(
                command = alarmCommand,
                confidence = ConfidenceLevel.HIGH,
                resolved = alarmCommand::class.simpleName ?: "Alarm"
            )
        }

        // Затем уведомления — тоже строгий разбор.
        val notificationCommand = NotificationCommands.parse(phrase)

        if (notificationCommand != null) {
            return DispatchDetailed(
                command = notificationCommand,
                confidence = ConfidenceLevel.HIGH,
                resolved = notificationCommand::class.simpleName ?: "Notifications"
            )
        }

        // Затем анализируем общее намерение
        val analysis = IntentResolver.resolve(phrase)

        // Если система не уверена — задаём вопрос
        if (analysis.needsClarification) {

            return DispatchDetailed(
                command = AssistantCommand.Clarify(
                    "Ты хочешь включить музыку или сделать что-то другое?"
                ),
                confidence = analysis.confidence,
                resolved = "Clarify"
            )
        }

        // Если кандидатов нет — команда неизвестна
        val bestCandidate = analysis.candidates.firstOrNull()
            ?: return DispatchDetailed(
                command = AssistantCommand.Unknown(phrase),
                confidence = analysis.confidence,
                resolved = "Unknown"
            )

        // Преобразуем намерение в исполняемую команду
        return when (val intent = bestCandidate.intent) {

            AssistantIntent.ListenToMusic ->
                DispatchDetailed(
                    command = AssistantCommand.ListenToMusic,
                    confidence = analysis.confidence,
                    resolved = "ListenToMusic"
                )

            is AssistantIntent.ControlMusic ->
                DispatchDetailed(
                    command = AssistantCommand.MusicControl(intent.action),
                    confidence = analysis.confidence,
                    resolved = "ControlMusic"
                )

            else ->
                DispatchDetailed(
                    command = AssistantCommand.Unknown(phrase),
                    confidence = analysis.confidence,
                    resolved = "Unknown"
                )
        }
    }
}
