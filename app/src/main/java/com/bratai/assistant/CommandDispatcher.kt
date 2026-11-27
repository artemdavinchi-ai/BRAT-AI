
package com.bratai.assistant

object CommandDispatcher {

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
