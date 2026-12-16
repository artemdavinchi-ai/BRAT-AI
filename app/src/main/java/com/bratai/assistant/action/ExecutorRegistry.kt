package com.bratai.assistant.action

// Реестр исполнителей: выполняет действие первым, кто заявил, что умеет.
// Порядок регистрации важен — побеждает первый по списку.
class ExecutorRegistry(
    private val executors: List<ActionExecutor>
) {

    fun execute(action: Action): ExecutionResult {

        val executor = executors.firstOrNull { it.canExecute(action) }
            ?: return ExecutionResult.NOT_HANDLED

        // Подписываем результат id исполнителя — для журнала понимания.
        return executor.execute(action).copy(executorId = executor.id)
    }
}
