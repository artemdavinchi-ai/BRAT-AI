package com.bratai.assistant.scenario

import com.bratai.assistant.AssistantCommand
import com.bratai.assistant.CommandDispatcher
import com.bratai.assistant.CommandParser
import com.bratai.assistant.action.Action
import java.util.Locale

// Разбивка фразы на шаги по маркерам «и», «потом», «затем» и запятой.
// Правило: режем только если каждая часть сама распознаётся как команда.
// Если хотя бы одна часть не распознана — возвращаем один шаг с исходной
// фразой, старое поведение не ломается.
object ScenarioParser {

    private val splitRegex = Regex("\\s+(?:потом|затем|и)\\s+|,\\s*")

    fun parse(phrase: String): List<ScenarioStep> {

        val parts = phrase
            .lowercase(Locale.ROOT)
            .split(splitRegex)
            .map { it.trim() }
            .filter { it.isNotBlank() }

        if (parts.size <= 1) {
            return listOf(step(phrase))
        }

        val steps = parts.map { part -> step(part) }

        return if (steps.any { it.action is Action.Unknown }) {
            listOf(step(phrase))
        } else {
            steps
        }
    }

    private fun step(text: String): ScenarioStep {

        val action = actionFor(text)

        return ScenarioStep(
            rawText = text,
            action = action,
            requiresConfirmation = requiresConfirmation(action)
        )
    }

    private fun actionFor(text: String): Action {

        // Сначала обычные команды.
        val command = CommandParser.parse(text)

        if (command !is AssistantCommand.Unknown) {
            return CommandDispatcher.toAction(command)
        }

        // Затем будильник/таймер.
        val alarmCommand = AlarmCommandParser.parse(text)

        if (alarmCommand != null) {
            return CommandDispatcher.toAction(alarmCommand)
        }

        return Action.Unknown(text)
    }

    private fun requiresConfirmation(action: Action): Boolean {
        return action is Action.SetAlarm || action is Action.SetTimer
    }
}
