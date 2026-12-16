package com.bratai.assistant.scenario

import com.bratai.assistant.action.Action
import com.bratai.assistant.action.ExecutionResult
import com.bratai.assistant.action.ExecutorRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Тесты сценарного движка: разбор шагов, остановка на неудаче,
// блокировка на подтверждении, разбор времени.
class ScenarioTest {

    private class StubExecutor(
        override val id: String,
        private val accepted: (Action) -> Boolean,
        private val handled: Boolean = true
    ) : com.bratai.assistant.action.ActionExecutor {

        override fun canExecute(action: Action): Boolean = accepted(action)

        override fun execute(action: Action): ExecutionResult {
            return ExecutionResult("сделал: $id", "ок", handled, id)
        }
    }

    // --- Разбор фразы на шаги ---

    @Test
    fun splitsTwoKnownCommands() {

        val steps = ScenarioParser.parse("включи музыку и поставь будильник на семь")

        assertEquals(2, steps.size)
        assertTrue(steps[0].action is Action.Music)
        assertTrue(steps[1].action is Action.SetAlarm)
        assertEquals(7, (steps[1].action as Action.SetAlarm).hour)
        assertEquals(0, (steps[1].action as Action.SetAlarm).minute)
        assertFalse(steps[0].requiresConfirmation)
        assertTrue(steps[1].requiresConfirmation)
    }

    @Test
    fun unknownSecondPartKeepsWholePhrase() {

        val steps = ScenarioParser.parse("включи музыку и сделай погромче")

        assertEquals(1, steps.size)
        assertTrue(steps[0].action is Action.Music)
    }

    @Test
    fun splitsOnPotomMarker() {

        val steps = ScenarioParser.parse("открой телеграм потом который час")

        assertEquals(2, steps.size)
        assertTrue(steps[0].action is Action.OpenApp)
        assertTrue(steps[1].action is Action.TellTime)
    }

    @Test
    fun singleCommandIsOneStep() {

        val steps = ScenarioParser.parse("который час")

        assertEquals(1, steps.size)
        assertTrue(steps[0].action is Action.TellTime)
        assertFalse(steps[0].requiresConfirmation)
    }

    @Test
    fun alarmPhraseIsKnownForScenario() {

        val steps = ScenarioParser.parse("поставь будильник на семь тридцать")

        assertEquals(1, steps.size)
        val alarm = steps[0].action as Action.SetAlarm
        assertEquals(7, alarm.hour)
        assertEquals(30, alarm.minute)
        assertTrue(steps[0].requiresConfirmation)
    }

    // --- Runner ---

    @Test
    fun runnerExecutesStepsInOrder() {

        val registry = ExecutorRegistry(
            listOf(
                StubExecutor("music", { it is Action.Music }),
                StubExecutor("time", { it is Action.TellTime })
            )
        )

        val runner = ScenarioRunner(registry, pauseMillis = 0, sleeper = {})

        val reports = mutableListOf<String>()

        val outcome = runner.run(
            listOf(
                ScenarioStep("включи музыку", Action.Music(com.bratai.assistant.MusicAction.PLAY)),
                ScenarioStep("который час", Action.TellTime)
            ),
            askConfirmation = { _, _ -> },
            report = { reports.add(it) }
        )

        assertEquals(2, outcome.results.size)
        assertEquals("music", outcome.results[0].executorId)
        assertEquals("time", outcome.results[1].executorId)
        assertFalse(outcome.paused)
        assertNull(outcome.failedStep)
        assertEquals(2, reports.size)
    }

    @Test
    fun runnerStopsOnFailedStep() {

        val registry = ExecutorRegistry(
            listOf(
                StubExecutor("music", { it is Action.Music }),
                StubExecutor("broken", { it is Action.TellTime }, handled = false),
                StubExecutor("time", { it is Action.TellTime })
            )
        )

        val runner = ScenarioRunner(registry, pauseMillis = 0, sleeper = {})

        val reports = mutableListOf<String>()

        val outcome = runner.run(
            listOf(
                ScenarioStep("включи музыку", Action.Music(com.bratai.assistant.MusicAction.PLAY)),
                ScenarioStep("который час", Action.TellTime)
            ),
            askConfirmation = { _, _ -> },
            report = { reports.add(it) }
        )

        assertEquals(2, outcome.results.size)
        assertTrue(outcome.failedStep == "который час")
        assertEquals(3, reports.size)
        assertTrue(reports.last().contains("Сделал до"))
        assertTrue(reports.last().contains("не получилось"))
    }

