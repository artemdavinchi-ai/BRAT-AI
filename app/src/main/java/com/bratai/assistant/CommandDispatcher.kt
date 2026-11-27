
package com.bratai.assistant

object CommandDispatcher {

    fun dispatch(phrase: String): AssistantCommand {

        // Сначала проверяем конкретные команды
        val strictCommand = CommandParser.parse(phrase)

        if (strictCommand !is AssistantCommand.Unknown) {
            return strictCommand
        }

        // Если точная команда не найдена,
        // пробуем определить общее намерение
        return when (IntentResolver.resolve(phrase)) {

            AssistantIntent.ListenToMusic ->
                AssistantCommand.ListenToMusic

            else ->
                AssistantCommand.Unknown(phrase)
        }
    }
}
