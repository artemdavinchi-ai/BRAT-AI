package com.bratai.assistant.scenario

import com.bratai.assistant.action.ExecutionResult
import com.bratai.assistant.action.ExecutorRegistry

// Мини-движок сценариев: шаги по порядку, пауза между шагами,
// остановка на неудачном шаге, пауза цепочки на подтверждении.
// Откат не выполняется — у медиаплеера и приложений его нет,
// но результат каждого шага сохраняется и сообщается.
class ScenarioRunner(
    private val registry: ExecutorRegistry,
    private val pauseMillis: Long = 600,
    private val sleeper: (Long) -> Unit = { Thread.sleep(it) }
) {

    data class Outcome(
        val results: List<ExecutionResult>,
        val paused: Boolean,
        val failedStep: String?
    )

    fun run(
        steps: List<ScenarioStep>,
        confirmedFirst: Boolean = false,
        askConfirmation: (step: ScenarioStep, remaining: List<ScenarioStep>) -> Unit,
        report: (String) -> Unit
    ): Outcome {

        val executed = ArrayList<ExecutionResult>()

        var index = 0

        while (index < steps.size) {

            val step = steps[index]

            val mustConfirm = step.requiresConfirmation &&
                !(confirmedFirst && index == 0)

            if (mustConfirm) {

                askConfirmation(step, steps.drop(index))

                return Outcome(executed, paused = true, failedStep = null)
            }

            val result = registry.execute(step.action)

            executed.add(result)
            report(result.spoken)

            if (!result.handled) {

                val lastSpoken =
                    executed.dropLast(1).lastOrNull()?.spoken ?: "ничего"

                report(
                    "Сделал до: $lastSpoken. ${step.rawText} не получилось"
                )

                return Outcome(executed, paused = false, failedStep = step.rawText)
            }

            index++

            if (index < steps.size) {
                sleeper(pauseMillis)
            }
        }

        return Outcome(executed, paused = false, failedStep = null)
    }
}
