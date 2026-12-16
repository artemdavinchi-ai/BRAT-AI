package com.bratai.assistant.action

// Реестр исполнителей: выполняет действие первым, кто заявил, что умеет.
// Порядок регистрации важен — побеждает первый по списку.
class ExecutorRegistry(
    private val executors: List<ActionExecutor>
) {

    fun execute(action: Action): ExecutionResult {

        val executor = executors.firstOrNull { it.canExecute(action) }

        return executor?.execute(action) ?: ExecutionResult.NOT_HANDLED
    }
}