    @Test
    fun confirmationBlocksExecutionUntilAnswer() {

        val registry = ExecutorRegistry(
            listOf(
                StubExecutor("set_alarm", { it is Action.SetAlarm })
            )
        )

        val runner = ScenarioRunner(registry, pauseMillis = 0, sleeper = {})

        var asked: ScenarioStep? = null

        val outcome = runner.run(
            listOf(
                ScenarioStep(
                    "поставь будильник на семь",
                    Action.SetAlarm(7, 0),
                    requiresConfirmation = true
                ),
                ScenarioStep("который час", Action.TellTime)
            ),
            askConfirmation = { step, remaining ->
                asked = step
                assertEquals(2, remaining.size)
            },
            report = { }
        )

        assertTrue(outcome.paused)
        assertTrue(outcome.results.isEmpty())
        assertEquals("поставь будильник на семь", asked?.rawText)
    }

    // --- Время словами и цифрами ---

    @Test
    fun timeWordsSimpleHour() {

        assertEquals(7 to 0, TimeWords.parseClockTime("на семь"))
        assertEquals(12 to 0, TimeWords.parseClockTime("на двенадцать"))
    }

    @Test
    fun timeWordsWithMinutes() {

        assertEquals(7 to 30, TimeWords.parseClockTime("на семь тридцать"))
        assertEquals(8 to 25, TimeWords.parseClockTime("на восемь двадцать пять"))
        assertEquals(7 to 30, TimeWords.parseClockTime("на 7:30"))
        assertEquals(9 to 0, TimeWords.parseClockTime("на 9"))
    }

    @Test
    fun timeWordsRejectsGarbage() {

        assertNull(TimeWords.parseClockTime("на потом"))
        assertNull(TimeWords.parseClockTime(""))
    }

    @Test
    fun timerDurations() {

        assertEquals(300L, TimeWords.parseDuration("на пять минут"))
        assertEquals(30L, TimeWords.parseDuration("на 30 секунд"))
        assertEquals(3600L, TimeWords.parseDuration("на час"))
        assertEquals(600L, TimeWords.parseDuration("на 10 минут"))
    }

    @Test
    fun alarmCommandParserDetectsPhrases() {

        val alarm = AlarmCommandParser.parse("поставь будильник на семь")
        assertTrue(alarm is com.bratai.assistant.AssistantCommand.SetAlarm)

        val timer = AlarmCommandParser.parse("заведи таймер на пять минут")
        assertTrue(timer is com.bratai.assistant.AssistantCommand.SetTimer)
        assertEquals(300L, (timer as com.bratai.assistant.AssistantCommand.SetTimer).seconds)

        assertNull(AlarmCommandParser.parse("включи музыку"))
    }

    // --- Подтверждение через ConversationManager ---

    @Test
    fun confirmationAnswerYesNoAndRepeat() {

        val manager = com.bratai.assistant.ConversationManager()

        manager.startConfirmation("Поставить будильник на 7:00?")

        val no = manager.handleReply("нет")
        assertTrue(no is com.bratai.assistant.ConversationResponse.ConfirmationAnswer)
        assertFalse((no as com.bratai.assistant.ConversationResponse.ConfirmationAnswer).confirmed)

        manager.startConfirmation("Поставить будильник на 7:00?")

        val yes = manager.handleReply("да")
        assertTrue((yes as com.bratai.assistant.ConversationResponse.ConfirmationAnswer).confirmed)

        manager.startConfirmation("Поставить будильник на 7:00?")

        val again = manager.handleReply("а что")
        assertTrue(again is com.bratai.assistant.ConversationResponse.AskAgain)
    }
}
