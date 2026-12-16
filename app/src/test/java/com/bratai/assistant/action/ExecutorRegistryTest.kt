package com.bratai.assistant.action

import com.bratai.assistant.AssistantCommand
import com.bratai.assistant.CommandDispatcher
import com.bratai.assistant.MusicAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

// Тесты единого контракта: реестр, порядок исполнителей, маппинг команд.
// Android-исполнители (AppExecutor, MusicExecutor) проверяются на устройстве.
class ExecutorRegistryTest {

    private class FakeExecutor(
        override val id: String,
        private val accepted: (Action) -> Boolean,
        private val spoken: String
    ) : ActionExecutor {

        override fun canExecute(action: Action): Boolean = accepted(action)

        override fun execute(action: Action): ExecutionResult {
            return ExecutionResult(spoken, "фейк: $id", true)
        }
    }

    @Test
    fun registryReturnsNotHandledWithoutExecutors() {

        val registry = ExecutorRegistry(emptyList())

        val result = registry.execute(Action.TellTime)

        assertFalse(result.handled)
    }

    @Test
    fun firstRegisteredExecutorWinsWhenTwoMatch() {

        val first = FakeExecutor("первый", { it is Action.TellTime }, "первый отвечает")
        val second = FakeExecutor("второй", { it is Action.TellTime }, "второй отвечает")

        val registry = ExecutorRegistry(listOf(first, second))

        assertEquals("первый отвечает", registry.execute(Action.TellTime).spoken)
    }

    @Test
    fun eighthCommandAddsViaNewExecutorWithoutMainActivity() {

        // Восьмая «команда» = фейковый исполнитель, вставленный в реестр.
        // MainActivity при этом не трогается: реестр собирается в одном месте.
        val joker = FakeExecutor("joker", { it is Action.Unknown }, "шутка")

        val registry = ExecutorRegistry(
            listOf(joker, UnknownExecutor())
        )

        val result = registry.execute(Action.Unknown("скажи что-нибудь"))

        assertTrue(result.handled)
        assertEquals("шутка", result.spoken)
    }

    @Test
    fun timeExecutorFormatsInjectedClock() {

        val executor = TimeExecutor { LocalTime.of(7, 5) }

        val result = executor.execute(Action.TellTime)

        assertTrue(result.handled)
        assertEquals("Сейчас 07:05", result.spoken)
        assertEquals("Время: 07:05", result.status)
    }

    @Test
    fun repeatExecutorUsesProvidedPhrase() {

        val withPhrase = RepeatExecutor { "предыдущая фраза" }
        val withoutPhrase = RepeatExecutor { "" }

        assertEquals(
            "Ты сказал: предыдущая фраза",
            withPhrase.execute(Action.RepeatPrevious).spoken
        )
        assertEquals(
            "Пока нечего повторять",
            withoutPhrase.execute(Action.RepeatPrevious).spoken
        )
    }

    @Test
    fun clarifyExecutorSpeaksQuestion() {

        val result = ClarifyExecutor().execute(
            Action.Clarify("Ты хочешь включить музыку?")
        )

        assertTrue(result.handled)
        assertEquals("Ты хочешь включить музыку?", result.spoken)
        assertEquals("Нужно уточнение", result.status)
    }

    @Test
    fun unknownExecutorAnswersHonestly() {

        val result = UnknownExecutor().execute(Action.Unknown("спой песню"))

        assertTrue(result.handled)
        assertTrue(result.spoken.contains("спой песню"))
    }

    @Test
    fun toActionMapsEveryCommandKind() {

        assertEquals(
            Action.OpenApp(com.bratai.assistant.AppTarget.TELEGRAM),
            CommandMapping.openAppAction(
                AssistantCommand.OpenApp(
                    listOf("org.telegram.messenger"),
                    "Telegram"
                )
            )
        )

        assertEquals(
            Action.Music(MusicAction.PAUSE),
            CommandMapping.musicAction(AssistantCommand.MusicControl(MusicAction.PAUSE))
        )

        assertEquals(
            Action.TellTime,
            CommandMapping.timeAction()
        )
    }
}

// Обёртка над CommandDispatcher.toAction для тестов: держит методы
// по типам команд, чтобы проверки были точечными.
private object CommandMapping {

    fun openAppAction(command: AssistantCommand.OpenApp): Action {
        return CommandDispatcher.toAction(command)
    }

    fun musicAction(command: AssistantCommand.MusicControl): Action {
        return CommandDispatcher.toAction(command)
    }

    fun timeAction(): Action {
        return CommandDispatcher.toAction(AssistantCommand.TellTime)
    }
}
